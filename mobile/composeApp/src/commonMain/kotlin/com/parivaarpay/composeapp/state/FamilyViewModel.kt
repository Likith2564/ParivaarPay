package com.parivaarpay.composeapp.state

import com.parivaarpay.shared.data.ApiException
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.data.CreateShopRequest
import com.parivaarpay.shared.data.FamilyLookup
import com.parivaarpay.shared.data.FamilyView
import com.parivaarpay.shared.data.InviteResult
import com.parivaarpay.shared.data.Member
import com.parivaarpay.shared.data.PaymentRequest
import com.parivaarpay.shared.data.RealtimeEvent
import com.parivaarpay.shared.data.SafetyEvent
import com.parivaarpay.shared.data.Shop
import com.parivaarpay.shared.data.UpdateRulesRequest
import com.parivaarpay.shared.data.UpdateShopRequest
import com.parivaarpay.shared.data.UpiLaunchResult
import com.parivaarpay.shared.domain.MemberStatuses
import com.parivaarpay.shared.domain.Money
import com.parivaarpay.shared.domain.RequestGuards
import com.parivaarpay.shared.domain.RequestStatuses
import com.parivaarpay.shared.domain.RiskLevels
import com.parivaarpay.shared.domain.Roles
import com.parivaarpay.shared.domain.Validation
import com.parivaarpay.shared.domain.upi.UpiOutcome
import com.parivaarpay.shared.domain.upi.UpiResult
import com.parivaarpay.shared.domain.upi.UpiResultParser
import com.parivaarpay.shared.domain.upi.UpiUriBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

enum class FamilyTab { REQUESTS, FAMILY, SHOPS, SAFETY }

data class FamilyUiState(
    val loading: Boolean = true,
    val family: FamilyView? = null,
    val me: Member? = null,
    val requests: List<PaymentRequest> = emptyList(),
    val selected: PaymentRequest? = null,
    val tab: FamilyTab = FamilyTab.REQUESTS,
    val errorCode: String? = null,
    val actionErrorCode: String? = null,
    val busy: Boolean = false,
    val lockHolderName: String? = null,
    val invite: InviteResult? = null,
    val inviteErrorCode: String? = null,
    val inviteBusy: Boolean = false,
    val upiFallback: PaymentRequest? = null,
    val showConfirmPrompt: Boolean = false,
    val showDeclineDialog: Boolean = false,
    val redGateCallTapped: Boolean = false,
    val redGateStartedAtMillis: Long = 0L,
    val nowMillis: Long = 0L,

    // Shops (F-SHOP, D-17)
    val shops: List<Shop> = emptyList(),
    val shopsLoading: Boolean = false,
    val shopsLoaded: Boolean = false,
    val shopsErrorCode: String? = null,
    val shopDialogOpen: Boolean = false,
    val editingShop: Shop? = null,
    val shopForMemberId: String? = null,
    val shopBusy: Boolean = false,
    val shopErrorCode: String? = null,
    val shopValidationKey: String? = null,
    val shopDeleteTarget: Shop? = null,

    // Rules editor (F-APR-07, F-SAFE-06)
    val rulesOpen: Boolean = false,
    val rulesBusy: Boolean = false,
    val rulesErrorCode: String? = null,
    val rulesValidationKey: String? = null,
    val rulesSaved: Boolean = false,

    // Member management (F-FAM-06)
    val renameTarget: Member? = null,
    val removeTarget: Member? = null,
    val memberBusy: Boolean = false,
    val memberErrorCode: String? = null,
    val memberValidationKey: String? = null,

    // Safety alerts (F-SAFE)
    val safetyEvents: List<SafetyEvent> = emptyList(),
    val safetyLoading: Boolean = false,
    val safetyLoaded: Boolean = false,
    val safetyErrorCode: String? = null,
    val safetyAckBusyId: String? = null,

    // Fraud report (F-FRAUD)
    val fraudOpen: Boolean = false,
    val fraudRequest: PaymentRequest? = null,
    val fraudEvent: SafetyEvent? = null,
    val fraudBusy: Boolean = false,
    val fraudErrorCode: String? = null,
    val fraudSubmitted: Boolean = false,

    // Settings
    val settingsOpen: Boolean = false,
    val settingsBusy: Boolean = false,
    val settingsErrorCode: String? = null,
    val settingsSavedLanguage: String? = null,
    val notificationsEnabled: Boolean = true,
)

/**
 * UDF state holder for FAMILY mode: requests inbox/detail (F-APR-02..07),
 * red gating (F-APR-04), claim/pay/result/confirm (F-CONF-01..02), and the
 * family/invite tab (F-FAM-01..07).
 */
class FamilyViewModel(
    private val container: AppContainer,
    private val memberId: String,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(
        FamilyUiState(notificationsEnabled = container.session.notificationsEnabled),
    )
    val state: StateFlow<FamilyUiState> = _state.asStateFlow()

    private val repo = container.requests
    private val familyRepo = container.family
    private var refreshing = false
    private var refreshPending = false
    private var acting = false
    private var handlingResult = false
    private var inviteLoading = false
    private var realtimeStarted = false
    private var shopsLoadingFlag = false
    private var safetyLoadingFlag = false

    fun start() {
        startRealtime()
        _state.value = _state.value.copy(loading = true, errorCode = null)
        refresh()
    }

    private fun startRealtime() {
        if (realtimeStarted) return
        realtimeStarted = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            container.realtime.events.collect { event -> onRealtimeEvent(event) }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            container.realtime.resyncs.collect { refresh() }
        }
    }

    private fun onRealtimeEvent(event: RealtimeEvent) {
        when (event.type) {
            "request.created" -> refresh()
            "request.updated" -> applyRealtimeRequestUpdate(event)
            "member.changed", "rules.changed" -> refresh()
            "safety.alert" -> refreshSafetyEvents()
            else -> Unit
        }
    }

    private fun applyRealtimeRequestUpdate(event: RealtimeEvent) {
        val s = _state.value
        val requestId = event.stringData("requestId") ?: event.entityId ?: return
        val status = event.stringData("status") ?: return
        val version = event.intData("version") ?: event.version
        val requesterId = event.stringData("requesterId")
        val holderId = event.stringData("lockHolderId")
        val existing = s.selected?.takeIf { it.id == requestId }
            ?: s.requests.firstOrNull { it.id == requestId }
        if (existing == null) {
            refresh()
            return
        }
        if (version <= existing.version) return
        val updated = existing.copy(
            status = status,
            version = version,
            requesterId = requesterId ?: existing.requesterId,
            lockHolderId = holderId,
            lockHolderDisplayName = existing.lockHolderDisplayName?.takeIf {
                holderId != null && existing.lockHolderId == holderId
            },
        )
        val list = s.requests.map { if (it.id == requestId) updated else it }
        val selected = if (s.selected?.id == requestId) updated else s.selected
        _state.value = s.copy(requests = list, selected = selected)
        if (s.selected?.id == requestId) refreshSelected()
    }

    fun refresh() {
        if (refreshing) {
            refreshPending = true
            return
        }
        refreshing = true
        scope.launch {
            try {
                while (true) {
                    refreshPending = false
                    try {
                        val view = familyRepo.getFamily()
                        val me = FamilyLookup.member(view, memberId) ?: FamilyLookup.me(view, container.session.deviceId)
                        val list = repo.listRequests(limit = 50)
                        val s = _state.value
                        val merged = mergeRequests(s.requests, list.requests)
                        val selected = s.selected?.let { sel ->
                            val candidate = list.requests.firstOrNull { it.id == sel.id }
                                ?: runCatching { repo.getRequest(sel.id) }.getOrNull()
                            if (candidate != null && candidate.version >= sel.version) candidate else sel
                        }
                        _state.value = s.copy(
                            loading = false,
                            family = view,
                            me = me,
                            requests = merged,
                            selected = selected,
                            errorCode = null,
                        )
                        val role = me?.role ?: s.me?.role
                        if (Roles.isApprover(role.orEmpty())) {
                            if (s.tab == FamilyTab.SAFETY) {
                                refreshSafetyEvents(silent = s.safetyLoaded)
                            } else if (!s.safetyLoaded) {
                                refreshSafetyEvents(silent = true)
                            }
                        }
                        if (s.tab == FamilyTab.SHOPS && !s.shopsLoaded) refreshShops()
                    } catch (e: ApiException) {
                        val s = _state.value
                        if (s.family == null) {
                            _state.value = s.copy(loading = false, errorCode = e.code)
                        }
                    } catch (e: Exception) {
                        val s = _state.value
                        if (s.family == null) {
                            _state.value = s.copy(loading = false, errorCode = "NETWORK")
                        }
                    }
                    if (!refreshPending) break
                }
            } finally {
                refreshing = false
                if (refreshPending) {
                    refreshPending = false
                    refresh()
                }
            }
        }
    }

    /** Never let a slower REST snapshot regress a newer WS-applied version. */
    private fun mergeRequests(
        current: List<PaymentRequest>,
        fetched: List<PaymentRequest>,
    ): List<PaymentRequest> {
        val currentById = current.associateBy { it.id }
        return fetched.map { item ->
            val existing = currentById[item.id]
            if (existing != null && existing.version > item.version) existing else item
        }
    }

    fun retry() {
        start()
    }

    fun selectTab(tab: FamilyTab) {
        _state.value = _state.value.copy(tab = tab)
        when (tab) {
            FamilyTab.SHOPS -> if (!_state.value.shopsLoaded) refreshShops()
            FamilyTab.SAFETY -> refreshSafetyEvents()
            else -> Unit
        }
    }

    fun dismissError() {
        _state.value = _state.value.copy(errorCode = null)
    }

    fun clearActionError() {
        _state.value = _state.value.copy(actionErrorCode = null, lockHolderName = null)
    }

    fun tick() {
        _state.value = _state.value.copy(nowMillis = container.platform.nowMillis())
    }

    // ---------------------------------------------------------------------
    // Request detail / approval
    // ---------------------------------------------------------------------

    fun selectRequest(id: String) {
        val req = _state.value.requests.firstOrNull { it.id == id } ?: return
        val now = container.platform.nowMillis()
        _state.value = _state.value.copy(
            selected = req,
            actionErrorCode = null,
            lockHolderName = null,
            showConfirmPrompt = false,
            showDeclineDialog = false,
            redGateCallTapped = false,
            redGateStartedAtMillis = now,
            nowMillis = now,
        )
        container.platform.setSecureScreen(true)
    }

    fun closeDetail() {
        container.platform.setSecureScreen(false)
        _state.value = _state.value.copy(
            selected = null,
            actionErrorCode = null,
            lockHolderName = null,
            showConfirmPrompt = false,
            showDeclineDialog = false,
        )
    }

    fun actorId(): String? = _state.value.me?.id

    fun role(): String? = _state.value.me?.role

    fun canApproveSelected(): Boolean {
        val s = _state.value
        val req = s.selected ?: return false
        return RequestGuards.canRequestApprove(role(), req.status, req.requesterId, actorId())
    }

    /** Lock holder can retry launching the UPI app if the first launch failed. */
    fun canLaunchOwnLock(): Boolean {
        val req = _state.value.selected ?: return false
        return Roles.isApprover(role()) && req.status == RequestStatuses.APPROVING &&
            req.launchedAt == null && req.lockHolderId == actorId()
    }

    fun canCosignSelected(): Boolean {
        val s = _state.value
        val req = s.selected ?: return false
        val actor = actorId()
        return RequestGuards.canCosign(req.status, req.cosignRequired, req.cosignedBy, role()) &&
            req.cosignedBy != actor && req.requesterId != actor
    }

    fun cosignBlocksSelected(): Boolean {
        val req = _state.value.selected ?: return false
        return RequestGuards.cosignBlocksPay(req.cosignRequired, req.cosignedBy)
    }

    fun redGateSatisfied(): Boolean {
        val s = _state.value
        val req = s.selected ?: return true
        return RequestGuards.isRedGateSatisfied(req.riskLevel, s.redGateCallTapped, s.nowMillis - s.redGateStartedAtMillis)
    }

    fun redGateRemainingSeconds(): Int {
        val s = _state.value
        val req = s.selected ?: return 0
        return RequestGuards.redGateRemainingSeconds(req.riskLevel, s.redGateCallTapped, s.nowMillis - s.redGateStartedAtMillis)
    }

    fun canDeclineSelected(): Boolean {
        val req = _state.value.selected ?: return false
        return RequestGuards.canDecline(role(), req.status, req.launchedAt)
    }

    fun canReleaseSelected(): Boolean {
        val s = _state.value
        val req = s.selected ?: return false
        return RequestGuards.canReleaseLock(role(), actorId(), req.lockHolderId, req.status, req.launchedAt)
    }

    fun needsConfirmSelected(): Boolean {
        val s = _state.value
        val req = s.selected ?: return false
        return RequestGuards.needsConfirm(role(), req.status, req.requesterId, actorId())
    }

    fun requesterName(req: PaymentRequest): String =
        FamilyLookup.member(_state.value.family, req.requesterId)?.displayName ?: ""

    fun approverName(req: PaymentRequest): String {
        val id = req.decidedBy ?: return ""
        return FamilyLookup.member(_state.value.family, id)?.displayName ?: ""
    }

    /** F-APR-03/04: Call Maa opens the dialer and unlocks "Pay anyway" for red requests. */
    fun callRequester() {
        val s = _state.value
        val req = s.selected ?: return
        val name = requesterName(req).takeIf { it.isNotBlank() }
            ?: FamilyLookup.member(s.family, req.requesterId)?.displayName
        val member = FamilyLookup.member(s.family, req.requesterId)
        container.platform.dialContact(name, member?.phone)
        if (req.riskLevel == RiskLevels.RED) {
            _state.value = _state.value.copy(redGateCallTapped = true, nowMillis = container.platform.nowMillis())
        }
    }

    /**
     * F-APR-05/06, F-CONF-01/02: claim lock -> launch marker -> UPI chooser ->
     * parse result -> submit result. All guards are mirrored client-side; the
     * server remains authoritative.
     */
    fun payWithUpi() {
        val s = _state.value
        val req = s.selected ?: return
        if (acting) return
        val resumingLock = canLaunchOwnLock()
        if (!canApproveSelected() && !resumingLock) return
        if (cosignBlocksSelected()) {
            _state.value = s.copy(actionErrorCode = "COSIGN_REQUIRED")
            return
        }
        if (!resumingLock && !redGateSatisfied()) return
        if (!container.platform.hasUpiApp()) {
            _state.value = s.copy(upiFallback = req, actionErrorCode = null)
            return
        }
        acting = true
        _state.value = s.copy(busy = true, actionErrorCode = null, lockHolderName = null)
        scope.launch {
            try {
                var current = _state.value.selected ?: req
                if (current.status == RequestStatuses.PENDING) {
                    current = repo.claimRequest(req.id)
                    updateRequest(current)
                    if (current.status != RequestStatuses.APPROVING) return@launch
                }
                val launched = repo.launchRequest(req.id)
                updateRequest(launched)
                val uri = UpiUriBuilder.build(
                    payeeVpa = launched.payeeVpa,
                    payeeName = launched.payeeName,
                    amountPaise = launched.amountPaise,
                    shortId = launched.shortId,
                )
                _state.value = _state.value.copy(busy = false)
                container.platform.launchUpiPayment(uri) { result ->
                    scope.launch { handleUpiResult(req.id, result) }
                }
            } catch (e: ApiException) {
                val lockName = if (e.code == "LOCK_HELD") e.problem.lockHolderDisplayName else null
                _state.value = _state.value.copy(
                    busy = false,
                    actionErrorCode = e.code,
                    lockHolderName = lockName,
                )
                if (e.code == "LOCK_HELD" || e.code == "ALREADY_APPROVING" || e.code == "INVALID_TRANSITION" ||
                    e.code == "LOCK_EXPIRED" || e.code == "COSIGN_REQUIRED"
                ) {
                    refreshSelected()
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false, actionErrorCode = "NETWORK")
            } finally {
                acting = false
            }
        }
    }

    private suspend fun handleUpiResult(requestId: String, result: UpiLaunchResult) {
        if (handlingResult) return
        handlingResult = true
        val parsed = when (result) {
            is UpiLaunchResult.Returned -> UpiResultParser.parse(result.rawResponse)
            UpiLaunchResult.Cancelled,
            is UpiLaunchResult.Error,
            UpiLaunchResult.NoUpiApp,
            -> UpiResult(UpiOutcome.UNCONFIRMED, null, "", null)
        }
        val status = when (parsed.outcome) {
            UpiOutcome.SUCCESS -> "SUCCESS"
            UpiOutcome.FAILURE -> "FAILURE"
            UpiOutcome.UNCONFIRMED -> "UNCONFIRMED"
        }
        try {
            val updated = repo.submitResult(
                id = requestId,
                status = status,
                txnRef = parsed.txnRef,
                rawResponse = parsed.rawResponse.takeIf { it.isNotEmpty() },
            )
            updateRequest(updated)
            if (updated.status == RequestStatuses.UNCONFIRMED) {
                val s = _state.value
                if (s.selected?.id == updated.id) {
                    _state.value = s.copy(showConfirmPrompt = true)
                }
            }
        } catch (e: ApiException) {
            _state.value = _state.value.copy(actionErrorCode = e.code)
            refreshSelected()
        } catch (e: Exception) {
            _state.value = _state.value.copy(actionErrorCode = "NETWORK")
            refreshSelected()
        } finally {
            handlingResult = false
        }
    }

    private fun updateRequest(updated: PaymentRequest) {
        val s = _state.value
        val list = s.requests.map { existing ->
            if (existing.id == updated.id && updated.version >= existing.version) updated else existing
        }
        val selected = when {
            s.selected?.id != updated.id -> s.selected
            updated.version >= s.selected.version -> updated
            else -> s.selected
        }
        _state.value = s.copy(requests = list, selected = selected)
    }

    private fun refreshSelected() {
        val id = _state.value.selected?.id ?: return
        scope.launch {
            try {
                val updated = repo.getRequest(id)
                updateRequest(updated)
            } catch (e: Exception) {
                // Keep current state.
            }
        }
    }

    // ---------------------------------------------------------------------
    // Decline / cosign / release / confirm (F-APR-03/07, F-CONF-02)
    // ---------------------------------------------------------------------

    fun openDeclineDialog() {
        _state.value = _state.value.copy(showDeclineDialog = true)
    }

    fun closeDeclineDialog() {
        _state.value = _state.value.copy(showDeclineDialog = false)
    }

    fun decline(reasonCode: String, note: String) {
        val req = _state.value.selected ?: return
        if (acting) return
        val trimmed = note.trim()
        if (trimmed.length > 200) {
            _state.value = _state.value.copy(actionErrorCode = "VALIDATION_FAILED")
            return
        }
        acting = true
        _state.value = _state.value.copy(busy = true, actionErrorCode = null, showDeclineDialog = false)
        scope.launch {
            try {
                val updated = repo.declineRequest(req.id, reasonCode, Validation.declineNote(trimmed))
                updateRequest(updated)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(actionErrorCode = e.code)
                if (e.code == "INVALID_TRANSITION" || e.code == "ALREADY_APPROVING") refreshSelected()
            } catch (e: Exception) {
                _state.value = _state.value.copy(actionErrorCode = "NETWORK")
            } finally {
                acting = false
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    fun cosign() {
        val req = _state.value.selected ?: return
        if (acting) return
        acting = true
        _state.value = _state.value.copy(busy = true, actionErrorCode = null)
        scope.launch {
            try {
                val updated = repo.cosignRequest(req.id)
                updateRequest(updated)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(actionErrorCode = e.code)
                if (e.code == "ALREADY_COSIGNED") refreshSelected()
            } catch (e: Exception) {
                _state.value = _state.value.copy(actionErrorCode = "NETWORK")
            } finally {
                acting = false
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    fun releaseLock() {
        val req = _state.value.selected ?: return
        if (acting) return
        acting = true
        _state.value = _state.value.copy(busy = true, actionErrorCode = null)
        scope.launch {
            try {
                val updated = repo.releaseRequest(req.id)
                updateRequest(updated)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(actionErrorCode = e.code)
                refreshSelected()
            } catch (e: Exception) {
                _state.value = _state.value.copy(actionErrorCode = "NETWORK")
            } finally {
                acting = false
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    fun confirm(wentThrough: Boolean, txnRef: String? = null) {
        val req = _state.value.selected ?: return
        if (acting) return
        acting = true
        _state.value = _state.value.copy(busy = true, actionErrorCode = null, showConfirmPrompt = false)
        scope.launch {
            try {
                val ref = txnRef?.trim()?.takeIf { it.isNotEmpty() }
                val updated = repo.confirmRequest(req.id, wentThrough, ref)
                updateRequest(updated)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(actionErrorCode = e.code)
                refreshSelected()
            } catch (e: Exception) {
                _state.value = _state.value.copy(actionErrorCode = "NETWORK")
            } finally {
                acting = false
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    fun dismissConfirmPrompt() {
        _state.value = _state.value.copy(showConfirmPrompt = false)
    }

    fun dismissUpiFallback() {
        _state.value = _state.value.copy(upiFallback = null)
    }

    fun copyUpiDetails() {
        val req = _state.value.upiFallback ?: _state.value.selected ?: return
        val text = "${req.payeeVpa}\n₹${req.amountPaise / 100}.${(req.amountPaise % 100).toString().padStart(2, '0')}"
        container.platform.copyToClipboard("ParivaarPay", text)
    }

    // ---------------------------------------------------------------------
    // Family tab / invites (F-FAM-01..04)
    // ---------------------------------------------------------------------

    fun isAdmin(): Boolean = _state.value.me?.role == Roles.ADMIN

    fun formatTime(isoTimestamp: String): String = container.platform.formatTime(isoTimestamp)

    fun formatClockTime(isoTimestamp: String): String = container.platform.formatClockTime(isoTimestamp)

    fun dayOffsetFromToday(isoTimestamp: String): Int? = container.platform.dayOffsetFromToday(isoTimestamp)

    fun memberName(id: String?): String {
        if (id == null) return ""
        return FamilyLookup.member(_state.value.family, id)?.displayName ?: ""
    }

    fun createInvite(role: String) {
        if (inviteLoading) return
        inviteLoading = true
        _state.value = _state.value.copy(inviteBusy = true, inviteErrorCode = null, invite = null)
        scope.launch {
            try {
                val res = familyRepo.createInvite(role)
                _state.value = _state.value.copy(invite = res, inviteBusy = false, inviteErrorCode = null)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(inviteBusy = false, inviteErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(inviteBusy = false, inviteErrorCode = "NETWORK")
            } finally {
                inviteLoading = false
            }
        }
    }

    fun closeInvite() {
        _state.value = _state.value.copy(invite = null, inviteErrorCode = null)
    }

    fun copyInviteLink() {
        val invite = _state.value.invite ?: return
        container.platform.copyToClipboard("ParivaarPay", invite.url)
    }

    fun shareInviteLink() {
        val invite = _state.value.invite ?: return
        container.platform.shareText(invite.url)
    }

    fun confirmMember(id: String) {
        if (acting) return
        acting = true
        _state.value = _state.value.copy(busy = true, actionErrorCode = null)
        scope.launch {
            try {
                familyRepo.confirmMember(id)
                val view = familyRepo.getFamily()
                _state.value = _state.value.copy(family = view, busy = false)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(busy = false, actionErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false, actionErrorCode = "NETWORK")
            } finally {
                acting = false
            }
        }
    }

    // ---------------------------------------------------------------------
    // Member management (F-FAM-06)
    // ---------------------------------------------------------------------

    fun openRenameMember(member: Member) {
        if (!isAdmin() && member.id != _state.value.me?.id) return
        if (member.status == MemberStatuses.REMOVED) return
        _state.value = _state.value.copy(
            renameTarget = member,
            memberErrorCode = null,
            memberValidationKey = null,
        )
    }

    fun closeRenameMember() {
        _state.value = _state.value.copy(
            renameTarget = null,
            memberErrorCode = null,
            memberValidationKey = null,
        )
    }

    fun renameMember(newName: String, phoneNumber: String) {
        val target = _state.value.renameTarget ?: return
        if (_state.value.memberBusy) return
        val name = Validation.displayName(newName)
        if (name == null) {
            _state.value = _state.value.copy(memberValidationKey = "validation_name_required", memberErrorCode = null)
            return
        }
        val phone = Validation.normalizePhoneNumber(phoneNumber)
        if (phone == null) {
            _state.value = _state.value.copy(memberValidationKey = "validation_phone_invalid", memberErrorCode = null)
            return
        }
        _state.value = _state.value.copy(
            memberBusy = true,
            memberErrorCode = null,
            memberValidationKey = null,
        )
        scope.launch {
            try {
                familyRepo.updateMember(target.id, displayName = name, phone = phone)
                val view = familyRepo.getFamily()
                _state.value = _state.value.copy(family = view, memberBusy = false, renameTarget = null)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(memberBusy = false, memberErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(memberBusy = false, memberErrorCode = "NETWORK")
            }
        }
    }

    fun openRemoveMember(member: Member) {
        if (!isAdmin()) return
        if (member.id == _state.value.me?.id) return
        _state.value = _state.value.copy(removeTarget = member, memberErrorCode = null)
    }

    fun closeRemoveMember() {
        _state.value = _state.value.copy(removeTarget = null, memberErrorCode = null)
    }

    fun confirmRemoveMember() {
        val target = _state.value.removeTarget ?: return
        if (_state.value.memberBusy) return
        _state.value = _state.value.copy(memberBusy = true, memberErrorCode = null)
        scope.launch {
            try {
                familyRepo.removeMember(target.id)
                val view = familyRepo.getFamily()
                _state.value = _state.value.copy(
                    family = view,
                    memberBusy = false,
                    removeTarget = null,
                    memberErrorCode = null,
                )
            } catch (e: ApiException) {
                _state.value = _state.value.copy(memberBusy = false, memberErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(memberBusy = false, memberErrorCode = "NETWORK")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Rules editor (F-APR-07, F-SAFE-06)
    // ---------------------------------------------------------------------

    fun openRules() {
        if (!isAdmin()) return
        _state.value = _state.value.copy(
            rulesOpen = true,
            rulesErrorCode = null,
            rulesValidationKey = null,
            rulesSaved = false,
        )
    }

    fun closeRules() {
        _state.value = _state.value.copy(
            rulesOpen = false,
            rulesErrorCode = null,
            rulesValidationKey = null,
            rulesSaved = false,
        )
    }

    fun saveRules(maxRupees: String, cosignRupees: String, codeWordHint: String) {
        if (!isAdmin() || _state.value.rulesBusy) return
        val maxPaise = Money.parseDecimalToPaise(maxRupees)
        if (maxPaise == null || maxPaise < Money.MIN_PAISE) {
            _state.value = _state.value.copy(rulesValidationKey = "rules_max_invalid", rulesErrorCode = null)
            return
        }
        val cosignPaise = if (cosignRupees.isBlank()) {
            null
        } else {
            val parsed = Money.parseDecimalToPaise(cosignRupees)
            if (parsed == null || parsed < Money.MIN_PAISE) {
                _state.value = _state.value.copy(rulesValidationKey = "rules_cosign_invalid", rulesErrorCode = null)
                return
            }
            parsed
        }
        val hint = codeWordHint.trim()
        if (hint.length > 100) {
            _state.value = _state.value.copy(rulesValidationKey = "rules_hint_too_long", rulesErrorCode = null)
            return
        }
        _state.value = _state.value.copy(
            rulesBusy = true,
            rulesErrorCode = null,
            rulesValidationKey = null,
            rulesSaved = false,
        )
        scope.launch {
            try {
                val rules = familyRepo.updateRules(
                    UpdateRulesRequest(
                        maxAmountPaise = maxPaise,
                        cosignThresholdPaise = cosignPaise,
                        // Empty string clears the code-word hint on the server.
                        codeWordHint = hint,
                    ),
                )
                val view = _state.value.family
                val updatedFamily = if (view != null) view.copy(rules = rules) else familyRepo.getFamily()
                _state.value = _state.value.copy(
                    family = updatedFamily,
                    rulesBusy = false,
                    rulesSaved = true,
                )
            } catch (e: ApiException) {
                _state.value = _state.value.copy(rulesBusy = false, rulesErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(rulesBusy = false, rulesErrorCode = "NETWORK")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Shops management (F-SHOP, D-17)
    // ---------------------------------------------------------------------

    fun refreshShops() {
        if (shopsLoadingFlag) return
        shopsLoadingFlag = true
        _state.value = _state.value.copy(shopsLoading = true, shopsErrorCode = null)
        scope.launch {
            try {
                val list = familyRepo.listShops()
                _state.value = _state.value.copy(
                    shops = list,
                    shopsLoading = false,
                    shopsLoaded = true,
                    shopsErrorCode = null,
                )
            } catch (e: ApiException) {
                _state.value = _state.value.copy(shopsLoading = false, shopsErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(shopsLoading = false, shopsErrorCode = "NETWORK")
            } finally {
                shopsLoadingFlag = false
            }
        }
    }

    fun shopMembers(): List<Member> =
        _state.value.family?.members.orEmpty().filter {
            it.role == Roles.PROTECTED && it.status != MemberStatuses.REMOVED
        }

    private fun defaultShopMemberId(): String? =
        shopMembers().firstOrNull()?.id ?: _state.value.me?.id

    fun openAddShop(forMemberId: String? = null) {
        if (!isAdmin()) return
        _state.value = _state.value.copy(
            shopDialogOpen = true,
            editingShop = null,
            shopForMemberId = forMemberId ?: defaultShopMemberId(),
            shopErrorCode = null,
            shopValidationKey = null,
        )
    }

    fun openEditShop(shop: Shop) {
        if (!isAdmin()) return
        _state.value = _state.value.copy(
            shopDialogOpen = true,
            editingShop = shop,
            shopForMemberId = shop.forMemberId,
            shopErrorCode = null,
            shopValidationKey = null,
        )
    }

    fun closeShopDialog() {
        _state.value = _state.value.copy(
            shopDialogOpen = false,
            editingShop = null,
            shopForMemberId = null,
            shopErrorCode = null,
            shopValidationKey = null,
        )
    }

    fun saveShop(
        forMemberId: String?,
        vpa: String,
        payeeName: String,
        localLabel: String,
        isMerchant: Boolean,
    ) {
        if (!isAdmin() || _state.value.shopBusy) return
        val cleanVpa = vpa.trim()
        if (!VPA_RE.matches(cleanVpa)) {
            _state.value = _state.value.copy(shopValidationKey = "shop_invalid_vpa", shopErrorCode = null)
            return
        }
        val editing = _state.value.editingShop
        val memberId = forMemberId ?: editing?.forMemberId ?: defaultShopMemberId()
        if (editing == null && memberId.isNullOrBlank()) {
            _state.value = _state.value.copy(shopValidationKey = "shop_invalid_vpa", shopErrorCode = null)
            return
        }
        _state.value = _state.value.copy(shopBusy = true, shopErrorCode = null, shopValidationKey = null)
        scope.launch {
            try {
                if (editing == null) {
                    familyRepo.createShop(
                        CreateShopRequest(
                            forMemberId = memberId!!,
                            vpa = cleanVpa,
                            payeeName = payeeName.trim().ifEmpty { null },
                            localLabel = localLabel.trim().ifEmpty { null },
                            isMerchant = isMerchant,
                        ),
                    )
                } else {
                    familyRepo.updateShop(
                        editing.id,
                        UpdateShopRequest(
                            vpa = cleanVpa,
                            // Empty strings clear optional fields on the server.
                            payeeName = payeeName.trim(),
                            localLabel = localLabel.trim(),
                            isMerchant = isMerchant,
                        ),
                    )
                }
                _state.value = _state.value.copy(shopBusy = false, shopDialogOpen = false, editingShop = null)
                refreshShops()
            } catch (e: ApiException) {
                _state.value = _state.value.copy(shopBusy = false, shopErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(shopBusy = false, shopErrorCode = "NETWORK")
            }
        }
    }

    fun askDeleteShop(shop: Shop) {
        if (!isAdmin()) return
        _state.value = _state.value.copy(shopDeleteTarget = shop, shopErrorCode = null)
    }

    fun dismissDeleteShop() {
        _state.value = _state.value.copy(shopDeleteTarget = null)
    }

    fun confirmDeleteShop() {
        val target = _state.value.shopDeleteTarget ?: return
        if (_state.value.shopBusy) return
        _state.value = _state.value.copy(shopBusy = true, shopErrorCode = null)
        scope.launch {
            try {
                familyRepo.deleteShop(target.id)
                _state.value = _state.value.copy(shopBusy = false, shopDeleteTarget = null)
                refreshShops()
            } catch (e: ApiException) {
                _state.value = _state.value.copy(shopBusy = false, shopDeleteTarget = null, shopErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(shopBusy = false, shopDeleteTarget = null, shopErrorCode = "NETWORK")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Safety alerts (F-SAFE, PRODUCT §11.4)
    // ---------------------------------------------------------------------

    fun refreshSafetyEvents(silent: Boolean = false) {
        val role = _state.value.me?.role
        if (!Roles.isApprover(role.orEmpty())) return
        if (safetyLoadingFlag) return
        safetyLoadingFlag = true
        if (!silent) _state.value = _state.value.copy(safetyLoading = true, safetyErrorCode = null)
        scope.launch {
            try {
                val page = familyRepo.listSafetyEvents(limit = 50)
                _state.value = _state.value.copy(
                    safetyEvents = page.events,
                    safetyLoading = false,
                    safetyLoaded = true,
                    safetyErrorCode = null,
                )
            } catch (e: ApiException) {
                _state.value = _state.value.copy(
                    safetyLoading = false,
                    safetyErrorCode = if (silent) _state.value.safetyErrorCode else e.code,
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    safetyLoading = false,
                    safetyErrorCode = if (silent) _state.value.safetyErrorCode else "NETWORK",
                )
            } finally {
                safetyLoadingFlag = false
            }
        }
    }

    fun ackSafetyEvent(id: String) {
        if (_state.value.safetyAckBusyId != null) return
        _state.value = _state.value.copy(safetyAckBusyId = id, safetyErrorCode = null)
        scope.launch {
            try {
                val updated = familyRepo.ackSafetyEvent(id)
                val list = _state.value.safetyEvents.map { if (it.id == id) updated else it }
                _state.value = _state.value.copy(safetyEvents = list, safetyAckBusyId = null)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(safetyAckBusyId = null, safetyErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(safetyAckBusyId = null, safetyErrorCode = "NETWORK")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Fraud report (F-FRAUD, PRODUCT §5.7)
    // ---------------------------------------------------------------------

    fun openFraudReportForRequest(req: PaymentRequest) {
        _state.value = _state.value.copy(
            fraudOpen = true,
            fraudRequest = req,
            fraudEvent = null,
            fraudBusy = false,
            fraudErrorCode = null,
            fraudSubmitted = false,
            nowMillis = container.platform.nowMillis(),
        )
    }

    fun openFraudReportForEvent(event: SafetyEvent) {
        _state.value = _state.value.copy(
            fraudOpen = true,
            fraudRequest = null,
            fraudEvent = event,
            fraudBusy = false,
            fraudErrorCode = null,
            fraudSubmitted = false,
            nowMillis = container.platform.nowMillis(),
        )
    }

    /** Closes the fraud-report screen and returns to whichever screen opened it. */
    fun closeFraudReport() {
        _state.value = _state.value.copy(
            fraudOpen = false,
            fraudRequest = null,
            fraudEvent = null,
            fraudBusy = false,
            fraudErrorCode = null,
            fraudSubmitted = false,
        )
    }

    fun submitFraudReport() {
        val s = _state.value
        if (s.fraudBusy || s.fraudSubmitted) return
        val req = s.fraudRequest
        val event = s.fraudEvent
        if (req == null && event == null) return
        val details = buildJsonObject {
            if (req != null) {
                put("amountPaise", JsonPrimitive(req.amountPaise))
                put("payeeVpa", JsonPrimitive(req.payeeVpa))
                req.payeeName?.let { put("payeeName", JsonPrimitive(it)) }
                put("isMerchant", JsonPrimitive(req.isMerchant))
                put("requestCreatedAt", JsonPrimitive(req.createdAt))
                put("requestUpdatedAt", JsonPrimitive(req.updatedAt))
                req.upiTxnRef?.let { put("utr", JsonPrimitive(it)) }
                put("requestStatus", JsonPrimitive(req.status))
            }
            if (event != null) {
                put("safetyEventId", JsonPrimitive(event.id))
                put("safetyKind", JsonPrimitive(event.kind))
                event.context?.let { put("safetyContext", it) }
            }
            container.platform.upiAppLabel()?.let { put("upiApp", JsonPrimitive(it)) }
            put("channel", JsonPrimitive("mobile"))
        }
        _state.value = s.copy(fraudBusy = true, fraudErrorCode = null)
        scope.launch {
            try {
                familyRepo.createFraudReport(req?.id, details)
                _state.value = _state.value.copy(fraudBusy = false, fraudSubmitted = true)
            } catch (e: ApiException) {
                _state.value = _state.value.copy(fraudBusy = false, fraudErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(fraudBusy = false, fraudErrorCode = "NETWORK")
            }
        }
    }

    fun dialCyberHelpline() {
        container.platform.dialNumber("1930")
    }

    fun openCyberPortal() {
        container.platform.openUrl("https://cybercrime.gov.in")
    }

    fun copyFraudSummary(text: String) {
        container.platform.copyToClipboard("ParivaarPay", text)
    }

    /** Seconds since payment (for PAID requests) or since the alert was raised. */
    fun fraudElapsedSeconds(): Long? {
        val s = _state.value
        val req = s.fraudRequest
        val iso = if (req != null && req.status == RequestStatuses.PAID) {
            req.updatedAt
        } else {
            s.fraudEvent?.createdAt
        }
        if (iso == null) return null
        val then = container.platform.isoMillis(iso) ?: return null
        val now = s.nowMillis.takeIf { it > 0L } ?: container.platform.nowMillis()
        return ((now - then) / 1000L).coerceAtLeast(0L)
    }

    // ---------------------------------------------------------------------
    // Settings
    // ---------------------------------------------------------------------

    fun openSettings() {
        _state.value = _state.value.copy(
            settingsOpen = true,
            settingsErrorCode = null,
            settingsSavedLanguage = null,
        )
    }

    fun closeSettings() {
        _state.value = _state.value.copy(
            settingsOpen = false,
            settingsErrorCode = null,
            settingsSavedLanguage = null,
        )
    }

    fun currentLocale(): String = container.session.locale ?: "en"

    fun setOwnLanguage(tag: String) {
        val locale = when {
            tag.startsWith("hi") -> "hi"
            tag.startsWith("kn") -> "kn"
            else -> "en"
        }
        val me = _state.value.me ?: return
        if (_state.value.settingsBusy) return
        _state.value = _state.value.copy(settingsBusy = true, settingsErrorCode = null)
        scope.launch {
            try {
                val updated = familyRepo.updateMember(me.id, locale = locale)
                container.session.locale = locale
                container.platform.setAppLocale(locale)
                val view = _state.value.family
                val family = if (view != null) {
                    view.copy(members = view.members.map { if (it.id == updated.id) updated else it })
                } else {
                    view
                }
                _state.value = _state.value.copy(
                    family = family,
                    me = if (me.id == updated.id) updated else _state.value.me,
                    settingsBusy = false,
                    settingsSavedLanguage = locale,
                )
            } catch (e: ApiException) {
                _state.value = _state.value.copy(settingsBusy = false, settingsErrorCode = e.code)
            } catch (e: Exception) {
                _state.value = _state.value.copy(settingsBusy = false, settingsErrorCode = "NETWORK")
            }
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        container.session.notificationsEnabled = enabled
        _state.value = _state.value.copy(notificationsEnabled = enabled)
        if (enabled) container.platform.ensureNotificationPermission()
    }

    fun requestNotificationPermission() {
        container.platform.ensureNotificationPermission()
    }

    fun upiAppLabel(): String? = container.platform.upiAppLabel()

    fun appVersion(): String = container.platform.deviceInfo().appVersion

    companion object {
        private val VPA_RE = Regex("^[a-z0-9._-]{2,}@[a-z0-9.-]{2,}$", RegexOption.IGNORE_CASE)
    }
}
