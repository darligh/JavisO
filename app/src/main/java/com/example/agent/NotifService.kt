package com.example.agent

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArrayList

class NotifService : NotificationListenerService() {
    companion object {
        val recent = CopyOnWriteArrayList<String>()
        @Volatile var on = false
    }

    private fun add(s: StatusBarNotification) {
        val e = s.notification.extras
        recent.add(0, "${s.packageName}: ${e.getCharSequence("android.title")} - ${e.getCharSequence("android.text")}")
        while (recent.size > 50) recent.removeAt(recent.size - 1)
    }

    override fun onListenerConnected() {
        on = true
        try { activeNotifications?.forEach { add(it) } } catch (e: Exception) {}
    }
    override fun onListenerDisconnected() { on = false }
    override fun onNotificationPosted(sbn: StatusBarNotification) { add(sbn) }
}
