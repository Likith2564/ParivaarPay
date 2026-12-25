package com.parivaarpay.composeapp.state

import com.parivaarpay.shared.data.ApiException
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.data.CreateOutcome
import com.parivaarpay.shared.data.CreateRequestRequest
import com.parivaarpay.shared.data.FamilyLookup
import com.parivaarpay.shared.data.FamilyView
import com.parivaarpay.shared.data.Member
import com.parivaarpay.shared.data.OutboxResult
import com.parivaarpay.shared.data.PaymentRequest
import com.parivaarpay.shared.data.RealtimeEvent
import com.parivaarpay.shared.data.Shop
import com.parivaarpay.shared.data.randomUuid
import com.parivaarpay.shared.domain.Money
import com.parivaarpay.shared.domain.RequestStatus
import com.parivaarpay.shared.domain.RequestStatuses
import com.parivaarpay.shared.domain.RiskLevels
import com.parivaarpay.shared.domain.Validation
import com.parivaarpay.shared.domain.qr.QrParseResult
import com.parivaarpay.shared.domain.qr.QrParser
import com.parivaarpay.shared.domain.upi.UpiOutcome
import com.parivaarpay.shared.domain.upi.UpiResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class MaaPayee(
    val vpa: String,
    val name: String,
    val isMerchant: Boolean,
    val mcc: String? = null,
    val minAmountPaise: Long? = null,
    val fixedAmountPaise: Long? = null,
    val shopId: String? = null,
    val qrSource: String = "CAMERA",
)

sealed interface MaaScreen {
    data object Loading : MaaScreen
    data class Home(val noticeKey: String? = null) : MaaScreen
    data class ScanError(val messageKey: String) : MaaScreen
    data class Amount(
        val payee: MaaPayee,
        val digits: String = "",
        val idempotencyKey: String = randomUuid(),
        val submitting: Boolean = false,
        val validationKey: String? = null,
        val errorCode: String? = null,
    ) : MaaScreen

    data class Waiting(
        val cancelling: Boolean = false,
        val errorCode: String? = null,
        val queued: Boolean = false,
    ) : MaaScreen
    data class SafetyWarning(val reasonKey: String = "call") : MaaScreen
    data object Paid : MaaScreen
    data class NotPaid(val status: String) : MaaScreen
    data object Shops : MaaScreen
    data class PinGate(val pin: String = "", val submitting: Boolean = false, val errorCode: String? = null) : MaaScreen
    data class Settings(val languageSaving: Boolean = false, val errorCode: String? = null) : MaaScreen
}

data class MaaUiState(
    val screen: MaaScreen = MaaScreen.Loading,
    val family: FamilyView? = null,
    val me: Member? = null,
    val adminName: String? = null,
    val shops: List<Shop> = emptyList(),
    val activeRequest: PaymentRequest? = null,
    val lastPaid: PaymentRequest? = null,
    val queuedOperationId: String? = null,
    val loadErrorCode: String? = null,
)

/**
 * UDF state holder for the parent's separate MAA navigation graph
 * (PRODUCT §8.1, F-PAY-01..10, F-CONF-03..05, F-ONB-06).
 */
class MaaViewModel(
    private val container: AppContainer,
    private val memberId: String,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(MaaUiState())
    val state: StateFlow<MaaUiState> = _state.asStateFlow()

    private val repo = container.requests
    private val familyRepo = container.family
    private var submitting = false
    private var cancelling = false
    private var refreshingActive = false
    private var unlocking = false
    private var realtimeStarted = false
    private var outboxStarted = false
    private val outboxMutex = Mutex()
    private var earlyOutboxResult: OutboxResult? = null
    private var warningDismissedFor: String? = null

    /** PRODUCT §4.5: full-screen warning when a payment is attempted during a risky call or screen share. */
    private fun warningReason(request: PaymentRequest?): String? {
        if (request == null || request.status != RequestStatuses.PENDING) return null
        if (request.riskLevel != RiskLevels.RED) return null
        val codes = request.riskReasons.map { it.code }.toSet()
        return when {
            codes.any { it == "UNKNOWN_CALL" || it == "WHATSAPP_UNKNOWN_CALL" || it == "UNKNOWN_CALL_LONG" } -> "call"
            codes.any { it == "SCREEN_SHARE_APP" } -> "screen"
            else -> null
        }
    }

    private fun destinationAfterCreate(request: PaymentRequest): MaaScreen {
        screenForStatus(request.status, hasActive = true)?.let { return it }
        val warn = warningReason(request)
        if (warn != null && warningDismissedFor != request.id) return MaaScreen.SafetyWarning(warn)
        return MaaScreen.Waiting()
    }

    fun start() {
        startRealtime()
        startOutbox()
        scope.launch {
            _state.value = _state.value.copy(screen = MaaScreen.Loading, loadErrorCode = null)
            try {
                val view = familyRepo.getFamily()
                val me = FamilyLookup.member(view, memberId) ?: FamilyLookup.me(view, container.session.deviceId)
                val admin = FamilyLookup.admin(view)
                val shops = runCatching { familyRepo.listShops(forMemberId = me?.id ?: memberId) }.getOrDefault(emptyList())
                val lastPaid = runCatching {
                    repo.listRequests(limit = 10).requests.firstOrNull { it.status == RequestStatuses.PAID }
                }.getOrNull()
                val pendingOp = container.outbox.pendingOperations().firstOrNull()
                outboxMutex.withLock {
                    // An outbox worker already running from a previous screen or
                    // process may finish before this load completes.
                    val early = earlyOutboxResult
                    earlyOutboxResult = null
                    val earlyCreated = early as? OutboxResult.Created
                    val earlyFailed = early as? OutboxResult.Failed
                    val targetScreen = when {
                        earlyCreated != null -> destinationAfterCreate(earlyCreated.request)
                        pendingOp != null -> MaaScreen.Waiting(queued = true)
                        earlyFailed != null -> MaaScreen.Waiting(errorCode = earlyFailed.errorCode)
                        else -> MaaScreen.Home()
                    }
                    _state.value = MaaUiState(
                        screen = targetScreen,
                        family = view,
                        me = me,
                        adminName = admin?.displayName,
                        shops = shops,
                        activeRequest = earlyCreated?.request,
                        lastPaid = lastPaid,
                        queuedOperationId = pendingOp?.id,
                        loadErrorCode = null,
                    )
                }
                if (pendingOp != null) {
                    // Flush a queued request left from a previous process. The
                    // result collector is already subscribed above.
                    container.outbox.start()
                    container.outbox.kick()
                }
            } catch (e: ApiException) {
                _state.value = _state.value.copy(screen = MaaScreen.Home(), loadErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(screen = MaaScreen.Home(), loadErrorCode = "NETWORK")
            }
        }
    }

    private fun startRealtime() {
        if (realtimeStarted) return
        realtimeStarted = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            container.realtime.events.collect { event -> onRealtimeEvent(event) }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            container.realtime.resyncs.collect {
                val state = _state.value
                when (val screen = state.screen) {
                    is MaaScreen.Home -> refreshHome()
                    is MaaScreen.Waiting -> if (!screen.queued) refreshActive()
                    else -> Unit
                }
            }
        }
    }

    private fun onRealtimeEvent(event: RealtimeEvent) {
        if (event.type != "request.updated") return
        val active = _state.value.activeRequest ?: return
        val requestId = event.stringData("requestId") ?: event.entityId ?: return
        if (requestId != active.id) return
        val status = event.stringData("status") ?: return
        val version = event.intData("version") ?: event.version
        if (version <= active.version) return
        val previousStatus = active.status
        val holder = event.stringData("lockHolderId")
        val updated = active.copy(
            status = status,
            version = version,
            lockHolderId = holder,
            lockHolderDisplayName = active.lockHolderDisplayName?.takeIf {
                holder != null && active.lockHolderId == holder
            },
        )
        applyActiveUpdate(updated)
        fetchActive(active.id)
    }

    private fun fetchActive(id: String) {
        scope.launch {
            try {
                val full = repo.getRequest(id)
                if (_state.value.activeRequest?.id == id) applyActiveUpdate(full)
            } catch (e: Exception) {
                // WS partial state remains; polling/reconnect will retry.
            }
        }
    }

    private fun startOutbox() {
        if (outboxStarted) return
        outboxStarted = true
        // Subscribe before any queued operation can be flushed or retried.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            container.outbox.results.collect { result ->
                outboxMutex.withLock { onOutboxResultLocked(result) }
            }
        }
    }

    private fun onOutboxResultLocked(result: OutboxResult) {
        val state = _state.value
        val opId = state.queuedOperationId
        if (opId == null) {
            if (state.screen is MaaScreen.Loading) {
                earlyOutboxResult = result
                return
            }
            if (result is OutboxResult.Created && state.screen is MaaScreen.Home) {
                _state.value = state.copy(
                    activeRequest = result.request,
                    screen = destinationAfterCreate(result.request),
                )
            }
            return
        }
        if (opId != result.operationId) return
        when (result) {
            is OutboxResult.Created -> {
                _state.value = state.copy(
                    queuedOperationId = null,
                    activeRequest = result.request,
                    screen = destinationAfterCreate(result.request),
                )
            }
            is OutboxResult.Failed -> {
                _state.value = state.copy(
                    queuedOperationId = null,
                    activeRequest = null,
                    screen = MaaScreen.Waiting(queued = false, errorCode = result.errorCode),
                )
            }
        }
    }

    fun refreshHome() {
        val current = _state.value
        if (current.screen !is MaaScreen.Home) return
        scope.launch {
            try {
                val view = familyRepo.getFamily()
                val me = FamilyLookup.member(view, memberId)
                val admin = FamilyLookup.admin(view)
                val shops = runCatching { familyRepo.listShops(forMemberId = me?.id ?: memberId) }.getOrDefault(emptyList())
                val lastPaid = runCatching {
                    repo.listRequests(limit = 10).requests.firstOrNull { it.status == RequestStatuses.PAID }
                }.getOrNull()
                val s = _state.value
                if (s.screen is MaaScreen.Home) {
                    _state.value = s.copy(
                        family = view,
                        me = me,
                        adminName = admin?.displayName,
                        shops = shops,
                        lastPaid = lastPaid,
                        loadErrorCode = null,
                    )
                }
            } catch (e: Exception) {
                // Keep showing cached home data.
            }
        }
    }

    fun goHome() {
        _state.value = _state.value.copy(screen = MaaScreen.Home(), activeRequest = null, queuedOperationId = null)
        warningDismissedFor = null
        refreshHome()
    }

    fun callAdmin() {
        val admin = FamilyLookup.admin(_state.value.family)
        container.platform.dialContact(_state.value.adminName, admin?.phone)
    }

    // ---------------------------------------------------------------------
    // Scan + amount (F-PAY-02..05, F-PAY-09..10)
    // ---------------------------------------------------------------------

    fun scanQr() {
        container.platform.launchQrScanner { raw ->
            if (raw != null) scope.launch { handleScanned(raw) }
        }
    }

    fun handleScanned(raw: String) {
        when (val parsed = QrParser.parse(raw)) {
            is QrParseResult.ParsedPayee -> {
                _state.value = _state.value.copy(
                    screen = MaaScreen.Amount(
                        payee = MaaPayee(
                            vpa = parsed.payeeVpa,
                            name = parsed.payeeName,
                            isMerchant = parsed.isMerchant,
                            mcc = parsed.merchantCode,
                            minAmountPaise = parsed.minAmountPaise,
                            fixedAmountPaise = parsed.amountPaise,
                            qrSource = "CAMERA",
                        ),
                    ),
                )
            }
            QrParseResult.NotUpi -> {
                _state.value = _state.value.copy(screen = MaaScreen.ScanError("scan_not_payment_qr"))
            }
            is QrParseResult.Invalid -> {
                _state.value = _state.value.copy(screen = MaaScreen.ScanError("scan_invalid_qr"))
            }
        }
    }

    fun dismissScanError() {
        _state.value = _state.value.copy(screen = MaaScreen.Home())
    }

    fun onShopTap(shop: Shop) {
        val name = shop.localLabel?.takeIf { it.isNotBlank() }
            ?: shop.payeeName?.takeIf { it.isNotBlank() }
            ?: shop.vpa.substringBefore('@')
        _state.value = _state.value.copy(
            screen = MaaScreen.Amount(
                payee = MaaPayee(
                    vpa = shop.vpa,
                    name = name,
                    isMerchant = shop.isMerchant ?: false,
                    mcc = null,
                    minAmountPaise = null,
                    fixedAmountPaise = null,
                    shopId = shop.id,
                    qrSource = "SAVED_SHOP",
                ),
            ),
        )
    }

    fun openShops() {
        _state.value = _state.value.copy(screen = MaaScreen.Shops)
        scope.launch {
            try {
                val me = _state.value.me
                val shops = familyRepo.listShops(forMemberId = me?.id ?: memberId)
                _state.value = _state.value.copy(shops = shops, loadErrorCode = null)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(loadErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(loadErrorCode = "NETWORK")
            }
        }
    }

    fun onAmountDigit(digit: Char) {
        val screen = _state.value.screen as? MaaScreen.Amount ?: return
        if (screen.payee.fixedAmountPaise != null) return
        if (!digit.isDigit()) return
        if (screen.digits.length >= 8) return
        val next = if (screen.digits.isEmpty() && digit == '0') "0" else screen.digits + digit
        _state.value = _state.value.copy(
            screen = screen.copy(digits = next, validationKey = null, errorCode = null),
        )
    }

    fun onAmountBackspace() {
        val screen = _state.value.screen as? MaaScreen.Amount ?: return
        if (screen.payee.fixedAmountPaise != null || screen.digits.isEmpty()) return
        _state.value = _state.value.copy(
            screen = screen.copy(digits = screen.digits.dropLast(1), validationKey = null, errorCode = null),
        )
    }

    fun onAmountClear() {
        val screen = _state.value.screen as? MaaScreen.Amount ?: return
        if (screen.payee.fixedAmountPaise != null) return
        _state.value = _state.value.copy(
            screen = screen.copy(digits = "", validationKey = null, errorCode = null),
        )
    }

    fun amountPaise(screen: MaaScreen.Amount): Long? =
        screen.payee.fixedAmountPaise ?: Money.parseWholeRupeesToPaise(screen.digits)

    /** Returns a validation string key, or null when the amount may be sent. */
    fun validateAmount(screen: MaaScreen.Amount): String? {
        val amount = amountPaise(screen) ?: return "maa_amount_too_low"
        if (amount < Money.MIN_PAISE) return "maa_amount_too_low"
        val min = screen.payee.minAmountPaise
        if (min != null && min > 0 && amount < min) return "maa_amount_below_min"
        val max = _state.value.family?.rules?.maxAmountPaise ?: Money.DEFAULT_MAX_PAISE
        if (amount > max) return "maa_amount_too_high"
        return null
    }

    fun submitRequest() {
        val screen = _state.value.screen as? MaaScreen.Amount ?: return
        if (submitting) return
        val validationKey = validateAmount(screen)
        if (validationKey != null) {
            _state.value = _state.value.copy(screen = screen.copy(validationKey = validationKey, errorCode = null))
            return
        }
        val amount = amountPaise(screen) ?: return
        submitting = true
        _state.value = _state.value.copy(screen = screen.copy(submitting = true, validationKey = null, errorCode = null))
        scope.launch {
            try {
                val snapshot = container.platform.captureSafetySnapshot(screen.payee.qrSource)
                val request = CreateRequestRequest(
                    payeeVpa = screen.payee.vpa,
                    payeeName = screen.payee.name,
                    payeeMcc = screen.payee.mcc,
                    isMerchant = screen.payee.isMerchant,
                    shopId = screen.payee.shopId,
                    amountPaise = amount,
                    qrSource = screen.payee.qrSource,
                    snapshot = snapshot,
                )
                when (val outcome = container.outbox.create(request, screen.idempotencyKey)) {
                    is CreateOutcome.Created -> {
                        val created = outcome.request
                        _state.value = _state.value.copy(
                            activeRequest = created,
                            queuedOperationId = null,
                            screen = destinationAfterCreate(created),
                        )
                    }
                    is CreateOutcome.Queued -> {
                        _state.value = _state.value.copy(
                            activeRequest = null,
                            queuedOperationId = outcome.operationId,
                            screen = MaaScreen.Waiting(queued = true),
                        )
                    }
                }
            } catch (e: ApiException) {
                val current = _state.value.screen as? MaaScreen.Amount ?: return@launch
                if (e.code == "SNAPSHOT_STALE") {
                    // Stale clock/snapshot can be retried with a fresh snapshot
                    // and a fresh idempotency key.
                    _state.value = _state.value.copy(
                        screen = current.copy(submitting = false, errorCode = e.code, idempotencyKey = randomUuid()),
                    )
                } else {
                    _state.value = _state.value.copy(screen = current.copy(submitting = false, errorCode = e.code))
                }
            } catch (e: Exception) {
                val current = _state.value.screen as? MaaScreen.Amount ?: return@launch
                _state.value = _state.value.copy(screen = current.copy(submitting = false, errorCode = "NETWORK"))
            } finally {
                submitting = false
            }
        }
    }

    private fun screenForStatus(status: String, hasActive: Boolean): MaaScreen? {
        if (!hasActive) return null
        return when (RequestStatus.from(status)) {
            RequestStatus.PAID -> MaaScreen.Paid
            RequestStatus.FAILED, RequestStatus.DECLINED, RequestStatus.EXPIRED, RequestStatus.CANCELLED ->
                MaaScreen.NotPaid(status)
            else -> null
        }
    }

    // ---------------------------------------------------------------------
    // Waiting / cancel / polling (F-PAY-06..08, F-CONF-03..05)
    // ---------------------------------------------------------------------

    fun refreshActive() {
        val active = _state.value.activeRequest ?: return
        if (refreshingActive) return
        val screen = _state.value.screen
        if ((screen !is MaaScreen.Waiting && screen !is MaaScreen.SafetyWarning) || screen is MaaScreen.Waiting && screen.queued) return
        refreshingActive = true
        scope.launch {
            try {
                val updated = repo.getRequest(active.id)
                applyActiveUpdate(updated)
            } catch (e: ApiException) {
                if (e.code == "NOT_FOUND" || e.code == "FORBIDDEN") {
                    _state.value = _state.value.copy(screen = MaaScreen.Waiting(errorCode = e.code))
                }
            } catch (e: Exception) {
                // Keep polling while offline.
            } finally {
                refreshingActive = false
            }
        }
    }

    private fun applyActiveUpdate(updated: PaymentRequest) {
        val current = _state.value
        val active = current.activeRequest ?: return
        if (active.id != updated.id) return
        // A late poll response from before a WS transition must never regress.
        if (updated.version < active.version) return
        val target = screenForStatus(updated.status, hasActive = true)
        val warn = warningReason(updated)?.takeIf { warningDismissedFor != updated.id }
        _state.value = current.copy(
            activeRequest = updated,
            queuedOperationId = if (target != null) null else current.queuedOperationId,
            screen = when {
                target != null -> target
                current.screen is MaaScreen.Waiting || current.screen is MaaScreen.SafetyWarning -> {
                    if (warn != null) MaaScreen.SafetyWarning(warn) else MaaScreen.Waiting(errorCode = null)
                }
                else -> current.screen
            },
        )
    }

    /** PRODUCT §4.5: "I am safe" — continue to the waiting screen for this request. */
    fun dismissSafetyWarning() {
        val state = _state.value
        if (state.screen !is MaaScreen.SafetyWarning) return
        warningDismissedFor = state.activeRequest?.id
        _state.value = state.copy(screen = MaaScreen.Waiting())
    }

    /** PRODUCT §4.5: "Hang up and call <admin>" — open the dialer, then wait. */
    fun callAdminFromWarning() {
        callAdmin()
        dismissSafetyWarning()
    }

    fun cancelActiveRequest() {
        val state = _state.value
        val screen = state.screen as? MaaScreen.Waiting ?: return
        if (screen.queued) {
            state.queuedOperationId?.let { container.outbox.cancel(it) }
            _state.value = state.copy(screen = MaaScreen.Home(), activeRequest = null, queuedOperationId = null)
            refreshHome()
            return
        }
        val active = state.activeRequest ?: return
        if (cancelling) return
        cancelling = true
        _state.value = _state.value.copy(screen = screen.copy(cancelling = true, errorCode = null))
        scope.launch {
            try {
                val updated = repo.cancelRequest(active.id)
                applyActiveUpdate(updated)
            } catch (e: ApiException) {
                val s = _state.value
                if (s.screen is MaaScreen.Waiting) {
                    _state.value = s.copy(screen = MaaScreen.Waiting(cancelling = false, errorCode = e.code))
                }
                // The request may already be APPROVING; pull the latest state.
                refreshActiveAfterError()
            } catch (e: Exception) {
                val s = _state.value
                if (s.screen is MaaScreen.Waiting) {
                    _state.value = s.copy(screen = MaaScreen.Waiting(cancelling = false, errorCode = "NETWORK"))
                }
            } finally {
                cancelling = false
            }
        }
    }

    private fun refreshActiveAfterError() {
        val active = _state.value.activeRequest ?: return
        scope.launch {
            try {
                applyActiveUpdate(repo.getRequest(active.id))
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun closeNotPaid() {
        _state.value = _state.value.copy(screen = MaaScreen.Home(), activeRequest = null, queuedOperationId = null)
        refreshHome()
    }

    // ---------------------------------------------------------------------
    // Settings PIN gate (F-ONB-06)
    // ---------------------------------------------------------------------

    fun openSettings() {
        _state.value = _state.value.copy(screen = MaaScreen.PinGate())
    }

    fun onPinChange(value: String) {
        val screen = _state.value.screen as? MaaScreen.PinGate ?: return
        val digits = value.filter { it.isDigit() }.take(6)
        _state.value = _state.value.copy(screen = screen.copy(pin = digits, errorCode = null))
    }

    fun unlockSettings() {
        val screen = _state.value.screen as? MaaScreen.PinGate ?: return
        if (unlocking) return
        if (!Validation.pin(screen.pin)) {
            _state.value = _state.value.copy(screen = screen.copy(errorCode = "INVALID_PIN"))
            return
        }
        unlocking = true
        _state.value = _state.value.copy(screen = screen.copy(submitting = true, errorCode = null))
        scope.launch {
            try {
                familyRepo.verifyAdminPin(memberId, screen.pin)
                _state.value = _state.value.copy(screen = MaaScreen.Settings())
            } catch (e: ApiException) {
                val s = _state.value
                if (s.screen is MaaScreen.PinGate) {
                    _state.value = s.copy(screen = screen.copy(pin = "", submitting = false, errorCode = e.code))
                }
            } catch (e: Exception) {
                val s = _state.value
                if (s.screen is MaaScreen.PinGate) {
                    _state.value = s.copy(screen = screen.copy(submitting = false, errorCode = "NETWORK"))
                }
            } finally {
                unlocking = false
            }
        }
    }

    fun closeSettings() {
        _state.value = _state.value.copy(screen = MaaScreen.Home())
    }

    fun setLanguage(tag: String) {
        val normalized = when {
            tag.startsWith("hi") -> "hi"
            tag.startsWith("kn") -> "kn"
            else -> "en"
        }
        val screen = _state.value.screen as? MaaScreen.Settings ?: return
        if (screen.languageSaving) return
        _state.value = _state.value.copy(screen = screen.copy(languageSaving = true, errorCode = null))
        scope.launch {
            try {
                val id = _state.value.me?.id ?: memberId
                familyRepo.updateMember(id, locale = normalized)
                container.session.locale = normalized
                container.platform.setAppLocale(normalized)
                val s = _state.value
                if (s.screen is MaaScreen.Settings) {
                    _state.value = s.copy(screen = MaaScreen.Settings())
                }
            } catch (e: ApiException) {
                val s = _state.value
                if (s.screen is MaaScreen.Settings) {
                    _state.value = s.copy(screen = screen.copy(languageSaving = false, errorCode = e.code))
                }
            } catch (e: Exception) {
                val s = _state.value
                if (s.screen is MaaScreen.Settings) {
                    _state.value = s.copy(screen = screen.copy(languageSaving = false, errorCode = "NETWORK"))
                }
            }
        }
    }

    fun adminDisplayName(): String = _state.value.adminName ?: ""

    fun currentLanguage(): String = container.session.locale ?: "en"

    fun todayLabel(): String = container.platform.todayLabel()

    fun formatTime(isoTimestamp: String): String = container.platform.formatTime(isoTimestamp)

    fun copyPaidReceipt(request: PaymentRequest) {
        val approver = memberName(request.decidedBy)
        val text = paidReceiptText(request, approver)
        container.platform.copyToClipboard("ParivaarPay", text)
    }

    fun sharePaidReceipt(request: PaymentRequest) {
        val approver = memberName(request.decidedBy)
        val text = paidReceiptText(request, approver)
        container.platform.shareText(text)
    }

    private fun paidReceiptText(request: PaymentRequest, paidBy: String): String {
        val payee = request.payeeName?.takeIf { it.isNotBlank() } ?: request.payeeVpa
        val amount = Money.formatIndian(request.amountPaise, includeSymbol = false)
        val utr = request.upiTxnRef?.takeIf { it.isNotBlank() } ?: "-"
        val time = container.platform.formatTime(request.updatedAt)
        return when (container.session.locale?.substringBefore('-')?.lowercase()) {
            "hi" -> "भुगतान हो गया। ₹$amount $payee को भुगतान किया गया। $paidBy ने भुगतान किया। संदर्भ (UTR): $utr। समय: $time।"
            "kn" -> "ಪಾವತಿ ಪೂರ್ಣಗೊಂಡಿದೆ. ₹$amount ಅನ್ನು $payee ಅವರಿಗೆ ಪಾವತಿಸಲಾಗಿದೆ. $paidBy ಪಾವತಿಸಿದ್ದಾರೆ. ಉಲ್ಲೇಖ (UTR): $utr. ಸಮಯ: $time."
            else -> "Payment done. ₹$amount paid to $payee. Paid by $paidBy. Ref (UTR): $utr. Time: $time."
        }
    }


    fun memberName(id: String?): String {
        if (id == null) return ""
        return FamilyLookup.member(_state.value.family, id)?.displayName ?: ""
    }

    fun speak(text: String) {
        container.platform.speak(text, container.session.locale ?: "en")
    }

    fun resultFeedback(paid: Boolean) {
        container.platform.resultFeedback(paid)
    }

    fun hasRedRisk(request: PaymentRequest?): Boolean = request?.riskLevel == RiskLevels.RED
}
