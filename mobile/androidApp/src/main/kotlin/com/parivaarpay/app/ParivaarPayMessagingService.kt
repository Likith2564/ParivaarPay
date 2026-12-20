package com.parivaarpay.app

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.parivaarpay.shared.data.PushEventParser

/**
 * Receives data-only FCM messages (ADR-004). The backend sends no VPAs,
 * payee names or amounts in FCM; every event just triggers a local
 * notification and a realtime resync/refetch from REST.
 */
class ParivaarPayMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        val app = application as? ParivaarPayApp ?: return
        app.uploadPushToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val event = PushEventParser.parse(message.data) ?: return
        val app = application as? ParivaarPayApp ?: return
        val container = runCatching { app.container }.getOrNull()
        if (container != null) {
            // Wake/reconnect the foreground WS channel and ask view models to
            // resync from REST (the server stays authoritative).
            container.realtime.nudge()
            val handledLive = container.realtime.connected.value && event.type in LIVE_WS_EVENTS
            if (!handledLive) MessagingNotifications.showPush(app, event)
        } else {
            MessagingNotifications.showPush(app, event)
        }
    }

    private companion object {
        // While the app is foreground with an open WebSocket these events are
        // already applied live; other event types (safety/fraud) still notify.
        val LIVE_WS_EVENTS = setOf(
            "request.created",
            "request.updated",
            "member.changed",
            "rules.changed",
        )
    }
}
