package com.parivaarpay.composeapp.state

import com.parivaarpay.shared.data.ApiException
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.data.FamilyLookup
import com.parivaarpay.shared.data.FamilyView
import com.parivaarpay.shared.data.InviteResult
import com.parivaarpay.shared.data.Member
import com.parivaarpay.shared.data.PaymentRequest
import com.parivaarpay.shared.data.RealtimeEvent
import com.parivaarpay.shared.data.UpiLaunchResult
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

enum class FamilyTab { REQUESTS, FAMILY }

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
    private val _state = MutableStateFlow(FamilyUiState())
    val state: StateFlow<FamilyUiState> = _state.asStateFlow()

    private val repo = container.requests
    private val familyRepo = container.family
    private var refreshing = false
    private var refreshPending = false
    private var acting = false
    private var handlingResult = false
    private var inviteLoading = false
    private var realtimeStarted = false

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
        container.platform.dialByName(name)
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

    fun confirm(wentThrough: Boolean) {
        val req = _state.value.selected ?: return
        if (acting) return
        acting = true
        _state.value = _state.value.copy(busy = true, actionErrorCode = null, showConfirmPrompt = false)
        scope.launch {
            try {
                val updated = repo.confirmRequest(req.id, wentThrough)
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
}
