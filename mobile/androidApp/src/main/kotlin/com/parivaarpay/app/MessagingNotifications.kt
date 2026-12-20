package com.parivaarpay.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.parivaarpay.shared.data.PushEvent
import java.util.Locale

/**
 * Localized system notifications for data-only FCM pushes (PRODUCT §13,
 * ADR-004). The payload carries only codes/IDs; title and body strings are
 * chosen and rendered on-device in the member's language.
 */
object MessagingNotifications {
    const val CHANNEL_PAYMENTS = "payments_alerts"
    const val CHANNEL_UPDATES = "family_updates"

    fun ensureChannels(app: Context, localeTag: String) {
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        val localized = localizedContext(app, localeTag)
        val payments = NotificationChannel(
            CHANNEL_PAYMENTS,
            localized.getString(R.string.notif_channel_payments_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = localized.getString(R.string.notif_channel_payments_desc)
        }
        val updates = NotificationChannel(
            CHANNEL_UPDATES,
            localized.getString(R.string.notif_channel_updates_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = localized.getString(R.string.notif_channel_updates_desc)
        }
        manager.createNotificationChannels(listOf(payments, updates))
    }

    @Suppress("MissingPermission")
    fun showPush(app: Context, event: PushEvent) {
        val container = runCatching { (app as ParivaarPayApp).container }.getOrNull()
        val localeTag = container?.session?.locale ?: "en"
        ensureChannels(app, localeTag)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val localized = localizedContext(app, localeTag)
        val (titleRes, bodyRes) = messageFor(event)
        val high = event.isHighPriority
        val intent = Intent(app, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            app,
            event.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = localized.getString(titleRes)
        val body = localized.getString(bodyRes)
        val notification = NotificationCompat.Builder(app, if (high) CHANNEL_PAYMENTS else CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(if (high) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val id = "${event.type}:${event.entityId ?: event.status ?: ""}".hashCode()
        NotificationManagerCompat.from(app).notify(id, notification)
    }

    private fun messageFor(event: PushEvent): Pair<Int, Int> = when (event.type) {
        "request.created" -> R.string.notif_request_created_title to R.string.notif_request_created_body
        "request.updated" -> when (event.status) {
            "PAID" -> R.string.notif_payment_paid_title to R.string.notif_payment_paid_body
            "FAILED" -> R.string.notif_payment_failed_title to R.string.notif_payment_failed_body
            "DECLINED" -> R.string.notif_payment_declined_title to R.string.notif_payment_declined_body
            "EXPIRED" -> R.string.notif_payment_expired_title to R.string.notif_payment_expired_body
            "CANCELLED" -> R.string.notif_payment_cancelled_title to R.string.notif_payment_cancelled_body
            "UNCONFIRMED" -> R.string.notif_confirm_needed_title to R.string.notif_confirm_needed_body
            else -> R.string.notif_generic_title to R.string.notif_generic_body
        }
        "safety.alert" -> R.string.notif_safety_alert_title to R.string.notif_safety_alert_body
        "fraud.reported" -> R.string.notif_fraud_reported_title to R.string.notif_fraud_reported_body
        "member.changed" -> R.string.notif_family_updated_title to R.string.notif_family_updated_body
        "rules.changed" -> R.string.notif_rules_updated_title to R.string.notif_rules_updated_body
        else -> R.string.notif_generic_title to R.string.notif_generic_body
    }

    private fun localizedContext(app: Context, localeTag: String): Context {
        val locale = when {
            localeTag.startsWith("hi") -> Locale("hi", "IN")
            localeTag.startsWith("kn") -> Locale("kn", "IN")
            else -> Locale.ENGLISH
        }
        val configuration = Configuration(app.resources.configuration)
        configuration.setLocale(locale)
        return app.createConfigurationContext(configuration)
    }
}
