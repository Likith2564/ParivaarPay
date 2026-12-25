package com.parivaarpay.composeapp.i18n

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.*
import com.parivaarpay.composeapp.theme.BorderSubtle
import com.parivaarpay.composeapp.theme.InfoBlueBg
import com.parivaarpay.composeapp.theme.InfoBlueBorder
import com.parivaarpay.composeapp.theme.InfoBlueText
import com.parivaarpay.composeapp.theme.RiskGreenBg
import com.parivaarpay.composeapp.theme.RiskGreenBorder
import com.parivaarpay.composeapp.theme.RiskGreenText
import com.parivaarpay.composeapp.theme.RiskRedBg
import com.parivaarpay.composeapp.theme.RiskRedBorder
import com.parivaarpay.composeapp.theme.RiskRedText
import com.parivaarpay.composeapp.theme.RiskYellowBg
import com.parivaarpay.composeapp.theme.RiskYellowBorder
import com.parivaarpay.composeapp.theme.RiskYellowText
import com.parivaarpay.composeapp.theme.SurfaceSubtle
import com.parivaarpay.composeapp.theme.TextSecondary
import com.parivaarpay.shared.domain.DeclineCodes
import com.parivaarpay.shared.domain.MemberStatuses
import com.parivaarpay.shared.domain.RequestStatuses
import com.parivaarpay.shared.domain.RiskCodes
import com.parivaarpay.shared.domain.RiskLevels
import com.parivaarpay.shared.domain.Roles
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.jetbrains.compose.resources.stringResource

/**
 * Maps stable machine codes (errors, risk reasons, statuses, decline reasons)
 * to localized Compose resources. The server never sends user-facing sentences
 * for these (PRODUCT §8.7).
 */

@Composable
fun validationText(key: String?): String? = when (key) {
    null -> null
    "validation_name_required" -> stringResource(Res.string.validation_name_required)
    "validation_phone_invalid" -> stringResource(Res.string.validation_phone_invalid)
    "validation_family_required" -> stringResource(Res.string.validation_family_required)
    "validation_pin_format" -> stringResource(Res.string.validation_pin_format)
    "validation_pin_mismatch" -> stringResource(Res.string.validation_pin_mismatch)
    "validation_invite_recovery_code" -> stringResource(Res.string.validation_invite_recovery_code)
    "validation_display_name_required" -> stringResource(Res.string.validation_display_name_required)
    "rules_max_invalid" -> stringResource(Res.string.validation_rules_max_invalid)
    "rules_cosign_invalid" -> stringResource(Res.string.validation_rules_cosign_invalid)
    "rules_hint_too_long" -> stringResource(Res.string.validation_rules_hint_too_long)
    "shop_invalid_vpa" -> stringResource(Res.string.validation_shop_invalid_vpa)
    "onboarding_server_invalid" -> stringResource(Res.string.onboarding_server_invalid)
    else -> stringResource(Res.string.error_generic)
}

@Composable
fun errorText(code: String?): String = when (code) {
    null -> ""
    "NETWORK" -> stringResource(Res.string.error_network)
    "VALIDATION_FAILED" -> stringResource(Res.string.error_validation_failed)
    "UNAUTHENTICATED" -> stringResource(Res.string.error_unauthenticated)
    "TOKEN_EXPIRED" -> stringResource(Res.string.error_token_expired)
    "TOKEN_STALE" -> stringResource(Res.string.error_token_stale)
    "TOKEN_REUSED" -> stringResource(Res.string.error_token_reused)
    "CHALLENGE_INVALID" -> stringResource(Res.string.error_challenge_invalid)
    "INVALID_SIGNATURE" -> stringResource(Res.string.error_invalid_signature)
    "INVALID_PIN" -> stringResource(Res.string.error_invalid_pin)
    "INVALID_UNLOCK_TOKEN" -> stringResource(Res.string.error_invalid_unlock_token)
    "INVALID_RECOVERY_CODE" -> stringResource(Res.string.error_invalid_recovery_code)
    "RECOVERY_INVALID" -> stringResource(Res.string.error_recovery_invalid)
    "RECOVERY_NOT_FOUND" -> stringResource(Res.string.error_recovery_not_found)
    "RECOVERY_PENDING" -> stringResource(Res.string.error_recovery_pending)
    "RECOVERY_UNAVAILABLE" -> stringResource(Res.string.error_recovery_unavailable)
    "FORBIDDEN" -> stringResource(Res.string.error_forbidden)
    "DEVICE_REVOKED" -> stringResource(Res.string.error_device_revoked)
    "DEVICE_NOT_FOUND" -> stringResource(Res.string.error_device_not_found)
    "NOT_FOUND" -> stringResource(Res.string.error_not_found)
    "MEMBER_NOT_FOUND" -> stringResource(Res.string.error_member_not_found)
    "SHOP_NOT_FOUND" -> stringResource(Res.string.error_shop_not_found)
    "INVITE_INVALID" -> stringResource(Res.string.error_invite_invalid)
    "INVITE_EXPIRED" -> stringResource(Res.string.error_invite_expired)
    "INVITE_ALREADY_REDEEMED" -> stringResource(Res.string.error_invite_already_redeemed)
    "ALREADY_IN_FAMILY" -> stringResource(Res.string.error_already_in_family)
    "MEMBER_LIMIT_REACHED" -> stringResource(Res.string.error_member_limit_reached)
    "INVITE_LIMIT_REACHED" -> stringResource(Res.string.error_invite_limit_reached)
    "LAST_ADMIN" -> stringResource(Res.string.error_last_admin)
    "TRANSFER_PENDING" -> stringResource(Res.string.error_transfer_pending)
    "TARGET_NOT_ELIGIBLE" -> stringResource(Res.string.error_target_not_eligible)
    "NO_PENDING_TRANSFER" -> stringResource(Res.string.error_no_pending_transfer)
    "ALREADY_COSIGNED" -> stringResource(Res.string.error_already_cosigned)
    "COSIGN_REQUIRED" -> stringResource(Res.string.error_cosign_required)
    "COSIGN_NOT_REQUIRED" -> stringResource(Res.string.error_cosign_not_required)
    "LOCK_HELD" -> stringResource(Res.string.error_lock_held)
    "LOCK_EXPIRED" -> stringResource(Res.string.error_lock_expired)
    "ALREADY_APPROVING" -> stringResource(Res.string.error_already_approving)
    "INVALID_TRANSITION" -> stringResource(Res.string.error_invalid_transition)
    "SNAPSHOT_STALE" -> stringResource(Res.string.error_snapshot_stale)
    "SHOP_EXISTS" -> stringResource(Res.string.error_shop_exists)
    "IDEMPOTENCY_KEY_REQUIRED" -> stringResource(Res.string.error_idempotency_key_required)
    "IDEMPOTENCY_KEY_REUSED" -> stringResource(Res.string.error_idempotency_key_reused)
    "IDEMPOTENCY_IN_PROGRESS" -> stringResource(Res.string.error_idempotency_in_progress)
    "ADMIN_PIN_LOCKED" -> stringResource(Res.string.error_admin_pin_locked)
    "RATE_LIMITED" -> stringResource(Res.string.error_rate_limited)
    "METHOD_NOT_ALLOWED" -> stringResource(Res.string.error_method_not_allowed)
    "NOT_READY" -> stringResource(Res.string.error_not_ready)
    "INTERNAL" -> stringResource(Res.string.error_internal)
    else -> stringResource(Res.string.error_generic)
}

@Composable
fun declineReasonText(code: String): String = when (code) {
    DeclineCodes.SUSPICIOUS -> stringResource(Res.string.decline_SUSPICIOUS)
    DeclineCodes.WRONG_AMOUNT -> stringResource(Res.string.decline_WRONG_AMOUNT)
    DeclineCodes.NOT_RECOGNISED -> stringResource(Res.string.decline_NOT_RECOGNISED)
    DeclineCodes.DUPLICATE -> stringResource(Res.string.decline_DUPLICATE)
    else -> stringResource(Res.string.decline_OTHER)
}

@Composable
fun statusText(status: String): String = when (status) {
    RequestStatuses.PENDING -> stringResource(Res.string.status_pending)
    RequestStatuses.APPROVING -> stringResource(Res.string.status_approving)
    RequestStatuses.PAID -> stringResource(Res.string.status_paid)
    RequestStatuses.FAILED -> stringResource(Res.string.status_failed)
    RequestStatuses.UNCONFIRMED -> stringResource(Res.string.status_unconfirmed)
    RequestStatuses.DECLINED -> stringResource(Res.string.status_declined)
    RequestStatuses.EXPIRED -> stringResource(Res.string.status_expired)
    RequestStatuses.CANCELLED -> stringResource(Res.string.status_cancelled)
    else -> status
}

@Composable
fun riskLevelText(level: String): String = when (level) {
    RiskLevels.GREEN -> stringResource(Res.string.risk_level_green)
    RiskLevels.YELLOW -> stringResource(Res.string.risk_level_yellow)
    RiskLevels.RED -> stringResource(Res.string.risk_level_red)
    else -> stringResource(Res.string.risk_level_green)
}

data class RiskPalette(val background: Color, val border: Color, val foreground: Color)

fun riskPalette(level: String): RiskPalette = when (level) {
    RiskLevels.RED -> RiskPalette(RiskRedBg, RiskRedBorder, RiskRedText)
    RiskLevels.YELLOW -> RiskPalette(RiskYellowBg, RiskYellowBorder, RiskYellowText)
    else -> RiskPalette(RiskGreenBg, RiskGreenBorder, RiskGreenText)
}

/** Pairing for request statuses (always shown with icon + label, never color alone). */
fun statusPalette(status: String): RiskPalette = when (status) {
    RequestStatuses.PAID -> RiskPalette(RiskGreenBg, RiskGreenBorder, RiskGreenText)
    RequestStatuses.FAILED, RequestStatuses.DECLINED -> RiskPalette(RiskRedBg, RiskRedBorder, RiskRedText)
    RequestStatuses.UNCONFIRMED -> RiskPalette(RiskYellowBg, RiskYellowBorder, RiskYellowText)
    RequestStatuses.PENDING, RequestStatuses.APPROVING -> RiskPalette(InfoBlueBg, InfoBlueBorder, InfoBlueText)
    else -> RiskPalette(SurfaceSubtle, BorderSubtle, TextSecondary)
}

@Composable
fun roleLabel(role: String): String = when (role) {
    Roles.ADMIN -> stringResource(Res.string.role_admin_label)
    Roles.APPROVER -> stringResource(Res.string.role_approver_label)
    Roles.PROTECTED -> stringResource(Res.string.role_protected_label)
    else -> role
}

/** Role label used in the family member list: the protected elder is "Parent", not "Maa" again. */
@Composable
fun memberRoleLabel(role: String): String = when (role) {
    Roles.PROTECTED -> stringResource(Res.string.role_parent_label)
    else -> roleLabel(role)
}

@Composable
fun memberStatusLabel(status: String): String = when (status) {
    MemberStatuses.PENDING_CONFIRMATION -> stringResource(Res.string.member_pending_chip)
    else -> stringResource(Res.string.role_admin_label).let { "" }.ifEmpty { status }
}

private fun JsonObject.intParam(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.strParam(key: String): String? =
    (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }

@Composable
fun reasonText(code: String, params: JsonObject?): String = when (code) {
    RiskCodes.UNKNOWN_CALL -> stringResource(Res.string.reason_UNKNOWN_CALL)
    RiskCodes.WHATSAPP_UNKNOWN_CALL -> stringResource(Res.string.reason_WHATSAPP_UNKNOWN_CALL)
    RiskCodes.UNKNOWN_CALL_LONG -> stringResource(
        Res.string.reason_UNKNOWN_CALL_LONG,
        params?.intParam("minutes") ?: 0,
    )
    RiskCodes.INTERNATIONAL_CALL -> stringResource(
        Res.string.reason_INTERNATIONAL_CALL,
        params?.strParam("country") ?: "",
    )
    RiskCodes.SCREEN_SHARE_APP -> stringResource(Res.string.reason_SCREEN_SHARE_APP)
    RiskCodes.PERSON_NOT_SHOP -> stringResource(Res.string.reason_PERSON_NOT_SHOP)
    RiskCodes.NEW_PAYEE -> stringResource(Res.string.reason_NEW_PAYEE)
    RiskCodes.AMOUNT_UNUSUAL -> stringResource(
        Res.string.reason_AMOUNT_UNUSUAL,
        params?.strParam("multiple") ?: params?.strParam("ratio") ?: "",
    )
    RiskCodes.LARGE_AMOUNT -> stringResource(Res.string.reason_LARGE_AMOUNT)
    RiskCodes.NIGHT_TIME -> stringResource(
        Res.string.reason_NIGHT_TIME,
        params?.intParam("hour") ?: 0,
    )
    RiskCodes.QR_FROM_IMAGE -> stringResource(Res.string.reason_QR_FROM_IMAGE)
    RiskCodes.VERIFIED_INSTITUTION_CALL -> stringResource(Res.string.reason_VERIFIED_INSTITUTION_CALL)
    RiskCodes.SAVED_SHOP -> stringResource(Res.string.reason_SAVED_SHOP)
    else -> stringResource(Res.string.reason_unknown)
}

@Composable
fun safetyKindText(kind: String): String = when (kind) {
    "PAYMENT_APP_DURING_RISKY_CALL" -> stringResource(Res.string.safety_kind_PAYMENT_APP_DURING_RISKY_CALL)
    "SCREEN_SHARE_DETECTED" -> stringResource(Res.string.safety_kind_SCREEN_SHARE_DETECTED)
    "UNKNOWN_CALL_LONG" -> stringResource(Res.string.safety_kind_UNKNOWN_CALL_LONG)
    else -> stringResource(Res.string.safety_kind_OTHER)
}

/** Extra context attached to a safety signal (call length or app label), if any. */
@Composable
fun safetyDetailText(context: JsonObject?): String? {
    if (context == null) return null
    val minutes = context.intParam("callMinutes")
    if (minutes != null && minutes > 0) return stringResource(Res.string.safety_event_detail_call, minutes)
    val app = context.strParam("app") ?: context.strParam("appLabel") ?: context.strParam("upiApp")
    if (!app.isNullOrBlank()) return stringResource(Res.string.safety_event_detail_app, app)
    return null
}

@Composable
fun durationText(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hours = (safe / 3600L).toInt()
    val mins = ((safe % 3600L) / 60L).toInt()
    val secs = (safe % 60L).toInt()
    return if (hours > 0) {
        stringResource(Res.string.duration_hm, hours, mins)
    } else {
        stringResource(Res.string.duration_ms, mins, secs)
    }
}
