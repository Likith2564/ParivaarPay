package com.parivaarpay.shared.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeRealtimeSocket : RealtimeSocket {
    val incoming = Channel<String>(Channel.UNLIMITED)
    var closed = false

    override suspend fun receive(): String? = incoming.receiveCatching().getOrNull()

    override suspend fun close() {
        closed = true
        incoming.close()
    }

    fun send(text: String) {
        assertTrue(incoming.trySend(text).isSuccess)
    }

    fun drop() {
        incoming.close()
    }
}

private class FakeRealtimeSocketFactory : RealtimeSocketFactory {
    val opened = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val sockets = Channel<FakeRealtimeSocket>(Channel.UNLIMITED)
    var failNextOpen = false

    override suspend fun open(url: String, accessToken: String): RealtimeSocket {
        opened.update { it + (url to accessToken) }
        if (failNextOpen) {
            failNextOpen = false
            throw IllegalStateException("handshake rejected")
        }
        val socket = FakeRealtimeSocket()
        sockets.trySend(socket)
        return socket
    }

    suspend fun awaitSocket(): FakeRealtimeSocket {
        while (true) {
            val result = sockets.tryReceive()
            if (result.isSuccess) return result.getOrThrow()
            withContext(Dispatchers.Default) { delay(2) }
        }
    }
}

private suspend fun waitUntil(message: String, condition: () -> Boolean) {
    withContext(Dispatchers.Default) {
        var attempts = 0
        while (!condition()) {
            attempts++
            if (attempts > 1500) throw AssertionError("Timed out waiting for: $message")
            delay(2)
        }
    }
}

private fun wsHello(familyId: String = "fam-1", version: Int): String =
    """{"type":"hello","familyId":"$familyId","version":$version,"data":{}}"""

private fun wsRequestUpdated(id: String, version: Int, status: String = "APPROVING"): String =
    """{"type":"request.updated","familyId":"fam-1","entityId":"$id","version":$version,""" +
        """"data":{"requestId":"$id","status":"$status","version":$version}}"""

private fun wsFamilyEvent(type: String, version: Int): String =
    """{"type":"$type","familyId":"fam-1","version":$version,"data":{}}"""

class RealtimeClientTest {

    private class Fixture {
        val session = InMemorySessionStore("https://api.test").apply {
            accessToken = "tok-1"
            refreshToken = "refresh-1"
        }
        val factory = FakeRealtimeSocketFactory()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val events = MutableStateFlow<List<RealtimeEvent>>(emptyList())
        val resyncs = MutableStateFlow<List<RealtimeResync>>(emptyList())

        fun client(
            refreshAccessToken: suspend () -> String? = { null },
            backoffBaseMs: Long = 20L,
            backoffMaxMs: Long = 100L,
        ): RealtimeClient = RealtimeClient(
            session = session,
            socketFactory = factory,
            refreshAccessToken = refreshAccessToken,
            scope = scope,
            backoffBaseMs = backoffBaseMs,
            backoffMaxMs = backoffMaxMs,
        ).also { client ->
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                client.events.collect { event -> events.update { it + event } }
            }
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                client.resyncs.collect { resync -> resyncs.update { it + resync } }
            }
        }
    }

    @Test
    fun connectsWithHeaderHelloResyncFiltersStaleVersionsAndResetsOnReconnect() = runTest {
        val f = Fixture()
        val client = f.client()
        client.setEnabled(true)
        client.setForeground(true)
        val socket1 = f.factory.awaitSocket()
        waitUntil("first open") { f.factory.opened.value.size == 1 }
        assertEquals("wss://api.test/v1/ws", f.factory.opened.value.single().first)
        assertEquals("tok-1", f.factory.opened.value.single().second)
        waitUntil("connected") { client.connected.value }

        socket1.send(wsHello("fam-1", 10))
        waitUntil("hello resync") { f.resyncs.value.any { it.reason == ResyncReason.HELLO } }

        socket1.send(wsRequestUpdated("req-1", 12))
        waitUntil("request v12") { f.events.value.size == 1 }
        val first = f.events.value.single()
        assertEquals("request.updated", first.type)
        assertEquals("req-1", first.entityId)
        assertEquals(12, first.version)
        assertEquals("APPROVING", first.stringData("status"))

        socket1.send(wsRequestUpdated("req-1", 12))
        socket1.send(wsRequestUpdated("req-1", 11))
        withContext(Dispatchers.Default) { delay(40) }
        assertEquals(1, f.events.value.size, "stale/duplicate versions must be ignored")

        socket1.send(wsRequestUpdated("req-1", 13, status = "PAID"))
        waitUntil("request v13") { f.events.value.size == 2 }

        // Family events use the family_version baseline from hello.
        socket1.send(wsFamilyEvent("member.changed", 10))
        withContext(Dispatchers.Default) { delay(40) }
        assertEquals(2, f.events.value.size)
        socket1.send(wsFamilyEvent("member.changed", 11))
        waitUntil("family v11") { f.events.value.size == 3 }

        // Drop the connection; the client reconnects and hello resets per-entity versions.
        socket1.drop()
        waitUntil("disconnected") { !client.connected.value }
        val socket2 = f.factory.awaitSocket()
        waitUntil("second open") { f.factory.opened.value.size == 2 }
        waitUntil("reconnected") { client.connected.value }
        socket2.send(wsHello("fam-1", 5))
        waitUntil("hello resync 2") { f.resyncs.value.count { it.reason == ResyncReason.HELLO } >= 2 }

        socket2.send(wsRequestUpdated("req-1", 1))
        waitUntil("request v1 accepted after hello reset") { f.events.value.size == 4 }

        client.setForeground(false)
        waitUntil("closed on background") { socket2.closed }
        f.scope.cancel()
    }

    @Test
    fun pushNudgeWakesReconnectDuringLongBackoff() = runTest {
        val f = Fixture()
        val client = f.client(backoffBaseMs = 60_000L, backoffMaxMs = 60_000L)
        client.setEnabled(true)
        client.setForeground(true)
        val socket1 = f.factory.awaitSocket()
        waitUntil("connected") { client.connected.value }

        socket1.drop()
        waitUntil("disconnected") { !client.connected.value }
        client.nudge()
        waitUntil("nudged reconnect") { f.factory.opened.value.size == 2 }
        waitUntil("push resync") { f.resyncs.value.any { it.reason == ResyncReason.PUSH } }
        f.factory.awaitSocket()

        client.setForeground(false)
        f.scope.cancel()
    }

    @Test
    fun handshakeFailureRefreshesAccessTokenOnceAndRetriesWithNewToken() = runTest {
        val f = Fixture()
        f.factory.failNextOpen = true
        var refreshCalls = 0
        val client = f.client(refreshAccessToken = {
            refreshCalls++
            f.session.accessToken = "tok-2"
            "tok-2"
        })
        client.setEnabled(true)
        client.setForeground(true)

        waitUntil("retried with refreshed token") { f.factory.opened.value.size >= 2 }
        val tokens = f.factory.opened.value.map { it.second }
        assertEquals("tok-1", tokens.first())
        assertTrue("tok-2" in tokens)
        assertEquals(1, refreshCalls)
        f.factory.awaitSocket()
        f.scope.cancel()
    }

    @Test
    fun disabledOrBackgroundedClientDoesNotConnect() = runTest {
        val f = Fixture()
        val client = f.client()
        client.setEnabled(true)
        client.setForeground(false)
        withContext(Dispatchers.Default) { delay(60) }
        assertTrue(f.factory.opened.value.isEmpty())
        assertFalse(client.connected.value)
        f.scope.cancel()
    }

    @Test
    fun wsUrlMapsHttpSchemes() {
        assertEquals("ws://10.0.2.2:8080/v1/ws", RealtimeClient.wsUrl("http://10.0.2.2:8080/"))
        assertEquals("wss://parivaarpay.example/v1/ws", RealtimeClient.wsUrl("https://parivaarpay.example"))
    }
}
