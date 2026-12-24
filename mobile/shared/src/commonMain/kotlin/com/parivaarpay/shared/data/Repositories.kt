package com.parivaarpay.shared.data

import com.parivaarpay.shared.domain.MemberStatuses
import com.parivaarpay.shared.domain.Roles
import kotlinx.serialization.json.JsonObject

class AuthRepository(
    private val api: ApiClient,
    private val signer: DeviceSigner,
    private val session: SessionStore,
    private val deviceInfo: () -> DeviceInfo,
) {
    /**
     * Ensures this device has a registered identity and a device auth token
     * pair. Safe to call repeatedly; reuses the persisted Keystore key and
     * device id. Requires no membership.
     */
    suspend fun ensureSession() {
        if (session.deviceId == null) {
            val info = deviceInfo()
            val reg = api.registerDevice(
                RegisterDeviceRequest(
                    publicKey = signer.publicKeyBase64(),
                    platform = "android",
                    model = info.model.take(100),
                    osVersion = info.osVersion.take(100),
                    appVersion = info.appVersion.take(100),
                    locale = session.locale ?: info.locale,
                ),
            )
            session.deviceId = reg.deviceId
        }
        if (session.refreshToken == null) {
            signInWithChallenge()
        }
    }

    /** Fresh challenge -> signature -> token pair (also rotates on stale state). */
    suspend fun signInWithChallenge(): TokenPair {
        val deviceId = session.deviceId ?: throw ApiException(Problem(code = "UNAUTHENTICATED", detail = "Device not registered"))
        val challenge = api.challenge(deviceId)
        val signature = signer.signChallengeBase64("${challenge.nonce}.$deviceId")
        val pair = api.exchangeToken(TokenRequest(deviceId = deviceId, nonce = challenge.nonce, signature = signature))
        session.saveTokens(pair.accessToken, pair.refreshToken)
        return pair
    }
}

class FamilyRepository(
    private val api: ApiClient,
    private val session: SessionStore,
) {
    suspend fun createFamily(
        familyName: String,
        adminName: String,
        adminPin: String,
        locale: String,
    ): CreateFamilyResult {
        val res = api.createFamily(
            CreateFamilyRequest(
                displayName = familyName.trim(),
                adminName = adminName.trim(),
                adminPin = adminPin,
                locale = locale,
            ),
        )
        session.saveAccessToken(res.accessToken)
        session.memberId = res.member.id
        session.memberRole = res.member.role
        return res
    }

    suspend fun redeemInvite(token: String, displayName: String, locale: String): RedeemResult {
        val res = api.redeemInvite(token, RedeemInviteRequest(displayName = displayName.trim(), locale = locale))
        session.saveAccessToken(res.accessToken)
        session.memberId = res.member.id
        session.memberRole = res.member.role
        return res
    }

    suspend fun getFamily(): FamilyView = api.getFamily()

    suspend fun createInvite(role: String): InviteResult = api.createInvite(role)

    suspend fun confirmMember(id: String): Member = api.confirmMember(id)

    suspend fun updateMember(id: String, displayName: String? = null, locale: String? = null, phone: String? = null): Member =
        api.updateMember(id, UpdateMemberRequest(displayName = displayName, locale = locale, phone = phone))

    suspend fun verifyAdminPin(memberId: String, pin: String): UnlockResult = api.verifyAdminPin(memberId, pin)

    suspend fun updateRules(req: UpdateRulesRequest): Rules = api.updateRules(req)

    suspend fun listShops(forMemberId: String? = null): List<Shop> = api.listShops(forMemberId)

    suspend fun createShop(req: CreateShopRequest): Shop = api.createShop(req)

    suspend fun updateShop(id: String, req: UpdateShopRequest): Shop = api.updateShop(id, req)

    suspend fun deleteShop(id: String) = api.deleteShop(id)

    suspend fun removeMember(id: String) = api.removeMember(id)

    suspend fun listSafetyEvents(limit: Int? = null, cursor: String? = null): SafetyEventList =
        api.listSafetyEvents(limit, cursor)

    suspend fun ackSafetyEvent(id: String): SafetyEvent = api.ackSafetyEvent(id)

    suspend fun createSafetyEvent(kind: String, context: JsonObject = JsonObject(emptyMap())): SafetyEvent =
        api.createSafetyEvent(CreateSafetyEventRequest(kind, context))

    suspend fun listFraudReports(limit: Int? = null, cursor: String? = null): FraudReportList =
        api.listFraudReports(limit, cursor)

    suspend fun createFraudReport(requestId: String?, details: JsonObject) =
        api.createFraudReport(CreateFraudReportRequest(requestId, details))
}

class RequestRepository(private val api: ApiClient) {
    suspend fun createRequest(req: CreateRequestRequest, idempotencyKey: String): PaymentRequest =
        api.createRequest(req, idempotencyKey)

    suspend fun listRequests(
        status: String? = null,
        requesterId: String? = null,
        cursor: String? = null,
        limit: Int? = null,
    ): PaymentRequestList = api.listRequests(status, requesterId, cursor, limit)

    suspend fun getRequest(id: String): PaymentRequest = api.getRequest(id)

    suspend fun cancelRequest(id: String): PaymentRequest = api.cancelRequest(id)

    suspend fun declineRequest(id: String, reasonCode: String, note: String?): PaymentRequest =
        api.declineRequest(id, DeclineRequest(reasonCode, note?.trim()?.takeIf { it.isNotEmpty() }))

    suspend fun claimRequest(id: String): PaymentRequest = api.claimRequest(id)

    suspend fun cosignRequest(id: String): PaymentRequest = api.cosignRequest(id)

    suspend fun launchRequest(id: String): PaymentRequest = api.launchRequest(id)

    suspend fun submitResult(id: String, status: String, txnRef: String?, rawResponse: String?): PaymentRequest =
        api.submitResult(id, ResultRequest(status = status, txnRef = txnRef, rawResponse = rawResponse))

    suspend fun confirmRequest(id: String, wentThrough: Boolean, txnRef: String? = null): PaymentRequest =
        api.confirmRequest(id, ConfirmRequest(wentThrough = wentThrough, txnRef = txnRef))

    suspend fun releaseRequest(id: String): PaymentRequest = api.releaseRequest(id)
}

class PushRepository(private val api: ApiClient) {
    suspend fun registerToken(pushToken: String) {
        api.setPushToken(pushToken)
    }
}

/** Pure helpers shared by view models. */
object FamilyLookup {
    fun me(view: FamilyView?, deviceId: String?): Member? =
        view?.members?.firstOrNull { it.deviceId == deviceId }

    fun member(view: FamilyView?, id: String?): Member? =
        view?.members?.firstOrNull { it.id == id }

    fun admin(view: FamilyView?): Member? =
        view?.members?.firstOrNull { it.role == Roles.ADMIN && it.status == MemberStatuses.ACTIVE }
            ?: view?.members?.firstOrNull { it.role == Roles.ADMIN }

    fun approvedApproverNames(view: FamilyView?): List<String> =
        view?.members?.filter { Roles.isApprover(it.role) && it.status == MemberStatuses.ACTIVE }?.map { it.displayName }.orEmpty()
}

data class AppContainer(
    val session: SessionStore,
    val platform: PlatformServices,
    val api: ApiClient,
    val auth: AuthRepository,
    val family: FamilyRepository,
    val requests: RequestRepository,
    val realtime: RealtimeChannel,
    val outbox: RequestOutbox,
    val push: PushRepository,
)
