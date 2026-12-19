package com.parivaarpay.safety

import android.app.AppOpsManager
import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.parivaarpay.shared.data.CallContext
import com.parivaarpay.shared.data.PermissionsContext
import com.parivaarpay.shared.data.RecentAppsContext
import com.parivaarpay.shared.data.SafetySnapshot
import java.time.Instant
import java.time.ZonedDateTime

/**
 * Produces the derived SafetySnapshot sent with payment requests (D-9).
 *
 * M2 intentionally reports a neutral call/app context: raw call, contact and
 * notification data is never collected or uploaded here, and the real
 * collectors (CallScreeningService, TelephonyCallback, UsageStatsManager,
 * NotificationListenerService) arrive in M4. Permission flags are real so the
 * risk card can honestly show "limited checks".
 */
class SafetySnapshotCollector(private val context: Context) {

    fun capture(qrSource: String): SafetySnapshot {
        val now = Instant.now()
        val permissions = PermissionsContext(
            callScreening = hasCallScreeningRole(),
            usageAccess = hasUsageAccess(),
            notificationAccess = hasNotificationAccess(),
        )
        return SafetySnapshot(
            snapshotVersion = 1,
            capturedAt = now.toString(),
            call = CallContext(
                active = false,
                channel = "NONE",
                callerKnown = false,
                callerCountry = "",
                callerIsVerifiedSeries = false,
                durationSec = 0,
                maskedNumber = null,
            ),
            recentApps = RecentAppsContext(
                screenShareAppInLast10Min = false,
                paymentAppInLast2Min = false,
            ),
            qrSource = qrSource,
            deviceLocalHour = ZonedDateTime.now().hour,
            permissions = permissions,
        )
    }

    private fun hasCallScreeningRole(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val rm = context.getSystemService(RoleManager::class.java) ?: return false
        return rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun hasNotificationAccess(): Boolean {
        val enabled = android.provider.Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ) ?: return false
        return enabled.split(':').any { it.startsWith(context.packageName + "/") }
    }
}
