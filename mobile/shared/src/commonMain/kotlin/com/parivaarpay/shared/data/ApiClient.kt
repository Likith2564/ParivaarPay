package com.parivaarpay.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Hand-written REST client matching docs/api/openapi.yaml. Access tokens are
 * refreshed once on 401 with single-flight rotation (D-2, D-4).
 */
class ApiClient(
    private val http: HttpClient,
    private val session: SessionStore,
    private val json: Json = defaultJson(),
) {
    private val refreshMutex = Mutex()

    companion object {
        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            isLenient = false
            encodeDefaults = true
        }

        private val explicitNullsJson: Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = true
            encodeDefaults = true
        }
    }

    private data class RawResponse(val status: Int, val body: String)

    // ---------------------------------------------------------------------
    // Unauthenticated device auth (D-1, D-2)
    // ---------------------------------------------------------------------

    suspend fun registerDevice(req: RegisterDeviceRequest): DeviceRegistration =
        publicCall(HttpMethod.Post, "/v1/devices", json.encodeToString(req)) { body ->
            json.decodeFromString<DeviceRegistration>(body)
        }

    suspend fun challenge(deviceId: String): ChallengeResponse =
        publicCall(HttpMethod.Post, "/v1/auth/challenge", json.encodeToString(ChallengeRequest(deviceId))) { body ->
            json.decodeFromString<ChallengeResponse>(body)
        }

    suspend fun exchangeToken(req: TokenRequest): TokenPair =
        publicCall(HttpMethod.Post, "/v1/auth/token", json.encodeToString(req)) { body ->
            json.decodeFromString<TokenPair>(body)
        }

    suspend fun refreshTokens(refreshToken: String): TokenPair =
        publicCall(HttpMethod.Post, "/v1/auth/refresh", json.encodeToString(RefreshRequest(refreshToken))) { body ->
            json.decodeFromString<TokenPair>(body)
        }

    // ---------------------------------------------------------------------
    // Family / members / shops
    // ---------------------------------------------------------------------

    suspend fun createFamily(req: CreateFamilyRequest): CreateFamilyResult =
        authorized(HttpMethod.Post, "/v1/families", json.encodeToString(req)) { body ->
            json.decodeFromString<CreateFamilyResult>(body)
        }

    suspend fun getFamily(): FamilyView =
        authorized(HttpMethod.Get, "/v1/families/me") { body ->
            json.decodeFromString<FamilyView>(body)
        }

    suspend fun updateRules(req: UpdateRulesRequest): Rules =
        // explicitNulls=true so clearing the optional co-sign threshold sends
        // `"cosignThresholdPaise": null` instead of omitting it (PATCH semantics).
        authorized(
            HttpMethod.Patch,
            "/v1/families/me/rules",
            explicitNullsJson.encodeToString(req),
        ) { body ->
            json.decodeFromString<Rules>(body)
        }

    suspend fun createInvite(role: String, idempotencyKey: String = randomUuid()): InviteResult =
        authorized(
            HttpMethod.Post,
            "/v1/invites",
            json.encodeToString(CreateInviteRequest(role)),
            idempotencyKey = idempotencyKey,
        ) { body -> json.decodeFromString<InviteResult>(body) }

    suspend fun redeemInvite(
        token: String,
        req: RedeemInviteRequest,
        idempotencyKey: String = randomUuid(),
    ): RedeemResult =
        authorized(
            HttpMethod.Post,
            "/v1/invites/${token.trim()}/redeem",
            json.encodeToString(req),
            idempotencyKey = idempotencyKey,
        ) { body -> json.decodeFromString<RedeemResult>(body) }

    suspend fun confirmMember(id: String): Member =
        authorized(HttpMethod.Post, "/v1/members/$id/confirm", "") { body ->
            json.decodeFromString<Member>(body)
        }

    suspend fun updateMember(id: String, req: UpdateMemberRequest): Member =
        authorized(HttpMethod.Patch, "/v1/members/$id", json.encodeToString(req)) { body ->
            json.decodeFromString<Member>(body)
        }

    suspend fun verifyAdminPin(memberId: String, pin: String): UnlockResult =
        authorized(HttpMethod.Post, "/v1/members/$memberId/verify-admin-pin", json.encodeToString(VerifyAdminPinRequest(pin))) { body ->
            json.decodeFromString<UnlockResult>(body)
        }

    suspend fun listShops(forMemberId: String? = null): List<Shop> {
        val query = if (forMemberId != null) listOf("forMemberId" to forMemberId) else emptyList()
        return authorized(HttpMethod.Get, "/v1/shops", query = query) { body ->
            json.decodeFromString<ShopList>(body).shops
        }
    }

    suspend fun createShop(req: CreateShopRequest): Shop =
        authorized(HttpMethod.Post, "/v1/shops", json.encodeToString(req)) { body ->
            json.decodeFromString<Shop>(body)
        }

    suspend fun updateShop(id: String, req: UpdateShopRequest): Shop =
        authorized(HttpMethod.Patch, "/v1/shops/$id", json.encodeToString(req)) { body ->
            json.decodeFromString<Shop>(body)
        }

    suspend fun deleteShop(id: String) {
        authorized(HttpMethod.Delete, "/v1/shops/$id", "") { }
    }

    suspend fun removeMember(id: String) {
        authorized(HttpMethod.Delete, "/v1/members/$id", "") { }
    }

    suspend fun listSafetyEvents(limit: Int? = null, cursor: String? = null): SafetyEventList {
        val query = buildList {
            if (limit != null) add("limit" to limit.toString())
            if (!cursor.isNullOrBlank()) add("cursor" to cursor)
        }
        return authorized(HttpMethod.Get, "/v1/safety-events", query = query) { body ->
            json.decodeFromString<SafetyEventList>(body)
        }
    }

    suspend fun ackSafetyEvent(id: String): SafetyEvent =
        authorized(HttpMethod.Patch, "/v1/safety-events/$id/ack", "") { body ->
            json.decodeFromString<SafetyEvent>(body)
        }

    suspend fun createSafetyEvent(req: CreateSafetyEventRequest, idempotencyKey: String = randomUuid()): SafetyEvent =
        authorized(
            HttpMethod.Post,
            "/v1/safety-events",
            json.encodeToString(req),
            idempotencyKey = idempotencyKey,
        ) { body -> json.decodeFromString<SafetyEvent>(body) }

    suspend fun listFraudReports(limit: Int? = null, cursor: String? = null): FraudReportList {
        val query = buildList {
            if (limit != null) add("limit" to limit.toString())
            if (!cursor.isNullOrBlank()) add("cursor" to cursor)
        }
        return authorized(HttpMethod.Get, "/v1/fraud-reports", query = query) { body ->
            json.decodeFromString<FraudReportList>(body)
        }
    }

    suspend fun createFraudReport(
        req: CreateFraudReportRequest,
        idempotencyKey: String = randomUuid(),
    ): FraudReport =
        authorized(
            HttpMethod.Post,
            "/v1/fraud-reports",
            json.encodeToString(req),
            idempotencyKey = idempotencyKey,
        ) { body -> json.decodeFromString<FraudReport>(body) }

    // ---------------------------------------------------------------------
    // Payment requests (D-7, D-9)
    // ---------------------------------------------------------------------

    suspend fun createRequest(req: CreateRequestRequest, idempotencyKey: String): PaymentRequest =
        authorized(
            HttpMethod.Post,
            "/v1/requests",
            json.encodeToString(req),
            idempotencyKey = idempotencyKey,
        ) { body -> json.decodeFromString<PaymentRequest>(body) }

    suspend fun listRequests(
        status: String? = null,
        requesterId: String? = null,
        cursor: String? = null,
        limit: Int? = null,
    ): PaymentRequestList {
        val query = buildList {
            if (!status.isNullOrBlank()) add("status" to status)
            if (!requesterId.isNullOrBlank()) add("requesterId" to requesterId)
            if (!cursor.isNullOrBlank()) add("cursor" to cursor)
            if (limit != null) add("limit" to limit.toString())
        }
        return authorized(HttpMethod.Get, "/v1/requests", query = query) { body ->
            json.decodeFromString<PaymentRequestList>(body)
        }
    }

    suspend fun getRequest(id: String): PaymentRequest =
        authorized(HttpMethod.Get, "/v1/requests/$id") { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    suspend fun cancelRequest(id: String): PaymentRequest =
        authorized(HttpMethod.Post, "/v1/requests/$id/cancel", "") { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    suspend fun declineRequest(id: String, req: DeclineRequest): PaymentRequest =
        authorized(HttpMethod.Post, "/v1/requests/$id/decline", json.encodeToString(req)) { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    suspend fun claimRequest(id: String): PaymentRequest =
        authorized(HttpMethod.Post, "/v1/requests/$id/claim", "") { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    suspend fun cosignRequest(id: String): PaymentRequest =
        authorized(HttpMethod.Post, "/v1/requests/$id/cosign", "") { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    suspend fun launchRequest(id: String): PaymentRequest =
        authorized(HttpMethod.Post, "/v1/requests/$id/launch", "") { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    suspend fun submitResult(id: String, req: ResultRequest): PaymentRequest =
        authorized(HttpMethod.Post, "/v1/requests/$id/result", json.encodeToString(req)) { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    suspend fun confirmRequest(id: String, req: ConfirmRequest): PaymentRequest =
        authorized(HttpMethod.Post, "/v1/requests/$id/confirm", json.encodeToString(req)) { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    suspend fun releaseRequest(id: String): PaymentRequest =
        authorized(HttpMethod.Post, "/v1/requests/$id/release", "") { body ->
            json.decodeFromString<PaymentRequest>(body)
        }

    // ---------------------------------------------------------------------
    // Real-time + push (M3, D-13)
    // ---------------------------------------------------------------------

    suspend fun getWsTicket(): WsTicket =
        authorized(HttpMethod.Post, "/v1/ws/ticket", "") { body ->
            json.decodeFromString<WsTicket>(body)
        }

    suspend fun setPushToken(pushToken: String) {
        authorized(
            HttpMethod.Put,
            "/v1/devices/me/push-token",
            json.encodeToString(PushTokenRequest(pushToken)),
        ) { }
    }

    /** Returns the current access token, refreshing it once when absent. */
    suspend fun ensureAccessToken(): String? {
        val token = session.accessToken
        if (token != null) return token
        return refreshTokensLocked(null)
    }

    /** Rotates the token pair once (single-flight), for WebSocket handshake retries. */
    suspend fun refreshAccessToken(): String? = refreshTokensLocked(session.accessToken)

    // ---------------------------------------------------------------------
    // HTTP plumbing
    // ---------------------------------------------------------------------

    private suspend fun <T> publicCall(
        method: HttpMethod,
        path: String,
        body: String? = null,
        parse: (String) -> T,
    ): T {
        val raw = execute(method, path, body, accessToken = null, query = emptyList(), idempotencyKey = null)
        if (raw.status in 200..299) return parseBody(raw.body, parse)
        throw ApiException(parseProblem(raw))
    }

    private suspend fun <T> authorized(
        method: HttpMethod,
        path: String,
        body: String? = null,
        query: List<Pair<String, String>> = emptyList(),
        idempotencyKey: String? = null,
        parse: (String) -> T,
    ): T {
        var token = session.accessToken
        if (token == null) {
            token = refreshTokensLocked(null)
        }
        if (token == null) {
            throw ApiException(Problem(status = 401, code = "UNAUTHENTICATED", detail = "Not signed in"))
        }
        var raw = execute(method, path, body, token, query, idempotencyKey)
        if (raw.status == 401) {
            val problem = runCatching { parseProblem(raw) }.getOrNull()
            val code = problem?.code
            if (code == "TOKEN_EXPIRED" || code == "UNAUTHENTICATED" || code == "TOKEN_STALE") {
                val refreshed = refreshTokensLocked(token)
                if (refreshed != null) {
                    raw = execute(method, path, body, refreshed, query, idempotencyKey)
                    if (raw.status in 200..299) return parseBody(raw.body, parse)
                    throw ApiException(parseProblem(raw))
                }
            }
            throw ApiException(problem ?: Problem(status = 401, code = "UNAUTHENTICATED", detail = "Not signed in"))
        }
        if (raw.status in 200..299) return parseBody(raw.body, parse)
        throw ApiException(parseProblem(raw))
    }

    /**
     * Single-flight refresh. [usedToken] is the access token that just failed;
     * if another coroutine already rotated it we reuse the new one.
     */
    private suspend fun refreshTokensLocked(usedToken: String?): String? = refreshMutex.withLock {
        val currentAccess = session.accessToken
        if (currentAccess != null && usedToken != null && currentAccess != usedToken) {
            return@withLock currentAccess
        }
        val refresh = session.refreshToken ?: return@withLock null
        try {
            val pair = refreshTokens(refresh)
            session.saveTokens(pair.accessToken, pair.refreshToken)
            pair.accessToken
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.code == "DEVICE_REVOKED" || e.code == "TOKEN_REUSED" || e.code == "UNAUTHENTICATED" ||
                e.code == "TOKEN_EXPIRED"
            ) {
                session.clearTokens()
            }
            null
        }
    }

    private suspend fun execute(
        method: HttpMethod,
        path: String,
        body: String?,
        accessToken: String?,
        query: List<Pair<String, String>>,
        idempotencyKey: String?,
    ): RawResponse {
        val base = session.baseUrl.trim().trimEnd('/')
        if (base.isEmpty()) {
            throw ApiException(Problem(status = 0, code = "NETWORK", detail = "Server address is empty"))
        }
        try {
            val response = http.request("$base$path") {
                this.method = method
                for ((k, v) in query) parameter(k, v)
                if (accessToken != null) header("Authorization", "Bearer $accessToken")
                if (idempotencyKey != null) header("Idempotency-Key", idempotencyKey)
                header("Accept", "application/json")
                if (body != null) {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
            return RawResponse(response.status.value, response.bodyAsText())
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(Problem(status = 0, code = "NETWORK", detail = e.message ?: "Network error"))
        }
    }

    private fun <T> parseBody(body: String, parse: (String) -> T): T = try {
        parse(body)
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(Problem(status = 500, code = "INTERNAL", detail = "Malformed server response"))
    }

    private fun parseProblem(raw: RawResponse): Problem {
        if (raw.body.isNotBlank()) {
            runCatching { json.decodeFromString<Problem>(raw.body) }.getOrNull()?.let { p ->
                if (p.code.isNotBlank()) return p.copy(status = if (p.status == 0) raw.status else p.status)
            }
        }
        val code = when (raw.status) {
            401 -> "UNAUTHENTICATED"
            403 -> "FORBIDDEN"
            404 -> "NOT_FOUND"
            429 -> "RATE_LIMITED"
            in 500..599 -> "INTERNAL"
            else -> "INTERNAL"
        }
        return Problem(status = raw.status, code = code, detail = "")
    }
}
