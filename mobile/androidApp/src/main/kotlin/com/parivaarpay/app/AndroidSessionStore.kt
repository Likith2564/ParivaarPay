package com.parivaarpay.app

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.parivaarpay.shared.data.SessionStore

/**
 * Session/token persistence encrypted at rest with a Keystore-backed AES-256
 * key (PRODUCT §8.8, D-2). Tokens, member id and app mode never sit in plain
 * SharedPreferences.
 */
class AndroidSessionStore(
    context: Context,
    private val defaultBaseUrl: String,
) : SessionStore {

    private val prefs: SharedPreferences = open(context.applicationContext)

    override var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, null)?.takeIf { it.isNotBlank() } ?: defaultBaseUrl
        set(value) = prefs.edit().putString(KEY_BASE_URL, value).apply()

    override var deviceId: String?
        get() = prefs.getString(KEY_DEVICE_ID, null)
        set(value) = putNullable(KEY_DEVICE_ID, value)

    override var accessToken: String?
        get() = prefs.getString(KEY_ACCESS_TOKEN, null)
        set(value) = putNullable(KEY_ACCESS_TOKEN, value)

    override var refreshToken: String?
        get() = prefs.getString(KEY_REFRESH_TOKEN, null)
        set(value) = putNullable(KEY_REFRESH_TOKEN, value)

    override var memberId: String?
        get() = prefs.getString(KEY_MEMBER_ID, null)
        set(value) = putNullable(KEY_MEMBER_ID, value)

    override var memberRole: String?
        get() = prefs.getString(KEY_MEMBER_ROLE, null)
        set(value) = putNullable(KEY_MEMBER_ROLE, value)

    override var appMode: String?
        get() = prefs.getString(KEY_APP_MODE, null)
        set(value) = putNullable(KEY_APP_MODE, value)

    override var locale: String?
        get() = prefs.getString(KEY_LOCALE, null)
        set(value) = putNullable(KEY_LOCALE, value)

    override var notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATIONS, value).apply()

    private fun putNullable(key: String, value: String?) {
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, value)
        }.apply()
    }

    private companion object {
        const val FILE_NAME = "parivaarpay_session"
        const val KEY_BASE_URL = "base_url"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
        const val KEY_MEMBER_ID = "member_id"
        const val KEY_MEMBER_ROLE = "member_role"
        const val KEY_APP_MODE = "app_mode"
        const val KEY_LOCALE = "locale"
        const val KEY_NOTIFICATIONS = "notifications_enabled"

        fun open(context: Context): SharedPreferences = try {
            build(context)
        } catch (e: Exception) {
            // A restore from another device can leave undecryptable prefs;
            // drop them rather than crashing on launch.
            context.deleteSharedPreferences(FILE_NAME)
            build(context)
        }

        fun build(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }
}
