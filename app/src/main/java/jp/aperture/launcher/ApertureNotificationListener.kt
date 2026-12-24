package jp.aperture.launcher

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.UserHandle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class NotificationPreview(val title: String, val body: String, val open: PendingIntent?)

class ApertureNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        state.update { ListenerState(this, it.revision + 1) }
    }

    override fun onListenerDisconnected() {
        disconnect()
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = invalidate()

    override fun onNotificationRemoved(sbn: StatusBarNotification) = invalidate()

    private fun invalidate() {
        state.update { if (it.listener === this) it.copy(revision = it.revision + 1) else it }
    }

    private fun disconnect() {
        state.update { if (it.listener === this) ListenerState(null, it.revision + 1) else it }
    }

    internal fun previews(packageName: String, profile: UserHandle): List<NotificationPreview> {
        if (state.value.listener !== this || getSystemService(KeyguardManager::class.java).isDeviceLocked) {
            return emptyList()
        }
        val source = runCatching { activeNotifications.orEmpty() }.getOrDefault(emptyArray())
            .filter { item ->
                item.packageName == packageName && item.user == profile &&
                    item.notification.visibility != Notification.VISIBILITY_SECRET
            }
        val individualGroups = source.filterNot { it.isSummary }.mapTo(mutableSetOf()) { it.groupKey }
        return source.asSequence()
            .filterNot { it.isSummary && it.groupKey in individualGroups }
            .sortedByDescending { it.postTime }
            .mapNotNull { runCatching { preview(it.notification) }.getOrNull() }
            .take(8)
            .toList()
    }

    private val StatusBarNotification.isSummary: Boolean
        get() = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    private fun preview(notification: Notification): NotificationPreview? {
        val extras = notification.extras
        val messaging = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        val latest = messaging?.messages?.lastOrNull()
        val title = tidy(messaging?.conversationTitle ?: extras?.getCharSequence(Notification.EXTRA_TITLE), 100)
            .ifBlank { tidy(latest?.person?.name, 100) }
        val body = tidy(latest?.text, 280)
            .ifBlank { tidy(extras?.getCharSequence(Notification.EXTRA_BIG_TEXT), 280) }
            .ifBlank { tidy(extras?.getCharSequence(Notification.EXTRA_TEXT), 280) }
            .ifBlank { tidy(extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull(), 280) }
        if (title.isBlank() && body.isBlank()) return null
        return NotificationPreview(title, body.takeUnless { it == title }.orEmpty(), notification.contentIntent)
    }

    private fun tidy(value: CharSequence?, limit: Int) =
        value?.take(limit)?.toString()?.replace(whitespace, " ")?.trim().orEmpty()

    internal data class ListenerState(val listener: ApertureNotificationListener?, val revision: Long)

    internal companion object {
        private val whitespace = Regex("""\s+""")
        private val state = MutableStateFlow(ListenerState(null, 0))
        val updates = state.asStateFlow()

        fun component(context: Context) = ComponentName(context, ApertureNotificationListener::class.java)

        fun hasAccess(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= 27) {
                context.getSystemService(NotificationManager::class.java)
                    .isNotificationListenerAccessGranted(component(context))
            } else context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}

