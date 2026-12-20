package com.parivaarpay.shared.data

import kotlin.random.Random

data class DeviceInfo(
    val model: String,
    val osVersion: String,
    val appVersion: String,
    val locale: String,
)

/** Platform-held EC P-256 keypair (Android Keystore, non-exportable). */
interface DeviceSigner {
    /** Base64 DER SPKI (or 65-byte raw point) of the device public key. */
    fun publicKeyBase64(): String

    /** Base64 ASN.1 DER SHA256withECDSA signature over the challenge message. */
    fun signChallengeBase64(message: String): String
}

/**
 * Persistent local session/settings. Android implementation backs this with
 * EncryptedSharedPreferences + a Keystore-wrapped key (PRODUCT §8.8).
 */
interface SessionStore {
    var baseUrl: String
    var deviceId: String?
    var accessToken: String?
    var refreshToken: String?
    var memberId: String?
    var memberRole: String?
    var appMode: String? // UNSET/FAMILY/MAA
    var locale: String?

    fun saveTokens(accessToken: String, refreshToken: String) {
        this.accessToken = accessToken
        this.refreshToken = refreshToken
    }

    fun saveAccessToken(accessToken: String) {
        this.accessToken = accessToken
    }

    fun clearTokens() {
        accessToken = null
        refreshToken = null
    }

    fun clearMember() {
        memberId = null
        memberRole = null
    }

    fun clearPairing() {
        clearTokens()
        clearMember()
    }
}

class InMemorySessionStore(
    override var baseUrl: String = "http://localhost:8080",
) : SessionStore {
    override var deviceId: String? = null
    override var accessToken: String? = null
    override var refreshToken: String? = null
    override var memberId: String? = null
    override var memberRole: String? = null
    override var appMode: String? = null
    override var locale: String? = null
}

object Modes {
    const val UNSET = "UNSET"
    const val FAMILY = "FAMILY"
    const val MAA = "MAA"
}

sealed interface UpiLaunchResult {
    /** UPI app returned; [rawResponse] is the (unparsed) response extra. */
    data class Returned(val rawResponse: String?) : UpiLaunchResult

    /** User backed out before any UPI app returned a result. */
    data object Cancelled : UpiLaunchResult

    /** No installed app handles `upi://pay`. */
    data object NoUpiApp : UpiLaunchResult

    data class Error(val code: String) : UpiLaunchResult
}

/**
 * Android-only capabilities used by Compose screens. Kept as a narrow
 * interface so `shared` and `composeApp` stay free of platform imports.
 */
interface PlatformServices {
    fun deviceInfo(): DeviceInfo
    fun captureSafetySnapshot(qrSource: String): SafetySnapshot
    fun launchQrScanner(onResult: (String?) -> Unit)
    fun launchUpiPayment(upiUri: String, onResult: (UpiLaunchResult) -> Unit)
    fun hasUpiApp(): Boolean
    fun speak(text: String, localeTag: String)
    fun dialByName(name: String?)
    fun copyToClipboard(label: String, text: String)
    fun shareText(text: String)
    fun setSecureScreen(enabled: Boolean)
    fun setAppLocale(languageTag: String)
    fun formatTime(isoTimestamp: String): String
    fun nowMillis(): Long

    /** Today's localized weekday + date for the Maa home greeting. */
    fun todayLabel(): String = ""

    /** Android uploads the FCM registration token when signed in; no-op elsewhere. */
    fun syncPushToken() {}

    /** Android asks for POST_NOTIFICATIONS when a signed-in member is ready. */
    fun ensureNotificationPermission() {}
}

/** Small RFC 4122 v4 UUID helper (common Kotlin, no java.util.UUID). */
fun randomUuid(): String {
    val bytes = Random.Default.nextBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
    val hex = "0123456789abcdef"
    val sb = StringBuilder(36)
    for (i in bytes.indices) {
        if (i == 4 || i == 6 || i == 8 || i == 10) sb.append('-')
        val v = bytes[i].toInt() and 0xFF
        sb.append(hex[v shr 4])
        sb.append(hex[v and 0x0F])
    }
    return sb.toString()
}
