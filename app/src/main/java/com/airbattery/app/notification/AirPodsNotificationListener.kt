package com.airbattery.app.notification

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.airbattery.app.AirBatteryApplication
import com.airbattery.app.model.CallStateKind

/**
 * Listens to incoming notifications to:
 *  1) Announce messages and incoming callers through AirPods (iPhone-like Announce Notifications).
 *  2) Answer, reject, or end VoIP calls (Zalo, Messenger, WhatsApp, Telegram, Phone)
 *     by invoking the notification's action PendingIntent from AirPods stem presses.
 */
class AirPodsNotificationListener : NotificationListenerService() {

    private var lastAnnouncementKey: String = ""
    private var lastAnnouncementTimeMs: Long = 0L

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeInstance = this
    }

    override fun onListenerDisconnected() {
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == packageName) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val app = application as? AirBatteryApplication ?: return
        val repository = app.repository
        val state = repository.uiState.value

        val isCallNotification = notification.category == Notification.CATEGORY_CALL
        if (!isCallNotification && (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
            return
        }

        val features = state.features
        val shouldAnnounce = if (isCallNotification) {
            features.announceCallerEnabled
        } else {
            features.announceNotificationsEnabled
        }
        if (!shouldAnnounce) return

        val isWearingAny = state.activeStatus?.let { it.left.isInEar || it.right.isInEar } == true
        val isConnected = state.isClassicConnected || state.activeStatus != null
        if (!isConnected) return
        if (!isCallNotification && features.announceOnlyWhenInEar && !isWearingAny) return
        if (!isCallNotification && state.callState != CallStateKind.IDLE) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() && body.isEmpty()) return

        val key = "${sbn.packageName}|$title|$body"
        val now = System.currentTimeMillis()
        if (key == lastAnnouncementKey && (now - lastAnnouncementTimeMs) < DUPLICATE_DEBOUNCE_MS) {
            return
        }
        lastAnnouncementKey = key
        lastAnnouncementTimeMs = now

        val spoken = if (isCallNotification) {
            if (title.isNotEmpty()) "Cuộc gọi đến từ $title" else "Có cuộc gọi đến"
        } else {
            val truncatedBody = if (body.length > 140) body.take(140) else body
            when {
                title.isNotEmpty() && truncatedBody.isNotEmpty() -> "$title: $truncatedBody"
                title.isNotEmpty() -> title
                else -> truncatedBody
            }
        }
        repository.speakText(spoken)
    }

    /**
     * Searches active call notifications (Phone, Zalo, Messenger, WhatsApp, Telegram, etc.)
     * and fires the accept or reject/end action PendingIntent.
     */
    fun triggerCallNotificationAction(accept: Boolean): Boolean {
        val notifications = runCatching { activeNotifications }.getOrNull() ?: return false
        val keywords = if (accept) ACCEPT_KEYWORDS else REJECT_OR_END_KEYWORDS

        val callCandidates = notifications
            .filter { sbn ->
                val n = sbn.notification ?: return@filter false
                n.category == Notification.CATEGORY_CALL ||
                    sbn.packageName in KNOWN_CALL_PACKAGES
            }
            .sortedByDescending { it.postTime }

        for (sbn in callCandidates) {
            val actions = sbn.notification?.actions ?: continue
            val matchedAction = actions.firstOrNull { action ->
                val label = action.title?.toString()?.lowercase().orEmpty()
                action.actionIntent != null && keywords.any { kw -> label.contains(kw) }
            }
            if (matchedAction != null) {
                val sent = runCatching {
                    matchedAction.actionIntent.send()
                }.isSuccess
                if (sent) return true
            }
        }
        return false
    }

    companion object {
        @Volatile
        var activeInstance: AirPodsNotificationListener? = null
            private set

        private const val DUPLICATE_DEBOUNCE_MS = 5_000L

        private val KNOWN_CALL_PACKAGES = setOf(
            "com.google.android.dialer",
            "com.android.dialer",
            "com.samsung.android.incallui",
            "com.zing.zalo",
            "com.facebook.orca",
            "com.whatsapp",
            "org.telegram.messenger",
            "com.viber.voip"
        )

        private val ACCEPT_KEYWORDS = listOf(
            "trả lời", "nghe", "chấp nhận", "answer", "accept", "pick up"
        )

        private val REJECT_OR_END_KEYWORDS = listOf(
            "từ chối", "kết thúc", "cúp máy", "gác máy", "hủy", "ngắt",
            "decline", "reject", "end", "hang up", "dismiss", "cancel"
        )
    }
}
