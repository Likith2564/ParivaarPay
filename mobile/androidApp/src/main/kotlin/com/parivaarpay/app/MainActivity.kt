package com.parivaarpay.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.animation.DecelerateInterpolator
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.parivaarpay.composeapp.AppRoot
import com.parivaarpay.shared.data.UpiLaunchResult

class MainActivity : AppCompatActivity() {

    private var pendingScan: ((String?) -> Unit)? = null
    private var pendingUpi: ((UpiLaunchResult) -> Unit)? = null

    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = pendingScan
        pendingScan = null
        if (callback == null) return@registerForActivityResult
        val raw = if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(ScanActivity.EXTRA_QR)
        } else {
            null
        }
        callback(raw)
    }

    private val upiLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = pendingUpi
        pendingUpi = null
        callback?.invoke(mapUpiResult(result.resultCode, result.data))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        splash.setOnExitAnimationListener { splashView ->
            splashView.view.animate()
                .alpha(0f)
                .scaleX(1.08f)
                .scaleY(1.08f)
                .setDuration(300L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { splashView.remove() }
                .start()
        }
        super.onCreate(savedInstanceState)
        val app = application as ParivaarPayApp
        val container = app.container
        val platform = container.platform as? AndroidPlatformServices
        platform?.host = this
        handleInviteIntent(intent)

        setContentView(
            ComposeView(this).apply {
                setContent { AppRoot(container) }
            },
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInviteIntent(intent)
    }

    /** Routes /i/<token> invite links from the share sheet/browser into onboarding. */
    private fun handleInviteIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val data = intent.data ?: return
        if (data.path?.startsWith("/i/") != true) return
        val platform = (application as? ParivaarPayApp)?.container?.platform as? AndroidPlatformServices ?: return
        platform.receiveInviteLink(data.toString())
    }

    override fun onStart() {
        super.onStart()
        runCatching { (application as? ParivaarPayApp)?.container?.realtime?.setForeground(true) }
        runCatching { (application as? ParivaarPayApp)?.container?.outbox?.kick() }
    }

    override fun onStop() {
        runCatching { (application as? ParivaarPayApp)?.container?.realtime?.setForeground(false) }
        super.onStop()
    }

    override fun onDestroy() {
        val platform = (application as? ParivaarPayApp)?.container?.platform as? AndroidPlatformServices
        if (platform?.host === this) platform.host = null
        super.onDestroy()
    }

    /** Android 13+ runtime permission for local push notifications. */
    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_POST_NOTIFICATIONS,
        )
    }

    private companion object {
        const val REQUEST_POST_NOTIFICATIONS = 1001
    }

    fun launchScanner(callback: (String?) -> Unit) {
        pendingScan = callback
        try {
            scanLauncher.launch(Intent(this, ScanActivity::class.java))
        } catch (e: Exception) {
            pendingScan = null
            callback(null)
        }
    }

    fun launchUpi(upiUri: String, callback: (UpiLaunchResult) -> Unit) {
        val payIntent = Intent(Intent.ACTION_VIEW, Uri.parse(upiUri))
        val handlers = packageManager.queryIntentActivities(payIntent, PackageManager.MATCH_DEFAULT_ONLY)
        if (handlers.isEmpty()) {
            callback(UpiLaunchResult.NoUpiApp)
            return
        }
        if (pendingUpi != null) {
            // A launch is already in flight; do not stack choosers.
            callback(UpiLaunchResult.Cancelled)
            return
        }
        pendingUpi = callback
        try {
            // The chooser is deliberate: ParivaarPay never auto-selects a UPI app.
            upiLauncher.launch(Intent.createChooser(payIntent, null))
        } catch (e: ActivityNotFoundException) {
            pendingUpi = null
            callback(UpiLaunchResult.NoUpiApp)
        } catch (e: Exception) {
            pendingUpi = null
            callback(UpiLaunchResult.Error("LAUNCH_FAILED"))
        }
    }

    fun startDialer(number: String?) {
        val uri = if (number.isNullOrBlank()) Uri.parse("tel:") else Uri.parse("tel:" + Uri.encode(number.trim()))
        val intent = Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
    }

    /**
     * Defensive parsing of the UPI app's returned result [VERIFY per app in
     * M0 Spike A, docs/testing/upi-compat-matrix.md]. The standard contract is
     * a `response` string extra; some apps return loose extras instead, which
     * we serialize into a query-string-like blob for UpiResultParser.
     */
    private fun mapUpiResult(resultCode: Int, data: Intent?): UpiLaunchResult {
        if (data != null) {
            val response = data.getStringExtra("response")
            if (!response.isNullOrBlank()) return UpiLaunchResult.Returned(response)
            val extras = data.extras
            if (extras != null) {
                val parts = ArrayList<String>()
                for (key in extras.keySet()) {
                    if (key == WrapperKeys.RESPONSE) continue
                    val value = extraAsString(extras, key)?.takeIf { it.isNotBlank() } ?: continue
                    parts.add("$key=${Uri.encode(value)}")
                }
                if (parts.isNotEmpty()) {
                    return UpiLaunchResult.Returned(parts.joinToString("&"))
                }
            }
        }
        return when (resultCode) {
            Activity.RESULT_CANCELED -> UpiLaunchResult.Cancelled
            Activity.RESULT_OK -> UpiLaunchResult.Returned(null)
            else -> UpiLaunchResult.Error("RESULT_$resultCode")
        }
    }

    /**
     * Typed getters only: `Bundle.get(key)` is deprecated from API 33 and we
     * cannot assume which primitive type a given UPI app puts in an extra.
     */
    private fun extraAsString(extras: Bundle, key: String): String? {
        extras.getString(key)?.let { return it }
        if (!extras.containsKey(key)) return null
        val intValue = extras.getInt(key, Int.MIN_VALUE)
        if (intValue != Int.MIN_VALUE) return intValue.toString()
        val longValue = extras.getLong(key, Long.MIN_VALUE)
        if (longValue != Long.MIN_VALUE) return longValue.toString()
        if (extras.getBoolean(key, false)) return "true"
        return if (extras.getBoolean(key, true)) "false" else null
    }

    private object WrapperKeys {
        const val RESPONSE = "response"
    }
}
