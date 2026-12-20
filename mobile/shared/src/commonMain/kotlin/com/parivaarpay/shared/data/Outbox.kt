package com.parivaarpay.shared.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class OutboxOperation(
    val id: String,
    val kind: String,
    val idempotencyKey: String,
    val payloadJson: String,
    val createdAtMillis: Long,
    val attempts: Int = 0,
)

/** Durable store for pending state-changing operations (SQLite on Android). */
interface OutboxStore {
    fun loadAll(): List<OutboxOperation>
    fun save(operation: OutboxOperation)
    fun delete(id: String)
}

class InMemoryOutboxStore : OutboxStore {
    private val items = MutableStateFlow<List<OutboxOperation>>(emptyList())

    override fun loadAll(): List<OutboxOperation> = items.value

    override fun save(operation: OutboxOperation) {
        items.update { current ->
            current.filterNot { it.id == operation.id } + operation
        }
    }

    override fun delete(id: String) {
        items.update { current -> current.filterNot { it.id == id } }
    }
}

sealed interface CreateOutcome {
    data class Created(val request: PaymentRequest) : CreateOutcome
    data class Queued(val operationId: String, val idempotencyKey: String) : CreateOutcome
}

sealed interface OutboxResult {
    val operationId: String

    data class Created(override val operationId: String, val request: PaymentRequest) : OutboxResult
    data class Failed(override val operationId: String, val errorCode: String) : OutboxResult
}

/**
 * Write-ahead outbox for payment request creation (PRODUCT §8.6, D-5):
 * the request payload + stable idempotency key are persisted before the HTTP
 * attempt, retried with backoff, and removed only after a definite outcome.
 * This prevents duplicate requests across poor connectivity and app kills.
 */
class RequestOutbox(
    private val api: ApiClient,
    private val store: OutboxStore,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long,
    private val json: Json = ApiClient.defaultJson(),
    private val retryBaseMs: Long = 2_000L,
    private val retryMaxMs: Long = 30_000L,
) {
    private val _results = MutableSharedFlow<OutboxResult>(extraBufferCapacity = 32)
    val results: SharedFlow<OutboxResult> = _results.asSharedFlow()

    private val flushMutex = Mutex()
    private var workerJob: Job? = null

    fun start() {
        if (workerJob?.isActive == true) return
        workerJob = scope.launch {
            var waitMs = retryBaseMs
            while (isActive) {
                if (!hasPending()) {
                    waitMs = retryBaseMs
                    delay(1_000L)
                    continue
                }
                delay(waitMs)
                flushMutex.withLock { flushInternal() }
                waitMs = if (hasPending()) {
                    (waitMs * 2).coerceAtMost(retryMaxMs)
                } else {
                    retryBaseMs
                }
            }
        }
    }

    /** Best-effort immediate flush, e.g. after foregrounding or a push wakeup. */
    fun kick() {
        if (!hasPending()) return
        scope.launch { flushNow() }
    }

    suspend fun create(request: CreateRequestRequest, idempotencyKey: String): CreateOutcome {
        val operation = OutboxOperation(
            id = randomUuid(),
            kind = KIND_CREATE_REQUEST,
            idempotencyKey = idempotencyKey,
            payloadJson = json.encodeToString(request),
            createdAtMillis = nowMillis(),
        )
        store.save(operation)
        return try {
            val created = api.createRequest(request, idempotencyKey)
            store.delete(operation.id)
            CreateOutcome.Created(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (isRetryable(e)) {
                start()
                CreateOutcome.Queued(operation.id, idempotencyKey)
            } else {
                store.delete(operation.id)
                throw e
            }
        } catch (e: Exception) {
            start()
            CreateOutcome.Queued(operation.id, idempotencyKey)
        }
    }

    suspend fun flushNow() {
        flushMutex.withLock { flushInternal() }
    }

    fun cancel(operationId: String) {
        store.delete(operationId)
    }

    fun pendingOperations(): List<OutboxOperation> =
        store.loadAll().filter { it.kind == KIND_CREATE_REQUEST }

    private fun hasPending(): Boolean =
        store.loadAll().any { it.kind == KIND_CREATE_REQUEST }

    private suspend fun flushInternal() {
        val operations = store.loadAll()
            .filter { it.kind == KIND_CREATE_REQUEST }
            .sortedBy { it.createdAtMillis }
        for (operation in operations) {
            val request = try {
                json.decodeFromString(CreateRequestRequest.serializer(), operation.payloadJson)
            } catch (e: Exception) {
                store.delete(operation.id)
                _results.tryEmit(OutboxResult.Failed(operation.id, "INTERNAL"))
                continue
            }
            try {
                val created = api.createRequest(request, operation.idempotencyKey)
                // The user may have cancelled the queued request while the
                // HTTP call was in flight; do not resurrect a cancelled op.
                if (store.loadAll().none { it.id == operation.id }) continue
                store.delete(operation.id)
                _results.tryEmit(OutboxResult.Created(operation.id, created))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (store.loadAll().none { it.id == operation.id }) continue
                if (isRetryable(e)) {
                    store.save(operation.copy(attempts = operation.attempts + 1))
                    return
                }
                store.delete(operation.id)
                _results.tryEmit(OutboxResult.Failed(operation.id, e.code))
            } catch (e: Exception) {
                if (store.loadAll().none { it.id == operation.id }) continue
                store.save(operation.copy(attempts = operation.attempts + 1))
                return
            }
        }
    }

    companion object {
        const val KIND_CREATE_REQUEST = "CREATE_REQUEST"

        /**
         * Network errors, server restarts/5xx, rate limits, an in-progress
         * duplicate key, and missing-session errors are safe to retry with the
         * same idempotency key. Validation/snapshot/forbidden errors are final.
         */
        fun isRetryable(error: ApiException): Boolean {
            val status = error.problem.status
            if (status == 0 || status == 429 || status >= 500) return true
            return error.code in RETRYABLE_CODES
        }

        private val RETRYABLE_CODES = setOf(
            "NETWORK",
            "RATE_LIMITED",
            "NOT_READY",
            "INTERNAL",
            "IDEMPOTENCY_IN_PROGRESS",
            "UNAUTHENTICATED",
        )
    }
}
