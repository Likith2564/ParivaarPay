package com.parivaarpay.shared.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// ---------------------------------------------------------------------------
// Error shape (application/problem+json)
// ---------------------------------------------------------------------------

@Serializable
data class Problem(
    val type: String = "about:blank",
    val title: String = "",
    val status: Int = 0,
    val code: String = "INTERNAL",
    val detail: String = "",
    val errors: List<FieldError>? = null,
    val retryAfterSeconds: Int? = null,
    val lockHolderDisplayName: String? = null,
)

@Serializable
data class FieldError(val field: String, val message: String)

class ApiException(val problem: Problem) : Exception(problem.code) {
    val code: String get() = problem.code
}

// ---------------------------------------------------------------------------
// Auth / devices (D-1, D-2)
// ---------------------------------------------------------------------------

@Serializable
data class RegisterDeviceRequest(
    val publicKey: String,
    val platform: String = "android",
    val model: String? = null,
    val osVersion: String? = null,
    val appVersion: String? = null,
    val locale: String? = null,
)

@Serializable
data class DeviceRegistration(val deviceId: String)

@Serializable
data class ChallengeRequest(val deviceId: String)

@Serializable
data class ChallengeResponse(val nonce: String, val expiresAt: String)

@Serializable
data class TokenRequest(val deviceId: String, val nonce: String, val signature: String)

@Serializable
data class TokenPair(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Int,
    val tokenType: String = "Bearer",
)

@Serializable
data class RefreshRequest(val refreshToken: String)

// ---------------------------------------------------------------------------
// Family / members / invites (D-14, D-15, D-16)
// ---------------------------------------------------------------------------

@Serializable
data class CreateFamilyRequest(
    val displayName: String,
    val adminName: String,
    val adminPin: String,
    val locale: String = "en",
)

@Serializable
data class Family(
    val id: String,
    val displayName: String,
    val familyVersion: Int,
    val createdAt: String,
)

@Serializable
data class Rules(
    val maxAmountPaise: Long,
    val cosignThresholdPaise: Long? = null,
    val codeWordHint: String? = null,
    val updatedAt: String,
)

@Serializable
data class Member(
    val id: String,
    val familyId: String,
    val deviceId: String,
    val role: String,
    val status: String,
    val displayName: String,
    val locale: String,
    val createdAt: String,
    val phone: String = "",
)

@Serializable
data class PendingTransferView(
    val id: String? = null,
    val fromMemberId: String? = null,
    val toMemberId: String? = null,
    val applyAt: String? = null,
    val createdAt: String? = null,
)

@Serializable
data class PendingRecoveryView(
    val id: String? = null,
    val newDeviceId: String? = null,
    val applyAt: String? = null,
)

@Serializable
data class FamilyView(
    val family: Family,
    val rules: Rules,
    val members: List<Member> = emptyList(),
    val pendingTransfer: PendingTransferView? = null,
    val pendingRecovery: PendingRecoveryView? = null,
)

@Serializable
data class CreateFamilyResult(
    val family: Family,
    val member: Member,
    val recoveryCode: String,
    val accessToken: String,
    val expiresIn: Int,
)

@Serializable
data class CreateInviteRequest(val role: String)

@Serializable
data class InviteResult(
    val inviteId: String,
    val role: String,
    val token: String,
    val url: String,
    val expiresAt: String,
)

@Serializable
data class RedeemInviteRequest(
    val displayName: String,
    val locale: String = "en",
)

@Serializable
data class RedeemResult(
    val member: Member,
    val accessToken: String,
    val expiresIn: Int,
)

@Serializable
data class UpdateMemberRequest(
    val displayName: String? = null,
    val locale: String? = null,
    val phone: String? = null,
)

@Serializable
data class UpdateRulesRequest(
    val maxAmountPaise: Long? = null,
    val cosignThresholdPaise: Long? = null,
    val codeWordHint: String? = null,
)

@Serializable
data class VerifyAdminPinRequest(val pin: String)

@Serializable
data class UnlockResult(val unlockToken: String, val expiresIn: Int)

// ---------------------------------------------------------------------------
// Shops (D-17)
// ---------------------------------------------------------------------------

@Serializable
data class Shop(
    val id: String,
    val familyId: String,
    val forMemberId: String,
    val vpa: String,
    val payeeName: String? = null,
    val localLabel: String? = null,
    val isMerchant: Boolean? = null,
    val createdAt: String,
)

@Serializable
data class ShopList(val shops: List<Shop> = emptyList())

@Serializable
data class CreateShopRequest(
    val forMemberId: String,
    val vpa: String,
    val payeeName: String? = null,
    val localLabel: String? = null,
    val isMerchant: Boolean? = null,
)

@Serializable
data class UpdateShopRequest(
    val vpa: String? = null,
    val payeeName: String? = null,
    val localLabel: String? = null,
    val isMerchant: Boolean? = null,
)

// ---------------------------------------------------------------------------
// Safety alerts & fraud reports (F-SAFE, F-FRAUD, PRODUCT §5.7)
// ---------------------------------------------------------------------------

@Serializable
data class CreateSafetyEventRequest(
    val kind: String,
    val context: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class SafetyEvent(
    val id: String,
    val familyId: String,
    val memberId: String,
    val kind: String,
    val context: JsonObject? = null,
    val acknowledgedAt: String? = null,
    val acknowledgedBy: String? = null,
    val createdAt: String,
)

@Serializable
data class SafetyEventList(
    val events: List<SafetyEvent> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class CreateFraudReportRequest(
    val requestId: String? = null,
    val details: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class FraudReport(
    val id: String,
    val familyId: String,
    val requestId: String? = null,
    val reportedBy: String,
    val details: JsonObject? = null,
    val createdAt: String,
)

@Serializable
data class FraudReportList(
    val reports: List<FraudReport> = emptyList(),
    val nextCursor: String? = null,
)

// ---------------------------------------------------------------------------
// Safety snapshot + payment requests (D-7, D-8, D-9)
// ---------------------------------------------------------------------------

@Serializable
data class CallContext(
    val active: Boolean = false,
    val channel: String = "NONE",
    val callerKnown: Boolean = false,
    val callerCountry: String = "",
    val callerIsVerifiedSeries: Boolean = false,
    val durationSec: Int = 0,
    val maskedNumber: String? = null,
)

@Serializable
data class RecentAppsContext(
    val screenShareAppInLast10Min: Boolean = false,
    val paymentAppInLast2Min: Boolean = false,
)

@Serializable
data class PermissionsContext(
    val callScreening: Boolean = false,
    val usageAccess: Boolean = false,
    val notificationAccess: Boolean = false,
)

@Serializable
data class SafetySnapshot(
    val snapshotVersion: Int = 1,
    val capturedAt: String,
    val call: CallContext = CallContext(),
    val recentApps: RecentAppsContext = RecentAppsContext(),
    val qrSource: String,
    val deviceLocalHour: Int,
    val permissions: PermissionsContext = PermissionsContext(),
)

@Serializable
data class CreateRequestRequest(
    val payeeVpa: String,
    val payeeName: String? = null,
    val payeeMcc: String? = null,
    val isMerchant: Boolean,
    val shopId: String? = null,
    val amountPaise: Long,
    val qrSource: String,
    val snapshot: SafetySnapshot,
)

@Serializable
data class RiskReason(
    val code: String,
    val points: Int,
    val params: JsonObject? = null,
)

@Serializable
data class PaymentRequest(
    val id: String,
    val shortId: String,
    val familyId: String,
    val requesterId: String,
    val payeeVpa: String,
    val payeeName: String? = null,
    val payeeMcc: String? = null,
    val isMerchant: Boolean,
    val shopId: String? = null,
    val amountPaise: Long,
    val qrSource: String,
    val context: SafetySnapshot? = null,
    val contextCapturedAt: String? = null,
    val status: String,
    val version: Int,
    val riskScore: Int = 0,
    val riskLevel: String = "GREEN",
    val riskReasons: List<RiskReason> = emptyList(),
    val riskEngineVersion: String = "risk-v1",
    val gated: Boolean = false,
    val limitedChecks: List<String> = emptyList(),
    val cosignRequired: Boolean = false,
    val cosignedBy: String? = null,
    val lockHolderId: String? = null,
    val lockHolderDisplayName: String? = null,
    val lockedAt: String? = null,
    val lockExpiresAt: String? = null,
    val launchedAt: String? = null,
    val decidedBy: String? = null,
    val declineReasonCode: String? = null,
    val declineNote: String? = null,
    val upiTxnRef: String? = null,
    val upiRawResponse: String? = null,
    val createdAt: String,
    val expiresAt: String,
    val updatedAt: String,
) {
    val statusEnum: com.parivaarpay.shared.domain.RequestStatus?
        get() = com.parivaarpay.shared.domain.RequestStatus.from(status)
}

@Serializable
data class PaymentRequestList(
    val requests: List<PaymentRequest> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class DeclineRequest(
    val reasonCode: String,
    val note: String? = null,
)

@Serializable
data class ResultRequest(
    val status: String,
    val txnRef: String? = null,
    val rawResponse: String? = null,
)

@Serializable
data class ConfirmRequest(
    val wentThrough: Boolean,
    val txnRef: String? = null,
)

// ---------------------------------------------------------------------------
// Real-time WebSocket + FCM push (M3, PRODUCT §8.6, D-13)
// ---------------------------------------------------------------------------

@Serializable
data class WsTicket(
    val ticket: String,
    val expiresAt: String,
)

@Serializable
data class PushTokenRequest(val pushToken: String)
