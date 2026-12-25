package com.parivaarpay.app

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.parivaarpay.safety.SafetySnapshotCollector
import com.parivaarpay.shared.data.DeviceInfo
import com.parivaarpay.shared.data.PlatformServices
import com.parivaarpay.shared.data.SafetySnapshot
import com.parivaarpay.shared.data.SessionStore
import com.parivaarpay.shared.data.UpiLaunchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Android binding for the platform capabilities used by Compose screens.
 * Activity-bound actions (scanner, UPI chooser, dialer, share, FLAG_SECURE)
 * go through the currently attached [MainActivity].
 */
class AndroidPlatformServices(
    private val app: Application,
    private val session: SessionStore,
    private val collector: SafetySnapshotCollector,
) : PlatformServices {

    @Volatile
    var host: MainActivity? = null

    @Volatile
    private var pendingInviteLink: String? = null

    @Volatile
    private var inviteLinkListener: ((String) -> Unit)? = null

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: Pair<String, String>? = null

    override fun deviceInfo(): DeviceInfo = DeviceInfo(
        model = Build.MODEL ?: "Android",
        osVersion = Build.VERSION.RELEASE ?: "${Build.VERSION.SDK_INT}",
        appVersion = BuildConfig.VERSION_NAME,
        locale = Locale.getDefault().toLanguageTag().ifBlank { "en" },
    )

    override fun captureSafetySnapshot(qrSource: String): SafetySnapshot = collector.capture(qrSource)

    override fun launchQrScanner(onResult: (String?) -> Unit) {
        val activity = host
        if (activity == null) {
            onResult(null)
            return
        }
        activity.launchScanner(onResult)
    }

    override fun launchUpiPayment(upiUri: String, onResult: (UpiLaunchResult) -> Unit) {
        val activity = host
        if (activity == null) {
            onResult(UpiLaunchResult.NoUpiApp)
            return
        }
        activity.launchUpi(upiUri, onResult)
    }

    override fun hasUpiApp(): Boolean {
        val context = host ?: app
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
        val resolved = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved.isNotEmpty()
    }

    override fun speak(text: String, localeTag: String) {
        if (text.isBlank()) return
        if (tts == null) {
            pendingSpeech = text to localeTag
            tts = TextToSpeech(app) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    pendingSpeech?.let { (pendingText, pendingLocale) ->
                        speakNow(pendingText, pendingLocale)
                    }
                    pendingSpeech = null
                }
            }
        } else if (ttsReady) {
            speakNow(text, localeTag)
        } else {
            pendingSpeech = text to localeTag
        }
    }

    private fun speakNow(text: String, localeTag: String) {
        val engine = tts ?: return
        engine.language = when {
            localeTag.startsWith("hi") -> Locale("hi", "IN")
            localeTag.startsWith("kn") -> Locale("kn", "IN")
            else -> Locale("en", "IN")
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "parivaarpay")
    }

    override fun dialByName(name: String?) {
        val activity = host ?: return
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty()) {
            activity.startDialer(null)
            return
        }
        val granted = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            // No contacts access: fall back to opening the dialer so the
            // approver can pick the contact manually.
            activity.startDialer(null)
            return
        }
        ioScope.launch {
            val number = lookupContactNumber(clean)
            activity.runOnUiThread { activity.startDialer(number) }
        }
    }

    /** Looked up on-device only; phone numbers are never stored or uploaded. */
    private fun lookupContactNumber(displayName: String): String? {
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} = ?"
        return try {
            app.contentResolver.query(uri, projection, selection, arrayOf(displayName), null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: SecurityException) {
            null
        } catch (e: Exception) {
            null
        }
    }

    override fun dialContact(name: String?, phoneNumber: String?) {
        val number = phoneNumber?.trim().orEmpty()
        if (number.isNotEmpty()) {
            host?.startDialer(number)
        } else {
            dialByName(name)
        }
    }

    /** Dial a raw number (e.g. the 1930 cyber helpline) directly. */
    override fun dialNumber(number: String) {
        host?.startDialer(number)
    }

    override fun copyToClipboard(label: String, text: String) {
        val clipboard = app.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(app, app.getString(R.string.copied), Toast.LENGTH_SHORT).show()
        }
    }

    override fun shareText(text: String) {
        val activity = host ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { activity.startActivity(Intent.createChooser(send, null)) }
    }

    override fun openUrl(url: String) {
        val target = host ?: app
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            target.startActivity(intent)
        }
    }

    override fun upiAppLabel(): String? {
        val context = host ?: app
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
        return try {
            val resolved = context.packageManager
                .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .firstOrNull() ?: return null
            resolved.loadLabel(context.packageManager).toString().takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    override fun setSecureScreen(enabled: Boolean) {
        val window = host?.window ?: return
        if (enabled) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun setAppLocale(languageTag: String) {
        val tag = when {
            languageTag.startsWith("hi") -> "hi"
            languageTag.startsWith("kn") -> "kn"
            else -> "en"
        }
        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
            androidx.core.os.LocaleListCompat.forLanguageTags(tag),
        )
    }

    override fun formatTime(isoTimestamp: String): String {
        return try {
            val instant = Instant.parse(isoTimestamp)
            val locale = when {
                (session.locale ?: "en").startsWith("hi") -> Locale("hi", "IN")
                (session.locale ?: "en").startsWith("kn") -> Locale("kn", "IN")
                else -> Locale.ENGLISH
            }
            val formatter = DateTimeFormatter.ofPattern("d MMM, h:mm a", locale)
            formatter.format(instant.atZone(ZoneId.systemDefault()))
        } catch (e: Exception) {
            isoTimestamp
        }
    }

    override fun formatClockTime(isoTimestamp: String): String {
        return try {
            val instant = Instant.parse(isoTimestamp)
            val locale = when {
                (session.locale ?: "en").startsWith("hi") -> Locale("hi", "IN")
                (session.locale ?: "en").startsWith("kn") -> Locale("kn", "IN")
                else -> Locale.ENGLISH
            }
            DateTimeFormatter.ofPattern("h:mm a", locale).format(instant.atZone(ZoneId.systemDefault()))
        } catch (e: Exception) {
            formatTime(isoTimestamp)
        }
    }

    override fun nowMillis(): Long = System.currentTimeMillis()

    override fun isoMillis(isoTimestamp: String): Long? {
        return try {
            Instant.parse(isoTimestamp).toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    override fun todayLabel(): String {
        return try {
            val locale = when {
                (session.locale ?: "en").startsWith("hi") -> Locale("hi", "IN")
                (session.locale ?: "en").startsWith("kn") -> Locale("kn", "IN")
                else -> Locale.ENGLISH
            }
            DateTimeFormatter.ofPattern("EEEE, d MMM", locale).format(LocalDate.now())
        } catch (e: Exception) {
            ""
        }
    }

    override fun reduceMotion(): Boolean {
        return try {
            Settings.Global.getFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (e: Exception) {
            false
        }
    }

    override fun dayOffsetFromToday(isoTimestamp: String): Int? {
        return try {
            val zone = ZoneId.systemDefault()
            val date = Instant.parse(isoTimestamp).atZone(zone).toLocalDate()
            val diff = java.time.temporal.ChronoUnit.DAYS.between(date, LocalDate.now(zone)).toInt()
            if (diff == 0 || diff == 1) diff else null
        } catch (e: Exception) {
            null
        }
    }

    override fun resultFeedback(paid: Boolean) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Vibrator::class.java)
            }
            if (vibrator?.hasVibrator() == true) {
                val timings = if (paid) longArrayOf(0, 120, 70, 140) else longArrayOf(0, 220, 110, 220)
                vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
            }
        } catch (e: Exception) {
            // Vibration is best-effort; never block the result screen.
        }
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            val type = if (paid) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK
            tone.startTone(type, 350)
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    tone.release()
                } catch (e: Exception) {
                    // ignore
                }
            }, 650L)
        } catch (e: Exception) {
            // Sound is best-effort; speech still announces the result.
        }
    }

    override fun syncPushToken() {
        (app as? ParivaarPayApp)?.syncPushToken()
    }

    override fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        host?.requestNotificationPermission()
    }

    /** Called on the UI thread by MainActivity for a VIEW intent on /i/<token>. */
    fun receiveInviteLink(link: String) {
        val listener = inviteLinkListener
        if (listener != null) {
            listener(link)
        } else {
            pendingInviteLink = link
        }
    }

    override fun consumeInviteLink(): String? = pendingInviteLink.also { pendingInviteLink = null }

    override fun setInviteLinkListener(listener: ((String) -> Unit)?) {
        inviteLinkListener = listener
    }
}
