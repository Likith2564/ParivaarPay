package com.parivaarpay.composeapp.state

import com.parivaarpay.shared.data.ApiException
import com.parivaarpay.shared.data.AppContainer
import com.parivaarpay.shared.data.FamilyLookup
import com.parivaarpay.shared.data.Modes
import com.parivaarpay.shared.domain.InviteTokens
import com.parivaarpay.shared.domain.MemberStatuses
import com.parivaarpay.shared.domain.Roles
import com.parivaarpay.shared.domain.Validation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AppState {
    data object Loading : AppState

    data class Onboarding(
        val baseUrl: String,
        val language: String,
        val serverInput: String,
        val busy: Boolean = false,
        val errorCode: String? = null,
        val validationKey: String? = null,
        val serverSaved: Boolean = false,
    ) : AppState

    data class AdminSetup(
        val busy: Boolean = false,
        val errorCode: String? = null,
        val validationKey: String? = null,
    ) : AppState

    data class Recovery(val code: String) : AppState

    data class Join(
        val targetRole: String,
        val busy: Boolean = false,
        val errorCode: String? = null,
        val validationKey: String? = null,
        val inviteInput: String = "",
    ) : AppState

    data class Pending(
        val memberId: String,
        val displayName: String,
        val role: String,
        val errorCode: String? = null,
    ) : AppState

    data class Ready(
        val memberId: String,
        val role: String,
        val displayName: String,
        val familyName: String,
    ) : AppState

    data object Blocked : AppState

    data class Fatal(val errorCode: String) : AppState
}

/**
 * Root flow: device auth bootstrap (D-1/D-2), mode selection (F-ONB-01),
 * admin setup + one-time recovery code (F-ONB-02..04), invite redeem and
 * pending-confirmation polling (F-FAM-03), and resume into the right mode
 * (PRODUCT §8.1).
 */
class AppViewModel(
    private val container: AppContainer,
    private val scope: CoroutineScope,
) {
    private val session = container.session
    private val _state = MutableStateFlow<AppState>(AppState.Loading)
    val state: StateFlow<AppState> = _state.asStateFlow()

    private var booting = false
    private var checkingPending = false
    private var recoveryReady: AppState.Ready? = null
    private var pendingInviteLink: String? = null

    /**
     * Invite App Link handler: pre-fills the join screen with the link. During
     * boot it is queued and applied once onboarding is reached; while already
     * signed in it is ignored because membership is managed from the family.
     */
    fun openInviteLink(raw: String) {
        val link = raw.trim()
        if (link.isEmpty() || InviteTokens.extract(link) == null) return
        when (_state.value) {
            AppState.Loading -> pendingInviteLink = link
            is AppState.Onboarding, is AppState.Join -> {
                pendingInviteLink = null
                _state.value = AppState.Join(targetRole = "", inviteInput = link)
            }
            else -> Unit
        }
    }

    private fun applyPendingInviteLink() {
        val link = pendingInviteLink ?: return
        pendingInviteLink = null
        if (InviteTokens.extract(link) != null) {
            _state.value = AppState.Join(targetRole = "", inviteInput = link)
        }
    }

    fun start() {
        if (booting) return
        booting = true
        scope.launch {
            try {
                _state.value = AppState.Loading
                container.auth.ensureSession()
                val memberId = session.memberId
                if (memberId == null) {
                    _state.value = onboardingState()
                    applyPendingInviteLink()
                    return@launch
                }
                val view = container.family.getFamily()
                val me = FamilyLookup.me(view, session.deviceId) ?: FamilyLookup.member(view, memberId)
                when {
                    me == null -> {
                        session.clearPairing()
                        _state.value = onboardingState()
                    }
                    me.status == MemberStatuses.PENDING_CONFIRMATION -> {
                        _state.value = AppState.Pending(me.id, me.displayName, me.role)
                    }
                    me.status == MemberStatuses.ACTIVE -> {
                        session.memberId = me.id
                        session.memberRole = me.role
                        session.appMode = if (me.role == Roles.PROTECTED) Modes.MAA else Modes.FAMILY
                        _state.value = AppState.Ready(me.id, me.role, me.displayName, view.family.displayName)
                    }
                    else -> {
                        session.clearPairing()
                        _state.value = onboardingState()
                    }
                }
            } catch (e: ApiException) {
                handleBootException(e)
            } catch (e: Exception) {
                _state.value = AppState.Fatal("NETWORK")
            } finally {
                booting = false
            }
        }
    }

    private fun onboardingState(
        errorCode: String? = null,
        validationKey: String? = null,
        serverSaved: Boolean = false,
    ): AppState.Onboarding {
        val base = session.baseUrl
        return AppState.Onboarding(
            baseUrl = base,
            language = session.locale ?: "en",
            serverInput = base,
            errorCode = errorCode,
            validationKey = validationKey,
            serverSaved = serverSaved,
        )
    }

    private fun handleBootException(e: ApiException) {
        val code = e.code
        if (code == "DEVICE_REVOKED") {
            _state.value = AppState.Blocked
            return
        }
        if (code in RESET_CODES) {
            session.clearPairing()
            session.deviceId = null
            _state.value = onboardingState(errorCode = code)
            return
        }
        _state.value = AppState.Fatal(code.ifBlank { "NETWORK" })
    }

    // ---------------------------------------------------------------------
    // Onboarding / server / language
    // ---------------------------------------------------------------------

    fun onServerInputChange(value: String) {
        val s = _state.value as? AppState.Onboarding ?: return
        _state.value = s.copy(serverInput = value, validationKey = null, errorCode = null, serverSaved = false)
    }

    fun saveServer() {
        val s = _state.value as? AppState.Onboarding ?: return
        val normalized = Validation.baseUrl(s.serverInput)
        if (normalized == null) {
            _state.value = s.copy(validationKey = "onboarding_server_invalid", serverSaved = false)
            return
        }
        if (normalized != session.baseUrl) {
            // Device identity and memberships are scoped to a server; never
            // reuse tokens across servers.
            session.baseUrl = normalized
            session.clearPairing()
            session.deviceId = null
        }
        _state.value = s.copy(
            baseUrl = normalized,
            serverInput = normalized,
            validationKey = null,
            errorCode = null,
            serverSaved = true,
        )
    }

    fun setLanguage(tag: String) {
        val normalized = when {
            tag.startsWith("hi") -> "hi"
            tag.startsWith("kn") -> "kn"
            else -> "en"
        }
        session.locale = normalized
        container.platform.setAppLocale(normalized)
        when (val s = _state.value) {
            is AppState.Onboarding -> _state.value = s.copy(language = normalized)
            else -> Unit
        }
    }

    fun chooseAdmin() {
        _state.value = AppState.AdminSetup()
    }

    fun chooseJoin(targetRole: String) {
        _state.value = AppState.Join(targetRole = targetRole)
    }

    fun backToOnboarding() {
        _state.value = onboardingState()
    }

    // ---------------------------------------------------------------------
    // Admin setup (F-ONB-02..04)
    // ---------------------------------------------------------------------

    fun createFamily(adminName: String, familyName: String, pin: String, confirmPin: String) {
        val current = _state.value as? AppState.AdminSetup ?: return
        if (current.busy) return
        val name = Validation.displayName(adminName)
        val family = Validation.familyName(familyName)
        val validationKey = when {
            name == null -> "validation_name_required"
            family == null -> "validation_family_required"
            !Validation.pin(pin) -> "validation_pin_format"
            pin != confirmPin -> "validation_pin_mismatch"
            else -> null
        }
        if (validationKey != null) {
            _state.value = current.copy(validationKey = validationKey, errorCode = null)
            return
        }
        _state.value = current.copy(busy = true, validationKey = null, errorCode = null)
        scope.launch {
            try {
                container.auth.ensureSession()
                val locale = session.locale ?: "en"
                val result = container.family.createFamily(
                    familyName = family!!,
                    adminName = name!!,
                    adminPin = pin,
                    locale = locale,
                )
                session.appMode = Modes.FAMILY
                recoveryReady = AppState.Ready(
                    memberId = result.member.id,
                    role = result.member.role,
                    displayName = result.member.displayName,
                    familyName = result.family.displayName,
                )
                _state.value = AppState.Recovery(result.recoveryCode)
            } catch (e: ApiException) {
                _state.value = current.copy(busy = false, errorCode = e.code)
            } catch (e: Exception) {
                _state.value = current.copy(busy = false, errorCode = "NETWORK")
            }
        }
    }

    fun acknowledgeRecovery() {
        val ready = recoveryReady
        _state.value = ready ?: run {
            val memberId = session.memberId
            if (memberId != null) AppState.Ready(memberId, session.memberRole ?: Roles.ADMIN, "", "")
            else onboardingState()
        }
        recoveryReady = null
    }

    fun copyRecoveryCode() {
        val code = (_state.value as? AppState.Recovery)?.code ?: return
        container.platform.copyToClipboard("ParivaarPay", code)
    }

    // ---------------------------------------------------------------------
    // Join flow (F-FAM-01..04)
    // ---------------------------------------------------------------------

    fun onInviteInputChange(value: String) {
        val s = _state.value as? AppState.Join ?: return
        val looksLikeRecoveryCode = Regex("^[A-Z0-9]{4}(?:-[A-Z0-9]{4}){5,}$", RegexOption.IGNORE_CASE).matches(value.trim())
        _state.value = s.copy(
            inviteInput = value,
            validationKey = if (looksLikeRecoveryCode) "validation_invite_recovery_code" else null,
            errorCode = null,
        )
    }

    fun onInviteScanned(raw: String) {
        val s = _state.value as? AppState.Join ?: return
        val token = InviteTokens.extract(raw)
        if (token == null) {
            _state.value = s.copy(validationKey = "validation_invite_invalid", errorCode = null)
        } else {
            _state.value = s.copy(inviteInput = token, validationKey = null, errorCode = null)
        }
    }

    fun scanInvite() {
        container.platform.launchQrScanner { raw ->
            if (raw != null) scope.launch { onInviteScanned(raw) }
        }
    }

    fun joinWithInvite(displayName: String) {
        val current = _state.value as? AppState.Join ?: return
        if (current.busy) return
        val token = InviteTokens.extract(current.inviteInput)
        val name = Validation.displayName(displayName)
        val validationKey = when {
            token == null -> "validation_invite_invalid"
            name == null -> "validation_display_name_required"
            else -> null
        }
        if (validationKey != null) {
            _state.value = current.copy(validationKey = validationKey, errorCode = null)
            return
        }
        _state.value = current.copy(busy = true, validationKey = null, errorCode = null)
        scope.launch {
            try {
                container.auth.ensureSession()
                val locale = session.locale ?: "en"
                val result = container.family.redeemInvite(token!!, name!!, locale)
                session.appMode = if (result.member.role == Roles.PROTECTED) Modes.MAA else Modes.FAMILY
                _state.value = AppState.Pending(result.member.id, result.member.displayName, result.member.role)
            } catch (e: ApiException) {
                if (e.code == "DEVICE_REVOKED") {
                    _state.value = AppState.Blocked
                } else {
                    _state.value = current.copy(busy = false, errorCode = e.code)
                }
            } catch (e: Exception) {
                _state.value = current.copy(busy = false, errorCode = "NETWORK")
            }
        }
    }

    /**
     * Called by the pending screen poller. Marks the member active as soon as
     * the admin confirms (F-FAM-03); network errors keep polling.
     */
    fun checkPending() {
        val current = _state.value as? AppState.Pending ?: return
        if (checkingPending) return
        checkingPending = true
        scope.launch {
            try {
                val view = container.family.getFamily()
                val me = FamilyLookup.me(view, session.deviceId) ?: FamilyLookup.member(view, current.memberId)
                when {
                    me == null || me.status == MemberStatuses.REMOVED -> {
                        session.clearPairing()
                        _state.value = onboardingState()
                    }
                    me.status == MemberStatuses.ACTIVE -> {
                        session.memberId = me.id
                        session.memberRole = me.role
                        _state.value = AppState.Ready(me.id, me.role, me.displayName, view.family.displayName)
                    }
                    else -> {
                        if (me.displayName != current.displayName || me.role != current.role) {
                            _state.value = current.copy(displayName = me.displayName, role = me.role, errorCode = null)
                        }
                    }
                }
            } catch (e: ApiException) {
                when {
                    e.code == "DEVICE_REVOKED" -> _state.value = AppState.Blocked
                    e.code in RESET_CODES -> {
                        session.clearPairing()
                        _state.value = onboardingState(errorCode = e.code)
                    }
                    else -> Unit // keep polling on transient errors
                }
            } catch (e: Exception) {
                Unit
            } finally {
                checkingPending = false
            }
        }
    }

    fun retryBoot() {
        start()
    }

    companion object {
        private val RESET_CODES = setOf(
            "UNAUTHENTICATED",
            "TOKEN_REUSED",
            "TOKEN_STALE",
            "INVALID_SIGNATURE",
            "CHALLENGE_INVALID",
            "DEVICE_NOT_FOUND",
            "NOT_FOUND",
            "MEMBER_NOT_FOUND",
            "FORBIDDEN",
        )
    }
}
