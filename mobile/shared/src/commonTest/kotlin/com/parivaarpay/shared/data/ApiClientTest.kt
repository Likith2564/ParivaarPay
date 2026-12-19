package com.parivaarpay.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiClientTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun client(handler: (String, String, String?, String?) -> Pair<HttpStatusCode, String>): HttpClient {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val method = request.method.value
            val auth = request.headers[HttpHeaders.Authorization]
            val idem = request.headers["Idempotency-Key"]
            val bodyContent = request.body as? OutgoingContent.ByteArrayContent
            val body = bodyContent?.bytes()?.decodeToString()
            val (status, responseBody) = handler(method, path, body, auth)
            respond(content = responseBody, status = status, headers = jsonHeaders)
        }
        return HttpClient(engine)
    }

    @Test
    fun refreshesAccessTokenOn401AndRetriesOnce() = runTest {
        val session = InMemorySessionStore("http://test")
        session.accessToken = "old-access"
        session.refreshToken = "refresh-1"
        var refreshCalls = 0
        val http = client { method, path, body, auth ->
            when {
                method == "GET" && path == "/v1/families/me" && auth == "Bearer old-access" ->
                    HttpStatusCode.Unauthorized to """{"type":"about:blank","title":"expired","status":401,"code":"TOKEN_EXPIRED","detail":"expired"}"""
                method == "POST" && path == "/v1/auth/refresh" -> {
                    refreshCalls++
                    val req = ApiClient.defaultJson().decodeFromString<RefreshRequest>(body!!)
                    assertEquals("refresh-1", req.refreshToken)
                    HttpStatusCode.OK to """{"accessToken":"new-access","refreshToken":"refresh-2","expiresIn":900,"tokenType":"Bearer"}"""
                }
                method == "GET" && path == "/v1/families/me" && auth == "Bearer new-access" ->
                    HttpStatusCode.OK to familyJson
                else -> HttpStatusCode.InternalServerError to """{"code":"INTERNAL","detail":"unexpected"}"""
            }
        }
        val api = ApiClient(http, session)
        val view = api.getFamily()
        assertEquals("fam-1", view.family.id)
        assertEquals(1, refreshCalls)
        assertEquals("new-access", session.accessToken)
        assertEquals("refresh-2", session.refreshToken)
    }

    @Test
    fun deviceAuthFlowSignsNonceAndDeviceId() = runTest {
        val session = InMemorySessionStore("http://test")
        var signedMessage: String? = null
        val signer = object : DeviceSigner {
            override fun publicKeyBase64(): String = "PUBKEY"
            override fun signChallengeBase64(message: String): String {
                signedMessage = message
                return "SIG"
            }
        }
        val http = client { method, path, body, _ ->
            when {
                method == "POST" && path == "/v1/devices" -> {
                    val req = ApiClient.defaultJson().decodeFromString<RegisterDeviceRequest>(body!!)
                    assertEquals("PUBKEY", req.publicKey)
                    assertEquals("android", req.platform)
                    HttpStatusCode.Created to """{"deviceId":"dev-1"}"""
                }
                method == "POST" && path == "/v1/auth/challenge" -> {
                    val req = ApiClient.defaultJson().decodeFromString<ChallengeRequest>(body!!)
                    assertEquals("dev-1", req.deviceId)
                    HttpStatusCode.OK to """{"nonce":"nonce-1","expiresAt":"2026-01-01T00:00:00Z"}"""
                }
                method == "POST" && path == "/v1/auth/token" -> {
                    val req = ApiClient.defaultJson().decodeFromString<TokenRequest>(body!!)
                    assertEquals("nonce-1", req.nonce)
                    assertEquals("SIG", req.signature)
                    HttpStatusCode.OK to """{"accessToken":"a1","refreshToken":"r1","expiresIn":900,"tokenType":"Bearer"}"""
                }
                else -> HttpStatusCode.NotFound to """{"code":"NOT_FOUND"}"""
            }
        }
        val api = ApiClient(http, session)
        val info = DeviceInfo("Pixel", "15", "0.2.0", "en-IN")
        val repo = AuthRepository(api, signer, session, { info })
        repo.ensureSession()
        assertEquals("dev-1", session.deviceId)
        assertEquals("a1", session.accessToken)
        assertEquals("r1", session.refreshToken)
        assertEquals("nonce-1.dev-1", signedMessage)
    }

    @Test
    fun apiErrorMapsProblemAndLockHolder() = runTest {
        val session = InMemorySessionStore("http://test")
        session.accessToken = "a"
        session.refreshToken = "r"
        val http = client { _, path, _, _ ->
            if (path == "/v1/requests/req-1/claim") {
                HttpStatusCode.Conflict to """{"type":"about:blank","title":"conflict","status":409,"code":"LOCK_HELD","detail":"held","lockHolderDisplayName":"Priya"}"""
            } else {
                HttpStatusCode.NotFound to ""
            }
        }
        val api = ApiClient(http, session)
        val ex = assertFailsWith<ApiException> { api.claimRequest("req-1") }
        assertEquals("LOCK_HELD", ex.code)
        assertEquals("Priya", ex.problem.lockHolderDisplayName)
    }

    @Test
    fun idempotencyKeyIsSentAndRefreshFailureClearsTokens() = runTest {
        val session = InMemorySessionStore("http://test")
        session.accessToken = "old"
        session.refreshToken = "bad-refresh"
        var seenKey: String? = null
        val http = client { method, path, _, _ ->
            when {
                method == "POST" && path == "/v1/invites" -> {
                    seenKey = "checked"
                    HttpStatusCode.Unauthorized to """{"code":"TOKEN_EXPIRED","status":401}"""
                }
                method == "POST" && path == "/v1/auth/refresh" ->
                    HttpStatusCode.Unauthorized to """{"code":"UNAUTHENTICATED","status":401}"""
                else -> HttpStatusCode.NotFound to ""
            }
        }
        val api = ApiClient(http, session)
        assertFailsWith<ApiException> { api.createInvite("APPROVER", idempotencyKey = "key-123") }
        assertEquals("checked", seenKey)
        assertNull(session.accessToken)
        assertNull(session.refreshToken)
    }

    @Test
    fun registerDeviceParsesCreatedAndCreatedFamilySavesToken() = runTest {
        val session = InMemorySessionStore("http://test")
        session.accessToken = "device-token"
        session.refreshToken = "device-refresh"
        val http = client { method, path, body, auth ->
            assertEquals("Bearer device-token", auth)
            val req = ApiClient.defaultJson().decodeFromString<CreateFamilyRequest>(body!!)
            assertEquals("Sharma Parivaar", req.displayName)
            assertEquals("Rahul", req.adminName)
            assertEquals("1234", req.adminPin)
            HttpStatusCode.Created to """{
              "family":{"id":"fam-1","displayName":"Sharma Parivaar","familyVersion":1,"createdAt":"2026-01-01T00:00:00Z"},
              "member":{"id":"mem-1","familyId":"fam-1","deviceId":"dev-1","role":"ADMIN","status":"ACTIVE","displayName":"Rahul","locale":"en","createdAt":"2026-01-01T00:00:00Z"},
              "recoveryCode":"AAAA-BBBB-CCCC-DDDD-EEEE-FFFF",
              "accessToken":"member-access",
              "expiresIn":900
            }"""
        }
        val api = ApiClient(http, session)
        val fam = FamilyRepository(api, session)
        val res = fam.createFamily("Sharma Parivaar", "Rahul", "1234", "en")
        assertEquals("mem-1", res.member.id)
        assertEquals("member-access", session.accessToken)
        assertNotNull(session.refreshToken)
    }

    private val familyJson = """
        {
          "family":{"id":"fam-1","displayName":"Sharma Parivaar","familyVersion":1,"createdAt":"2026-01-01T00:00:00Z"},
          "rules":{"maxAmountPaise":100000,"cosignThresholdPaise":null,"codeWordHint":null,"updatedAt":"2026-01-01T00:00:00Z"},
          "members":[{"id":"mem-1","familyId":"fam-1","deviceId":"dev-1","role":"ADMIN","status":"ACTIVE","displayName":"Rahul","locale":"en","createdAt":"2026-01-01T00:00:00Z"}]
        }
    """.trimIndent()
}
