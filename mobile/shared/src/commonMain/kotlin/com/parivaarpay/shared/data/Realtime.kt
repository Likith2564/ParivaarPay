package com.parivaarpay.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.client.request.url
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Server-to-client WebSocket event (PRODUCT §8.6, D-13). Events are
 * notifications only; Postgres stays the source of truth and clients refetch
 * on hello/reconnect.
 */
data class RealtimeEvent(
    val type: String,
    val familyId: String = "",
    val entityId: String? = null,
    val version: Int = 0,
    val data: JsonObject = JsonObject(emptyMap()),
) {
    fun stringData(key: String): String? =
        (data[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun intData(key: String): Int? = (data[key] as? JsonPrimitive)?.intOrNull
}

enum class ResyncReason { HELLO, PUSH }

data class RealtimeResync(val reason: ResyncReason)

/**
 * Foreground WebSocket channel surface consumed by view models. The Android
 * implementation is [RealtimeClient]; tests can substitute a fake.
 */
interface RealtimeChannel {
    val events: SharedFlow<RealtimeEvent>
    val resyncs: SharedFlow<RealtimeResync>
    val connected: StateFlow<Boolean>

    fun setForeground(foreground: Boolean)
    fun setEnabled(enabled: Boolean)

    /** FCM data message arrived while alive: force a resync/reconnect. */
    fun nudge()
}

interface RealtimeSocket {
    /** Returns the next text frame, or null once the socket is closed. */
    suspend fun receive(): String?
    suspend fun close()
}

fun interface RealtimeSocketFactory {
    suspend fun open(url: String, accessToken: String): RealtimeSocket
}

/**
 * Ktor WebSocket transport. Authenticates with an Authorization header
 * (D-13); a JWT is never placed in the URL.
 */
class KtorRealtimeSocketFactory(
    private val http: HttpClient,
) : RealtimeSocketFactory {
    override suspend fun open(url: String, accessToken: String): RealtimeSocket {
        val session = http.webSocketSession {
            url(url)
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        return object : RealtimeSocket {
            override suspend fun receive(): String? {
                for (frame in session.incoming) {
                    if (frame is Frame.Text) return frame.readText()
                }
                return null
            }

            override suspend fun close() {
                try {
                    session.incoming.cancel(CancellationException("Realtime socket closed"))
                    session.outgoing.close(CancellationException("Realtime socket closed"))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Already closed by the peer.
                }
            }
        }
    }
}

@Serializable
private data class RealtimeWireEvent(
    val type: String = "",
    val familyId: String = "",
    val entityId: String? = null,
    val version: Int = 0,
    val data: JsonObject = JsonObject(emptyMap()),
)

/**
 * Per-entity version filter (D-13): request events carry request.version;
 * family events carry family_version. `hello` resets the baseline because the
 * client refetches all state from REST (server is the source of truth).
 */
class RealtimeEventFilter {
    private val seen = mutableMapOf<String, Int>()

    fun resetHello(familyId: String, version: Int) {
        seen.clear()
        seen["family:$familyId"] = version
    }

    fun accept(event: RealtimeEvent): Boolean {
        if (event.type == "hello") return false
        val key = if (event.type.startsWith("request.")) {
            "request:${event.entityId ?: event.familyId}"
        } else {
            "family:${event.familyId}"
        }
        val last = seen[key]
        if (last != null && event.version <= last) return false
        seen[key] = event.version
        return true
    }
}

/**
 * Foreground WebSocket client (PRODUCT §8.6): opens only while the app is
 * foreground and a signed-in member session is eligible; reconnects with
 * exponential backoff; emits `hello`/reconnect resync signals so view models
 * refetch from REST; filters stale events per entity version.
 */
class RealtimeClient(
    private val session: SessionStore,
    private val socketFactory: RealtimeSocketFactory,
    private val refreshAccessToken: suspend () -> String?,
    private val scope: CoroutineScope,
    private val json: Json = ApiClient.defaultJson(),
    private val backoffBaseMs: Long = 500L,
    private val backoffMaxMs: Long = 30_000L,
) : RealtimeChannel {

    private data class Gate(
        val foreground: Boolean = false,
        val enabled: Boolean = false,
        val generation: Long = 0,
    )

    private val gate = MutableStateFlow(Gate())
    private val filter = RealtimeEventFilter()

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 128)
    override val events: SharedFlow<RealtimeEvent> = _events.asSharedFlow()

    private val _resyncs = MutableSharedFlow<RealtimeResync>(extraBufferCapacity = 32)
    override val resyncs: SharedFlow<RealtimeResync> = _resyncs.asSharedFlow()

    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    init {
        scope.launch { runLoop() }
    }

    override fun setForeground(foreground: Boolean) {
        gate.update { it.copy(foreground = foreground) }
    }

    override fun setEnabled(enabled: Boolean) {
        gate.update { it.copy(enabled = enabled) }
    }

    override fun nudge() {
        _resyncs.tryEmit(RealtimeResync(ResyncReason.PUSH))
        // Only force a fresh handshake when the socket is not already open;
        // an open WS will receive (or already received) the same event.
        if (!_connected.value) {
            gate.update { it.copy(generation = it.generation + 1) }
        }
    }

    private suspend fun runLoop() {
        var backoff = backoffBaseMs
        while (currentCoroutineContext().isActive) {
            val active = gate.first { it.foreground && it.enabled && session.accessToken != null }
            val generation = active.generation
            var usedToken: String? = null
            var refreshedOnce = false
            var retryImmediately = false
            try {
                val token = session.accessToken ?: continue
                usedToken = token
                val opened = socketFactory.open(wsUrl(session.baseUrl), token)
                _connected.value = true
                backoff = backoffBaseMs
                coroutineScope {
                    val closer = launch {
                        gate.filter {
                            it.generation != generation || !it.foreground || !it.enabled
                        }.first()
                        runCatching { opened.close() }
                    }
                    try {
                        while (currentCoroutineContext().isActive) {
                            val text = opened.receive() ?: break
                            handleFrame(text)
                        }
                    } finally {
                        closer.cancel()
                        runCatching { opened.close() }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A stale access token after backgrounding surfaces as a
                // handshake failure; rotate once and retry immediately.
                if (!refreshedOnce && session.refreshToken != null) {
                    refreshedOnce = true
                    val newToken = runCatching { refreshAccessToken() }.getOrNull()
                    if (newToken != null && newToken != usedToken) {
                        retryImmediately = true
                    }
                }
            } finally {
                _connected.value = false
            }
            val nowGate = gate.value
            val stillActive = nowGate.foreground && nowGate.enabled && session.accessToken != null
            if (retryImmediately && stillActive) continue
            if (!stillActive) continue
            if (nowGate.generation != generation) continue
            // Sleep for the backoff, but wake immediately when the socket
            // lifecycle changes (foreground/background, enable, push nudge).
            val snapshot = nowGate
            withTimeoutOrNull(backoff) {
                gate.first { it != snapshot }
            }
            backoff = (backoff * 2).coerceAtMost(backoffMaxMs)
        }
    }

    private suspend fun handleFrame(text: String) {
        val wire = try {
            json.decodeFromString(RealtimeWireEvent.serializer(), text)
        } catch (e: Exception) {
            return
        }
        if (wire.type == "hello") {
            filter.resetHello(wire.familyId, wire.version)
            _resyncs.tryEmit(RealtimeResync(ResyncReason.HELLO))
            return
        }
        if (wire.type.isBlank()) return
        val event = RealtimeEvent(
            type = wire.type,
            familyId = wire.familyId,
            entityId = wire.entityId,
            version = wire.version,
            data = wire.data,
        )
        if (filter.accept(event)) {
            _events.tryEmit(event)
        }
    }

    companion object {
        fun wsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            val ws = when {
                trimmed.startsWith("https://", ignoreCase = true) -> "wss://" + trimmed.substring(8)
                trimmed.startsWith("http://", ignoreCase = true) -> "ws://" + trimmed.substring(7)
                else -> trimmed
            }
            return "$ws/v1/ws"
        }
    }
}
