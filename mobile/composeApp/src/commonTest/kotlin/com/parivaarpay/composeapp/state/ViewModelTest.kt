package com.parivaarpay.composeapp.state

import com.parivaarpay.shared.data.ApiClient
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.data.AuthRepository
import com.parivaarpay.shared.data.DeviceInfo
import com.parivaarpay.shared.data.DeviceSigner
import com.parivaarpay.shared.data.FamilyRepository
import com.parivaarpay.shared.data.InMemoryOutboxStore
import com.parivaarpay.shared.data.InMemorySessionStore
import com.parivaarpay.shared.data.PlatformServices
import com.parivaarpay.shared.data.PushRepository
import com.parivaarpay.shared.data.RealtimeChannel
import com.parivaarpay.shared.data.RealtimeEvent
import com.parivaarpay.shared.data.RealtimeResync
import com.parivaarpay.shared.data.RequestOutbox
import com.parivaarpay.shared.data.RequestRepository
import com.parivaarpay.shared.data.ResyncReason
import com.parivaarpay.shared.data.SafetySnapshot
import com.parivaarpay.shared.data.UpiLaunchResult
import com.parivaarpay.shared.domain.Roles
import com.parivaarpay.shared.domain.upi.UpiUriBuilder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private data class SeenRequest(
    val method: String,
    val path: String,
    val query: String,
    val body: String?,
    val idempotencyKey: String?,
)

/** Thread-safe request log shared between the MockEngine and the test. */
private class SeenLog : AbstractList<SeenRequest>() {
    private val flow = MutableStateFlow<List<SeenRequest>>(emptyList())
    override val size: Int get() = flow.value.size
    override fun get(index: Int): SeenRequest = flow.value[index]
    fun record(item: SeenRequest) {
        flow.update { it + item }
    }
}

private class FakePlatform : PlatformServices {
    var now = 1_000_000L
    var upiApp = true
    var upiResult: UpiLaunchResult = UpiLaunchResult.Returned("Status=SUCCESS&txnRef=UTR1")
    var scannerResult: String? = null
    var lastUpiUri: String? = null
    var lastSnapshotQrSource: String? = null
    var secureScreen: Boolean? = null
    val copied = mutableListOf<Pair<String, String>>()
    val shared = mutableListOf<String>()
    val spoken = mutableListOf<String>()
    val dialed = mutableListOf<String?>()
    val locales = mutableListOf<String>()

    override fun deviceInfo(): DeviceInfo = DeviceInfo("Pixel", "15", "0.2.0", "en")

    override fun captureSafetySnapshot(qrSource: String): SafetySnapshot {
        lastSnapshotQrSource = qrSource
        return SafetySnapshot(capturedAt = "2026-01-01T00:00:00Z", qrSource = qrSource, deviceLocalHour = 12)
    }

    override fun launchQrScanner(onResult: (String?) -> Unit) {
        onResult(scannerResult)
    }

    override fun launchUpiPayment(upiUri: String, onResult: (UpiLaunchResult) -> Unit) {
        lastUpiUri = upiUri
        onResult(upiResult)
    }

    override fun hasUpiApp(): Boolean = upiApp

    override fun speak(text: String, localeTag: String) {
        spoken += text
    }

    override fun dialByName(name: String?) {
        dialed += name
    }

    override fun copyToClipboard(label: String, text: String) {
        copied += label to text
    }

    override fun shareText(text: String) {
        shared += text
    }

    override fun setSecureScreen(enabled: Boolean) {
        secureScreen = enabled
    }

    override fun setAppLocale(languageTag: String) {
        locales += languageTag
    }

    override fun formatTime(isoTimestamp: String): String = isoTimestamp

    override fun nowMillis(): Long = now
}

private fun memberJson(
    id: String,
    role: String,
    status: String = "ACTIVE",
    deviceId: String = "dev-$id",
    name: String = id,
): String = """
    {"id":"$id","familyId":"fam-1","deviceId":"$deviceId","role":"$role","status":"$status",
     "displayName":"$name","locale":"en","createdAt":"2026-01-01T00:00:00Z"}
""".trimIndent()

private fun familyJson(
    members: List<String>,
    maxAmountPaise: Long = 500_000L,
    familyName: String = "Sharma Parivaar",
): String = """
    {"family":{"id":"fam-1","displayName":"$familyName","familyVersion":1,"createdAt":"2026-01-01T00:00:00Z"},
     "rules":{"maxAmountPaise":$maxAmountPaise,"cosignThresholdPaise":null,"codeWordHint":null,"updatedAt":"2026-01-01T00:00:00Z"},
     "members":[${members.joinToString(",")}]}
""".trimIndent()

private fun requestJson(
    id: String = "req-1",
    requesterId: String = "mem-maa",
    status: String = "PENDING",
    version: Int = 1,
    riskLevel: String = "GREEN",
    riskScore: Int = 10,
    riskReasons: String = "[]",
    amountPaise: Long = 25_000L,
    payeeVpa: String = "shop@upi",
    payeeName: String = "Corner Shop",
    isMerchant: Boolean = true,
    cosignRequired: Boolean = false,
    cosignedBy: String? = null,
    lockHolderId: String? = null,
    lockHolderDisplayName: String? = null,
    launchedAt: String? = null,
    decidedBy: String? = null,
    declineReasonCode: String? = null,
    declineNote: String? = null,
    upiTxnRef: String? = null,
): String {
    val extras = buildString {
        if (cosignRequired) append(""","cosignRequired":true""")
        if (cosignedBy != null) append(""","cosignedBy":"$cosignedBy"""")
        if (lockHolderId != null) append(""","lockHolderId":"$lockHolderId"""")
        if (lockHolderDisplayName != null) append(""","lockHolderDisplayName":"$lockHolderDisplayName"""")
        if (launchedAt != null) append(""","launchedAt":"$launchedAt"""")
        if (decidedBy != null) append(""","decidedBy":"$decidedBy"""")
        if (declineReasonCode != null) append(""","declineReasonCode":"$declineReasonCode"""")
        if (declineNote != null) append(""","declineNote":"$declineNote"""")
        if (upiTxnRef != null) append(""","upiTxnRef":"$upiTxnRef"""")
    }
    return """
        {"id":"$id","shortId":"AB12CD","familyId":"fam-1","requesterId":"$requesterId",
         "payeeVpa":"$payeeVpa","payeeName":"$payeeName","isMerchant":$isMerchant,
         "amountPaise":$amountPaise,"qrSource":"CAMERA","status":"$status","version":$version,
         "riskScore":$riskScore,"riskLevel":"$riskLevel","riskReasons":$riskReasons,
         "riskEngineVersion":"risk-v1","createdAt":"2026-01-01T00:00:00Z","expiresAt":"2026-01-02T00:00:00Z",
         "updatedAt":"2026-01-01T00:01:00Z"$extras}
    """.trimIndent()
}

private class FakeRealtimeChannel : RealtimeChannel {
    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    private val _resyncs = MutableSharedFlow<RealtimeResync>(extraBufferCapacity = 32)
    private val _connected = MutableStateFlow(false)
    override val events: SharedFlow<RealtimeEvent> = _events
    override val resyncs: SharedFlow<RealtimeResync> = _resyncs
    override val connected: StateFlow<Boolean> = _connected
    var enabledFlag = false
    var foregroundFlag = false
    var nudges = 0

    override fun setForeground(foreground: Boolean) {
        foregroundFlag = foreground
    }

    override fun setEnabled(enabled: Boolean) {
        enabledFlag = enabled
    }

    override fun nudge() {
        nudges++
    }

    fun emit(event: RealtimeEvent) {
        _events.tryEmit(event)
    }

    fun resync(reason: ResyncReason = ResyncReason.HELLO) {
        _resyncs.tryEmit(RealtimeResync(reason))
    }
}

private class Harness(
    val session: InMemorySessionStore,
    val platform: FakePlatform,
    val seen: SeenLog,
    val container: AppContainer,
    val realtime: FakeRealtimeChannel,
    val outboxStore: InMemoryOutboxStore,
)

private fun harness(
    session: InMemorySessionStore = InMemorySessionStore("http://test"),
    platform: FakePlatform = FakePlatform(),
    realtime: FakeRealtimeChannel = FakeRealtimeChannel(),
    outboxRetryBaseMs: Long = 2_000L,
    route: (SeenRequest) -> Pair<Int, String>,
): Harness {
    val seen = SeenLog()
    val engine = MockEngine { request ->
        val body = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString()
        val item = SeenRequest(
            method = request.method.value,
            path = request.url.encodedPath,
            query = request.url.encodedQuery,
            body = body,
            idempotencyKey = request.headers["Idempotency-Key"],
        )
        seen.record(item)
        val (status, json) = route(item)
        respond(
            content = json,
            status = HttpStatusCode.fromValue(status),
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
        )
    }
    val api = ApiClient(HttpClient(engine), session)
    val signer = object : DeviceSigner {
        override fun publicKeyBase64(): String = "PUBKEY"
        override fun signChallengeBase64(message: String): String = "SIG"
    }
    val auth = AuthRepository(api, signer, session) { DeviceInfo("Pixel", "15", "0.2.0", "en") }
    val outboxStore = InMemoryOutboxStore()
    val outbox = RequestOutbox(
        api = api,
        store = outboxStore,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        nowMillis = { platform.nowMillis() },
        retryBaseMs = outboxRetryBaseMs,
    )
    val container = AppContainer(
        session = session,
        platform = platform,
        api = api,
        auth = auth,
        family = FamilyRepository(api, session),
        requests = RequestRepository(api),
        realtime = realtime,
        outbox = outbox,
        push = PushRepository(api),
    )
    return Harness(session, platform, seen, container, realtime, outboxStore)
}

private fun deviceAuthRoutes(req: SeenRequest): Pair<Int, String>? = when {
    req.method == "POST" && req.path == "/v1/devices" ->
        201 to """{"deviceId":"dev-1"}"""
    req.method == "POST" && req.path == "/v1/auth/challenge" ->
        200 to """{"nonce":"nonce-1","expiresAt":"2026-01-01T00:05:00Z"}"""
    req.method == "POST" && req.path == "/v1/auth/token" ->
        200 to """{"accessToken":"a1","refreshToken":"r1","expiresIn":900,"tokenType":"Bearer"}"""
    else -> null
}

/**
 * ViewModels launch work on a real background scope; Ktor's MockEngine also
 * dispatches on its own dispatcher, so tests wait on observable state instead
 * of using virtual time.
 */
private fun vmScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

private suspend fun waitUntil(message: String, condition: () -> Boolean) {
    withContext(Dispatchers.Default) {
        var attempts = 0
        while (!condition()) {
            attempts++
            if (attempts > 1000) throw AssertionError("Timed out waiting for: $message")
            delay(5)
        }
    }
}

class ViewModelTest {

    // ---------------------------------------------------------------------
    // App boot / onboarding (F-ONB-01..05, F-FAM-01..03)
    // ---------------------------------------------------------------------

    @Test
    fun appBootCreateFamilyRecoveryThenReady() = runTest {
        val platform = FakePlatform()
        val h = harness(platform = platform) { req ->
            deviceAuthRoutes(req) ?: when {
                req.method == "POST" && req.path == "/v1/families" -> 201 to """
                    {"family":{"id":"fam-1","displayName":"Sharma Parivaar","familyVersion":1,"createdAt":"2026-01-01T00:00:00Z"},
                     "member":${memberJson("mem-admin", "ADMIN", name = "Rahul")},
                     "recoveryCode":"RC-12345","accessToken":"a2","expiresIn":900}
                """.trimIndent()
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = AppViewModel(h.container, vmScope())
        vm.start()
        waitUntil("onboarding") { vm.state.value is AppState.Onboarding }
        assertEquals("http://test", (vm.state.value as AppState.Onboarding).baseUrl)

        vm.chooseAdmin()
        vm.createFamily("Rahul", "Sharma Parivaar", "1234", "9999")
        assertEquals("validation_pin_mismatch", (vm.state.value as AppState.AdminSetup).validationKey)

        vm.createFamily("Rahul", "Sharma Parivaar", "1234", "1234")
        waitUntil("recovery") { vm.state.value is AppState.Recovery }
        val recovery = assertIs<AppState.Recovery>(vm.state.value)
        assertEquals("RC-12345", recovery.code)
        assertEquals("mem-admin", h.session.memberId)
        assertEquals("a2", h.session.accessToken)

        vm.copyRecoveryCode()
        assertEquals("RC-12345", platform.copied.last().second)

        vm.acknowledgeRecovery()
        val ready = assertIs<AppState.Ready>(vm.state.value)
        assertEquals("mem-admin", ready.memberId)
        assertEquals(Roles.ADMIN, ready.role)
        assertEquals("Sharma Parivaar", ready.familyName)
    }

    @Test
    fun appJoinRedeemPendingThenReadyOnAdminConfirm() = runTest {
        val session = InMemorySessionStore("http://test").apply {
            deviceId = "dev-1"
            accessToken = "a1"
            refreshToken = "r1"
        }
        var confirmed = false
        val h = harness(session) { req ->
            when {
                req.method == "POST" && req.path == "/v1/invites/tok_1234567890abcdef/redeem" -> 201 to """
                    {"member":${memberJson("mem-maa", "PROTECTED", status = "PENDING_CONFIRMATION", deviceId = "dev-1", name = "Maa")},
                     "accessToken":"a2","expiresIn":900}
                """.trimIndent()
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyJson(
                    listOf(
                        memberJson("mem-admin", "ADMIN", name = "Rahul"),
                        memberJson(
                            "mem-maa",
                            "PROTECTED",
                            status = if (confirmed) "ACTIVE" else "PENDING_CONFIRMATION",
                            deviceId = "dev-1",
                            name = "Maa",
                        ),
                    ),
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = AppViewModel(h.container, vmScope())
        vm.start()
        waitUntil("onboarding") { vm.state.value is AppState.Onboarding }
        vm.chooseJoin(Roles.PROTECTED)
        vm.onInviteInputChange("http://parivaarpay.local/i/tok_1234567890abcdef")
        vm.joinWithInvite("Maa")
        waitUntil("pending") { vm.state.value is AppState.Pending }
        val pending = vm.state.value as AppState.Pending
        assertEquals("mem-maa", pending.memberId)
        assertEquals("Maa", pending.displayName)
        assertNotNull(h.seen.firstOrNull { it.path.endsWith("/redeem") }?.idempotencyKey)
        assertEquals("a2", h.session.accessToken)
        assertEquals("mem-maa", h.session.memberId)

        val beforePoll = h.seen.size
        vm.checkPending()
        waitUntil("first poll request") { h.seen.size > beforePoll }
        withContext(Dispatchers.Default) { delay(60) }
        assertIs<AppState.Pending>(vm.state.value)

        confirmed = true
        vm.checkPending()
        waitUntil("ready after admin confirm") { vm.state.value is AppState.Ready }
        val ready = vm.state.value as AppState.Ready
        assertEquals("mem-maa", ready.memberId)
        assertEquals(Roles.PROTECTED, ready.role)
        assertEquals("Sharma Parivaar", ready.familyName)
    }

    @Test
    fun appDeviceRevokedShowsBlocked() = runTest {
        val session = InMemorySessionStore("http://test").apply {
            deviceId = "dev-1"
            accessToken = "a1"
            refreshToken = "r1"
            memberId = "mem-admin"
        }
        val h = harness(session) { req ->
            if (req.method == "GET" && req.path == "/v1/families/me") {
                403 to """{"code":"DEVICE_REVOKED","status":403,"detail":"revoked"}"""
            } else {
                404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = AppViewModel(h.container, vmScope())
        vm.start()
        waitUntil("blocked") { vm.state.value == AppState.Blocked }
    }

    // ---------------------------------------------------------------------
    // MAA mode (F-PAY-01..10, F-CONF-03..05, F-ONB-06)
    // ---------------------------------------------------------------------

    private fun maaFamily(): String = familyJson(
        listOf(
            memberJson("mem-admin", "ADMIN", name = "Rahul"),
            memberJson("mem-maa", "PROTECTED", deviceId = "dev-1", name = "Maa"),
        ),
        maxAmountPaise = 500_000L,
    )

    @Test
    fun maaScanAmountValidationAndSubmitThenPaid() = runTest {
        val session = InMemorySessionStore("http://test").apply {
            deviceId = "dev-1"
            accessToken = "a1"
            refreshToken = "r1"
            memberId = "mem-maa"
            memberRole = Roles.PROTECTED
            locale = "en"
        }
        val platform = FakePlatform()
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to maaFamily()
                req.method == "GET" && req.path == "/v1/shops" -> 200 to """{"shops":[]}"""
                req.method == "POST" && req.path == "/v1/requests" -> 200 to requestJson()
                req.method == "GET" && req.path == "/v1/requests/req-1" -> 200 to requestJson(
                    status = "PAID",
                    decidedBy = "mem-admin",
                    upiTxnRef = "UTR-123",
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = MaaViewModel(h.container, "mem-maa", vmScope())
        vm.start()
        waitUntil("home") { vm.state.value.screen is MaaScreen.Home }
        assertEquals("Rahul", vm.state.value.adminName)

        vm.handleScanned("upi://pay?pa=shop@upi&pn=Corner%20Shop&cu=INR")
        val amount = assertIs<MaaScreen.Amount>(vm.state.value.screen)
        assertEquals("shop@upi", amount.payee.vpa)
        assertEquals("Corner Shop", amount.payee.name)
        assertEquals("CAMERA", amount.payee.qrSource)

        vm.onAmountDigit('0')
        vm.submitRequest()
        assertEquals("maa_amount_too_low", (vm.state.value.screen as MaaScreen.Amount).validationKey)

        vm.onAmountBackspace()
        for (digit in "6000") vm.onAmountDigit(digit)
        vm.submitRequest()
        assertEquals("maa_amount_too_high", (vm.state.value.screen as MaaScreen.Amount).validationKey)

        for (i in 0 until 4) vm.onAmountBackspace()
        for (digit in "250") vm.onAmountDigit(digit)
        vm.submitRequest()
        waitUntil("waiting") { vm.state.value.screen is MaaScreen.Waiting }

        assertEquals("req-1", vm.state.value.activeRequest?.id)
        val createCall = h.seen.last { it.method == "POST" && it.path == "/v1/requests" }
        assertNotNull(createCall.idempotencyKey)
        val body = createCall.body.orEmpty()
        assertTrue(body.contains(""""amountPaise":25000"""), body)
        assertTrue(body.contains(""""payeeVpa":"shop@upi""""), body)
        assertTrue(body.contains(""""payeeName":"Corner Shop""""), body)
        assertTrue(body.contains(""""qrSource":"CAMERA""""), body)
        assertEquals("CAMERA", platform.lastSnapshotQrSource)

        vm.refreshActive()
        waitUntil("paid") { vm.state.value.screen is MaaScreen.Paid }
        assertEquals("UTR-123", vm.state.value.activeRequest?.upiTxnRef)
    }

    @Test
    fun maaStaleSnapshotRetriesWithFreshKeyAndCancelShowsNotPaid() = runTest {
        val session = InMemorySessionStore("http://test").apply {
            deviceId = "dev-1"
            accessToken = "a1"
            refreshToken = "r1"
            memberId = "mem-maa"
            memberRole = Roles.PROTECTED
        }
        var posts = 0
        val h = harness(session) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to maaFamily()
                req.method == "GET" && req.path == "/v1/shops" -> 200 to """{"shops":[]}"""
                req.method == "POST" && req.path == "/v1/requests" -> {
                    posts++
                    if (posts == 1) {
                        422 to """{"code":"SNAPSHOT_STALE","status":422,"detail":"stale"}"""
                    } else {
                        200 to requestJson(amountPaise = 12_050L)
                    }
                }
                req.method == "POST" && req.path == "/v1/requests/req-1/cancel" -> 200 to requestJson(
                    status = "CANCELLED",
                    amountPaise = 12_050L,
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = MaaViewModel(h.container, "mem-maa", vmScope())
        vm.start()
        waitUntil("home") { vm.state.value.screen is MaaScreen.Home }
        vm.handleScanned("upi://pay?pa=shop@upi&pn=Shop&am=120.50&cu=INR")
        val initial = assertIs<MaaScreen.Amount>(vm.state.value.screen)
        assertEquals(12_050L, initial.payee.fixedAmountPaise)

        vm.submitRequest()
        waitUntil("stale error") {
            val s = vm.state.value.screen
            s is MaaScreen.Amount && s.errorCode == "SNAPSHOT_STALE" && !s.submitting
        }
        val stale = vm.state.value.screen as MaaScreen.Amount
        assertNotEquals(initial.idempotencyKey, stale.idempotencyKey)

        vm.submitRequest()
        waitUntil("waiting") { vm.state.value.screen is MaaScreen.Waiting }
        val postKeys = h.seen.filter { it.method == "POST" && it.path == "/v1/requests" }.map { it.idempotencyKey }
        assertEquals(2, postKeys.size)
        assertNotEquals(postKeys[0], postKeys[1])
        assertTrue(postKeys.all { !it.isNullOrBlank() })

        vm.cancelActiveRequest()
        waitUntil("not paid") { vm.state.value.screen is MaaScreen.NotPaid }
        val notPaid = vm.state.value.screen as MaaScreen.NotPaid
        assertEquals("CANCELLED", notPaid.status)
    }

    @Test
    fun maaPinGateUnlocksAndChangesLanguage() = runTest {
        val session = InMemorySessionStore("http://test").apply {
            deviceId = "dev-1"
            accessToken = "a1"
            refreshToken = "r1"
            memberId = "mem-maa"
            memberRole = Roles.PROTECTED
            locale = "en"
        }
        val platform = FakePlatform()
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to maaFamily()
                req.method == "GET" && req.path == "/v1/shops" -> 200 to """{"shops":[]}"""
                req.method == "POST" && req.path == "/v1/members/mem-maa/verify-admin-pin" ->
                    200 to """{"unlockToken":"unlock-1","expiresIn":300}"""
                req.method == "PATCH" && req.path == "/v1/members/mem-maa" ->
                    200 to memberJson("mem-maa", "PROTECTED", deviceId = "dev-1", name = "Maa")
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = MaaViewModel(h.container, "mem-maa", vmScope())
        vm.start()
        waitUntil("home") { vm.state.value.screen is MaaScreen.Home }
        vm.openSettings()
        assertIs<MaaScreen.PinGate>(vm.state.value.screen)
        vm.onPinChange("12")
        vm.unlockSettings()
        assertEquals("INVALID_PIN", (vm.state.value.screen as MaaScreen.PinGate).errorCode)

        vm.onPinChange("1234")
        vm.unlockSettings()
        waitUntil("settings unlocked") { vm.state.value.screen is MaaScreen.Settings }
        val pinCall = h.seen.first { it.path.endsWith("/verify-admin-pin") }
        assertTrue(pinCall.body.orEmpty().contains(""""pin":"1234""""))

        vm.setLanguage("hi")
        waitUntil("language saved") { session.locale == "hi" && vm.state.value.screen is MaaScreen.Settings && (vm.state.value.screen as MaaScreen.Settings).errorCode == null && !(vm.state.value.screen as MaaScreen.Settings).languageSaving }
        assertEquals(listOf("hi"), platform.locales)
        val patch = h.seen.first { it.method == "PATCH" && it.path == "/v1/members/mem-maa" }
        assertTrue(patch.body.orEmpty().contains(""""locale":"hi""""))
    }

    // ---------------------------------------------------------------------
    // FAMILY mode (F-APR-01..07, F-CONF-01..05, F-FAM-01..07)
    // ---------------------------------------------------------------------

    private fun familySession() = InMemorySessionStore("http://test").apply {
        deviceId = "dev-1"
        accessToken = "a1"
        refreshToken = "r1"
        memberId = "mem-admin"
        memberRole = Roles.ADMIN
        locale = "en"
    }

    private fun familyWithMaa(): String = familyJson(
        listOf(
            memberJson("mem-admin", "ADMIN", name = "Rahul"),
            memberJson("mem-maa", "PROTECTED", deviceId = "dev-2", name = "Maa"),
        ),
    )

    @Test
    fun familyApprovesGreenRequestLaunchesUpiAndMarksPaid() = runTest {
        val platform = FakePlatform()
        val session = familySession()
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyWithMaa()
                req.method == "GET" && req.path == "/v1/requests" -> 200 to """{"requests":[${requestJson()}]}"""
                req.method == "POST" && req.path == "/v1/requests/req-1/claim" -> 200 to requestJson(
                    status = "APPROVING",
                    lockHolderId = "mem-admin",
                    lockHolderDisplayName = "Rahul",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/launch" -> 200 to requestJson(
                    status = "APPROVING",
                    lockHolderId = "mem-admin",
                    lockHolderDisplayName = "Rahul",
                    launchedAt = "2026-01-01T00:02:00Z",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/result" -> 200 to requestJson(
                    status = "PAID",
                    lockHolderId = "mem-admin",
                    launchedAt = "2026-01-01T00:02:00Z",
                    decidedBy = "mem-admin",
                    upiTxnRef = "UTR1",
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = FamilyViewModel(h.container, "mem-admin", vmScope())
        vm.start()
        waitUntil("family loaded") { !vm.state.value.loading && vm.state.value.requests.size == 1 }
        vm.selectRequest("req-1")
        assertEquals(true, platform.secureScreen)
        assertTrue(vm.canApproveSelected())

        vm.payWithUpi()
        waitUntil("paid") { vm.state.value.selected?.status == "PAID" && !vm.state.value.busy }
        val selected = vm.state.value.selected
        assertEquals("UTR1", selected?.upiTxnRef)
        assertEquals(true, platform.secureScreen)
        vm.closeDetail()
        assertEquals(false, platform.secureScreen)

        val uri = platform.lastUpiUri
        assertNotNull(uri)
        assertTrue(uri.startsWith("upi://pay?"), uri)
        assertTrue(uri.contains("pa=shop%40upi"), uri)
        assertTrue(uri.contains("am=250.00"), uri)
        assertTrue(uri.contains("tr=PPAB12CD"), uri)

        val resultCall = h.seen.first { it.path.endsWith("/result") }
        assertTrue(resultCall.body.orEmpty().contains(""""status":"SUCCESS""""))
        assertTrue(resultCall.body.orEmpty().contains(""""txnRef":"UTR1""""))
        val launchCall = h.seen.first { it.path.endsWith("/launch") }
        assertTrue(h.seen.indexOf(launchCall) > h.seen.indexOfFirst { it.path.endsWith("/claim") })
    }

    @Test
    fun familyRedGateCountdownAndCallThenPay() = runTest {
        val platform = FakePlatform()
        val session = familySession()
        val redRequest = requestJson(riskLevel = "RED", riskScore = 70)
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyWithMaa()
                req.method == "GET" && req.path == "/v1/requests" -> 200 to """{"requests":[$redRequest]}"""
                req.method == "POST" && req.path == "/v1/requests/req-1/claim" -> 200 to requestJson(
                    status = "APPROVING",
                    riskLevel = "RED",
                    lockHolderId = "mem-admin",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/launch" -> 200 to requestJson(
                    status = "APPROVING",
                    riskLevel = "RED",
                    lockHolderId = "mem-admin",
                    launchedAt = "2026-01-01T00:02:00Z",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/result" -> 200 to requestJson(
                    status = "PAID",
                    riskLevel = "RED",
                    upiTxnRef = "UTR1",
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = FamilyViewModel(h.container, "mem-admin", vmScope())
        vm.start()
        waitUntil("family loaded") { !vm.state.value.loading && vm.state.value.requests.size == 1 }
        vm.selectRequest("req-1")
        assertEquals(60, vm.redGateRemainingSeconds())
        assertEquals(false, vm.redGateSatisfied())

        vm.payWithUpi()
        assertTrue(h.seen.none { it.path.endsWith("/claim") }, "red gate must block payment before call/wait")

        platform.now += 30_000L
        vm.tick()
        assertEquals(30, vm.redGateRemainingSeconds())
        assertEquals(false, vm.redGateSatisfied())

        vm.callRequester()
        assertEquals("Maa", platform.dialed.last())
        assertEquals(true, vm.redGateSatisfied())
        assertEquals(0, vm.redGateRemainingSeconds())

        vm.payWithUpi()
        waitUntil("paid") { vm.state.value.selected?.status == "PAID" }
    }

    @Test
    fun familyCosignRequiredBeforePay() = runTest {
        val platform = FakePlatform()
        val session = familySession()
        val cosignRequest = requestJson(cosignRequired = true)
        val cosigned = requestJson(cosignRequired = true, cosignedBy = "mem-admin")
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyWithMaa()
                req.method == "GET" && req.path == "/v1/requests" -> 200 to """{"requests":[$cosignRequest]}"""
                req.method == "POST" && req.path == "/v1/requests/req-1/cosign" -> 200 to cosigned
                req.method == "POST" && req.path == "/v1/requests/req-1/claim" -> 200 to requestJson(
                    status = "APPROVING",
                    lockHolderId = "mem-admin",
                    cosignRequired = true,
                    cosignedBy = "mem-admin",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/launch" -> 200 to requestJson(
                    status = "APPROVING",
                    lockHolderId = "mem-admin",
                    cosignRequired = true,
                    cosignedBy = "mem-admin",
                    launchedAt = "2026-01-01T00:02:00Z",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/result" -> 200 to requestJson(
                    status = "PAID",
                    cosignRequired = true,
                    cosignedBy = "mem-admin",
                    upiTxnRef = "UTR1",
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = FamilyViewModel(h.container, "mem-admin", vmScope())
        vm.start()
        waitUntil("family loaded") { !vm.state.value.loading && vm.state.value.requests.size == 1 }
        vm.selectRequest("req-1")
        assertTrue(vm.cosignBlocksSelected())
        assertTrue(vm.canCosignSelected())

        vm.payWithUpi()
        assertEquals("COSIGN_REQUIRED", vm.state.value.actionErrorCode)
        assertTrue(h.seen.none { it.path.endsWith("/claim") })

        vm.cosign()
        waitUntil("cosigned") { vm.state.value.selected?.cosignedBy == "mem-admin" && !vm.state.value.busy }
        assertEquals(false, vm.cosignBlocksSelected())

        vm.payWithUpi()
        waitUntil("paid") { vm.state.value.selected?.status == "PAID" }
    }

    @Test
    fun familyUnconfirmedResultAsksConfirm() = runTest {
        val platform = FakePlatform().apply { upiResult = UpiLaunchResult.Returned(null) }
        val session = familySession()
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyWithMaa()
                req.method == "GET" && req.path == "/v1/requests" -> 200 to """{"requests":[${requestJson()}]}"""
                req.method == "POST" && req.path == "/v1/requests/req-1/claim" -> 200 to requestJson(
                    status = "APPROVING",
                    lockHolderId = "mem-admin",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/launch" -> 200 to requestJson(
                    status = "APPROVING",
                    lockHolderId = "mem-admin",
                    launchedAt = "2026-01-01T00:02:00Z",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/result" -> 200 to requestJson(
                    status = "UNCONFIRMED",
                    lockHolderId = "mem-admin",
                    launchedAt = "2026-01-01T00:02:00Z",
                )
                req.method == "POST" && req.path == "/v1/requests/req-1/confirm" -> 200 to requestJson(
                    status = "PAID",
                    decidedBy = "mem-admin",
                    upiTxnRef = "UTR1",
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = FamilyViewModel(h.container, "mem-admin", vmScope())
        vm.start()
        waitUntil("family loaded") { !vm.state.value.loading && vm.state.value.requests.size == 1 }
        vm.selectRequest("req-1")
        vm.payWithUpi()
        waitUntil("unconfirmed") {
            vm.state.value.selected?.status == "UNCONFIRMED" && vm.state.value.showConfirmPrompt
        }
        assertTrue(vm.needsConfirmSelected())
        val resultCall = h.seen.first { it.path.endsWith("/result") }
        assertTrue(resultCall.body.orEmpty().contains(""""status":"UNCONFIRMED""""))
        assertTrue(!resultCall.body.orEmpty().contains(""""txnRef""""))

        vm.confirm(true)
        waitUntil("paid") { vm.state.value.selected?.status == "PAID" && !vm.state.value.showConfirmPrompt && !vm.state.value.busy }
        val confirmCall = h.seen.first { it.path.endsWith("/confirm") }
        assertTrue(confirmCall.body.orEmpty().contains(""""wentThrough":true"""))
    }

    @Test
    fun familyLockHeldReleaseAndDecline() = runTest {
        val platform = FakePlatform()
        val session = familySession()
        var lockReleased = false
        val held = requestJson(
            status = "APPROVING",
            lockHolderId = "mem-priya",
            lockHolderDisplayName = "Priya",
        )
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyJson(
                    listOf(
                        memberJson("mem-admin", "ADMIN", name = "Rahul"),
                        memberJson("mem-maa", "PROTECTED", deviceId = "dev-2", name = "Maa"),
                        memberJson("mem-priya", "APPROVER", name = "Priya"),
                    ),
                )
                req.method == "GET" && req.path == "/v1/requests" -> 200 to """{"requests":[${requestJson()}]}"""
                req.method == "POST" && req.path == "/v1/requests/req-1/claim" ->
                    409 to """{"code":"LOCK_HELD","status":409,"detail":"held","lockHolderDisplayName":"Priya"}"""
                req.method == "GET" && req.path == "/v1/requests/req-1" ->
                    if (lockReleased) 200 to requestJson() else 200 to held
                req.method == "POST" && req.path == "/v1/requests/req-1/release" -> {
                    lockReleased = true
                    200 to requestJson()
                }
                req.method == "POST" && req.path == "/v1/requests/req-1/decline" -> 200 to requestJson(
                    status = "DECLINED",
                    declineReasonCode = "SUSPICIOUS",
                    declineNote = "Looks fake",
                    decidedBy = "mem-admin",
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = FamilyViewModel(h.container, "mem-admin", vmScope())
        vm.start()
        waitUntil("family loaded") { !vm.state.value.loading && vm.state.value.requests.size == 1 }
        vm.selectRequest("req-1")
        vm.payWithUpi()
        waitUntil("lock held") {
            vm.state.value.actionErrorCode == "LOCK_HELD" &&
                vm.state.value.selected?.status == "APPROVING" &&
                !vm.state.value.busy
        }
        assertEquals("Priya", vm.state.value.lockHolderName)

        vm.clearActionError()
        assertTrue(vm.canReleaseSelected())
        vm.releaseLock()
        waitUntil("released") { vm.state.value.selected?.status == "PENDING" && !vm.state.value.busy }
        assertNull(vm.state.value.actionErrorCode)

        vm.openDeclineDialog()
        assertEquals(true, vm.state.value.showDeclineDialog)
        vm.decline("SUSPICIOUS", "  Looks fake ")
        waitUntil("declined") { vm.state.value.selected?.status == "DECLINED" && !vm.state.value.busy }
        assertEquals("SUSPICIOUS", vm.state.value.selected?.declineReasonCode)
        val declineCall = h.seen.first { it.path.endsWith("/decline") }
        assertTrue(declineCall.body.orEmpty().contains(""""reasonCode":"SUSPICIOUS""""))
        assertTrue(declineCall.body.orEmpty().contains(""""note":"Looks fake""""))
    }

    @Test
    fun familyInviteShareAndConfirmPendingMember() = runTest {
        val platform = FakePlatform()
        val session = familySession()
        var newMemberActive = false
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyJson(
                    listOf(
                        memberJson("mem-admin", "ADMIN", name = "Rahul"),
                        memberJson(
                            "mem-new",
                            "APPROVER",
                            status = if (newMemberActive) "ACTIVE" else "PENDING_CONFIRMATION",
                            name = "Priya",
                        ),
                    ),
                )
                req.method == "GET" && req.path == "/v1/requests" -> 200 to """{"requests":[]}"""
                req.method == "POST" && req.path == "/v1/invites" -> 201 to """
                    {"inviteId":"inv-1","role":"APPROVER","token":"invite-token-1234567890",
                     "url":"https://parivaarpay.example/i/invite-token-1234567890",
                     "expiresAt":"2026-01-02T00:00:00Z"}
                """.trimIndent()
                req.method == "POST" && req.path == "/v1/members/mem-new/confirm" -> {
                    newMemberActive = true
                    200 to memberJson("mem-new", "APPROVER", name = "Priya")
                }
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = FamilyViewModel(h.container, "mem-admin", vmScope())
        vm.start()
        waitUntil("family loaded") { !vm.state.value.loading }
        assertTrue(vm.isAdmin())
        vm.selectTab(FamilyTab.FAMILY)

        vm.createInvite(Roles.APPROVER)
        waitUntil("invite") { vm.state.value.invite != null && !vm.state.value.inviteBusy }
        val invite = assertNotNull(vm.state.value.invite)
        assertEquals("APPROVER", invite.role)
        val inviteCall = h.seen.first { it.path == "/v1/invites" }
        assertNotNull(inviteCall.idempotencyKey)
        assertTrue(inviteCall.body.orEmpty().contains(""""role":"APPROVER""""))

        vm.copyInviteLink()
        assertEquals(invite.url, platform.copied.last().second)
        vm.shareInviteLink()
        assertEquals(invite.url, platform.shared.last())
        vm.closeInvite()
        assertNull(vm.state.value.invite)

        vm.confirmMember("mem-new")
        waitUntil("member confirmed") {
            vm.state.value.family?.members?.firstOrNull { it.id == "mem-new" }?.status == "ACTIVE" && !vm.state.value.busy
        }
    }

    @Test
    fun familyUpiFallbackWhenNoUpiApp() = runTest {
        val platform = FakePlatform().apply { upiApp = false }
        val session = familySession()
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyWithMaa()
                req.method == "GET" && req.path == "/v1/requests" -> 200 to """{"requests":[${requestJson()}]}"""
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = FamilyViewModel(h.container, "mem-admin", vmScope())
        vm.start()
        waitUntil("family loaded") { !vm.state.value.loading && vm.state.value.requests.size == 1 }
        vm.selectRequest("req-1")
        vm.payWithUpi()
        assertEquals("req-1", vm.state.value.upiFallback?.id)
        assertTrue(h.seen.none { it.path.endsWith("/claim") })
        vm.copyUpiDetails()
        val copied = platform.copied.last().second
        assertTrue(copied.contains("shop@upi"), copied)
        assertTrue(copied.contains("250.00"), copied)
        vm.dismissUpiFallback()
        assertNull(vm.state.value.upiFallback)
    }

    @Test
    fun upiUriBuilderMatchesParserForResultFallback() {
        // Sanity check the helper used by ViewModelTest expectations.
        val uri = UpiUriBuilder.build("shop@upi", "Corner Shop", 25_000L, "AB12CD")
        assertTrue(uri.contains("am=250.00"))
    }

    // ---------------------------------------------------------------------
    // M3: realtime WebSocket + durable outbox (PRODUCT §8.6, §13, D-13)
    // ---------------------------------------------------------------------

    private fun requestUpdatedEvent(
        id: String = "req-1",
        status: String,
        version: Int,
        requesterId: String = "mem-maa",
        lockHolderId: String? = null,
    ): RealtimeEvent {
        val data = buildMap {
            put("requestId", JsonPrimitive(id))
            put("status", JsonPrimitive(status))
            put("version", JsonPrimitive(version))
            put("requesterId", JsonPrimitive(requesterId))
            if (lockHolderId != null) put("lockHolderId", JsonPrimitive(lockHolderId))
        }
        return RealtimeEvent(
            type = "request.updated",
            familyId = "fam-1",
            entityId = id,
            version = version,
            data = JsonObject(data),
        )
    }

    @Test
    fun maaRealtimeLockHolderThenPaidUpdatesWithoutPolling() = runTest {
        val session = InMemorySessionStore("http://test").apply {
            deviceId = "dev-1"
            accessToken = "a1"
            refreshToken = "r1"
            memberId = "mem-maa"
            memberRole = Roles.PROTECTED
            locale = "en"
        }
        var serverStatus = "PENDING"
        var serverVersion = 1
        val h = harness(session) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyJson(
                    listOf(
                        memberJson("mem-admin", "ADMIN", name = "Rahul"),
                        memberJson("mem-maa", "PROTECTED", deviceId = "dev-1", name = "Maa"),
                        memberJson("mem-priya", "APPROVER", name = "Priya"),
                    ),
                )
                req.method == "GET" && req.path == "/v1/shops" -> 200 to """{"shops":[]}"""
                req.method == "POST" && req.path == "/v1/requests" -> 200 to requestJson()
                req.method == "GET" && req.path == "/v1/requests/req-1" -> 200 to requestJson(
                    status = serverStatus,
                    version = serverVersion,
                    lockHolderId = if (serverStatus == "APPROVING") "mem-priya" else null,
                    lockHolderDisplayName = if (serverStatus == "APPROVING") "Priya" else null,
                    decidedBy = if (serverStatus == "PAID") "mem-admin" else null,
                    upiTxnRef = if (serverStatus == "PAID") "UTR-WS" else null,
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = MaaViewModel(h.container, "mem-maa", vmScope())
        vm.start()
        waitUntil("home") { vm.state.value.screen is MaaScreen.Home }
        vm.handleScanned("upi://pay?pa=shop@upi&pn=Corner%20Shop&am=250&cu=INR")
        vm.submitRequest()
        waitUntil("waiting") { vm.state.value.screen is MaaScreen.Waiting && vm.state.value.activeRequest != null }

        serverStatus = "APPROVING"
        serverVersion = 2
        h.realtime.emit(requestUpdatedEvent(status = "APPROVING", version = 2, lockHolderId = "mem-priya"))
        waitUntil("lock holder via ws") {
            vm.state.value.activeRequest?.status == "APPROVING" &&
                vm.state.value.activeRequest?.lockHolderId == "mem-priya"
        }
        assertEquals("Priya", vm.memberName(vm.state.value.activeRequest?.lockHolderId))

        serverStatus = "PAID"
        serverVersion = 3
        h.realtime.emit(requestUpdatedEvent(status = "PAID", version = 3))
        waitUntil("paid via ws") {
            vm.state.value.screen is MaaScreen.Paid && vm.state.value.activeRequest?.upiTxnRef == "UTR-WS"
        }
        assertEquals("mem-admin", vm.state.value.activeRequest?.decidedBy)

        // Duplicate/stale frames are ignored.
        h.realtime.emit(requestUpdatedEvent(status = "APPROVING", version = 2, lockHolderId = "mem-priya"))
        withContext(Dispatchers.Default) { delay(50) }
        assertIs<MaaScreen.Paid>(vm.state.value.screen)
    }

    @Test
    fun familyRealtimeShowsLockHolderAndPaidAndResyncsOnHello() = runTest {
        val platform = FakePlatform()
        val session = familySession()
        var serverStatus = "PENDING"
        var serverVersion = 1
        val h = harness(session, platform) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to familyJson(
                    listOf(
                        memberJson("mem-admin", "ADMIN", name = "Rahul"),
                        memberJson("mem-maa", "PROTECTED", deviceId = "dev-2", name = "Maa"),
                        memberJson("mem-priya", "APPROVER", name = "Priya"),
                    ),
                )
                req.method == "GET" && req.path == "/v1/requests" -> 200 to """{"requests":[${requestJson(
                    status = serverStatus,
                    version = serverVersion,
                    lockHolderId = if (serverStatus == "APPROVING") "mem-priya" else null,
                )}]}"""
                req.method == "GET" && req.path == "/v1/requests/req-1" -> 200 to requestJson(
                    status = serverStatus,
                    version = serverVersion,
                    lockHolderId = if (serverStatus == "APPROVING") "mem-priya" else null,
                )
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = FamilyViewModel(h.container, "mem-admin", vmScope())
        vm.start()
        waitUntil("family loaded") { !vm.state.value.loading && vm.state.value.requests.size == 1 }
        vm.selectRequest("req-1")

        serverStatus = "APPROVING"
        serverVersion = 2
        h.realtime.emit(requestUpdatedEvent(status = "APPROVING", version = 2, lockHolderId = "mem-priya"))
        waitUntil("lock via ws") {
            vm.state.value.selected?.status == "APPROVING" &&
                vm.state.value.selected?.lockHolderId == "mem-priya"
        }
        assertEquals("Priya", vm.memberName(vm.state.value.selected?.lockHolderId))

        val callsBeforeResync = h.seen.count { it.method == "GET" }
        h.realtime.resync()
        waitUntil("resync refetched") { h.seen.count { it.method == "GET" } > callsBeforeResync }
        waitUntil("selected kept fresh") { vm.state.value.selected?.status == "APPROVING" }

        serverStatus = "PAID"
        serverVersion = 3
        h.realtime.emit(requestUpdatedEvent(status = "PAID", version = 3))
        waitUntil("paid via ws") { vm.state.value.selected?.status == "PAID" }
    }

    @Test
    fun maaOutboxQueuesOfflineCreateAndRetriesWithSameIdempotencyKey() = runTest {
        val session = InMemorySessionStore("http://test").apply {
            deviceId = "dev-1"
            accessToken = "a1"
            refreshToken = "r1"
            memberId = "mem-maa"
            memberRole = Roles.PROTECTED
            locale = "en"
        }
        var failCreate = true
        val h = harness(session, outboxRetryBaseMs = 50L) { req ->
            when {
                req.method == "GET" && req.path == "/v1/families/me" -> 200 to maaFamily()
                req.method == "GET" && req.path == "/v1/shops" -> 200 to """{"shops":[]}"""
                req.method == "POST" && req.path == "/v1/requests" ->
                    if (failCreate) {
                        503 to """{"code":"NOT_READY","status":503,"detail":"starting"}"""
                    } else {
                        200 to requestJson()
                    }
                else -> 404 to """{"code":"NOT_FOUND"}"""
            }
        }
        val vm = MaaViewModel(h.container, "mem-maa", vmScope())
        vm.start()
        waitUntil("home") { vm.state.value.screen is MaaScreen.Home }
        vm.handleScanned("upi://pay?pa=shop@upi&pn=Corner%20Shop&am=250&cu=INR")
        vm.submitRequest()
        waitUntil("queued offline") {
            val s = vm.state.value.screen
            s is MaaScreen.Waiting && s.queued && vm.state.value.activeRequest == null
        }
        val queued = h.outboxStore.loadAll()
        assertEquals(1, queued.size)
        val key = queued.single().idempotencyKey
        assertTrue(key.isNotBlank())

        failCreate = false
        waitUntil("created after retry") {
            val s = vm.state.value.screen
            s is MaaScreen.Waiting && !s.queued && vm.state.value.activeRequest?.id == "req-1"
        }
        assertTrue(h.outboxStore.loadAll().isEmpty())
        val postKeys = h.seen
            .filter { it.method == "POST" && it.path == "/v1/requests" }
            .map { it.idempotencyKey }
        assertTrue(postKeys.size >= 2)
        assertTrue(postKeys.all { it == key })
    }
}
