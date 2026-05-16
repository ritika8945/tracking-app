package com.ritika.notificationsync.service

import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.ritika.notificationsync.data.model.NotificationPayload

class NotificationCaptureService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return

        if (sbn.packageName == packageName) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence("android.title")?.toString() ?: ""
        val text = extras.getCharSequence("android.text")?.toString() ?: ""

        if (title.isBlank() && text.isBlank()) return

        val appName = getAppName(sbn.packageName)
        val payload = NotificationPayload(
            packageName = sbn.packageName,
            appName = appName,
            title = title,
            text = text,
            timestamp = sbn.postTime,
            deviceName = android.os.Build.MODEL
        )

        Log.d(TAG, "Captured notification from ${sbn.packageName}: $title")

        val service = SyncForegroundService.instance
        if (service != null) {
            service.publishCapturedNotification(payload)
            Log.d(TAG, "Delivered via direct callback")
            return
        }

        val intent = Intent(ACTION_NOTIFICATION_CAPTURED).apply {
            setPackage(packageName)
            putExtra(EXTRA_PACKAGE_NAME, payload.packageName)
            putExtra(EXTRA_APP_NAME, payload.appName)
            putExtra(EXTRA_TITLE, payload.title)
            putExtra(EXTRA_TEXT, payload.text)
            putExtra(EXTRA_TIMESTAMP, payload.timestamp)
            putExtra(EXTRA_DEVICE_NAME, payload.deviceName)
        }
        sendBroadcast(intent)
        Log.d(TAG, "Delivered via broadcast")
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // No-op
    }

    private fun getAppName(packageName: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (e: Exception) {
            packageName.substringAfterLast('.')
        }
    }

    companion object {
        private const val TAG = "NotificationCapture"
        const val ACTION_NOTIFICATION_CAPTURED = "com.ritika.notificationsync.NOTIFICATION_CAPTURED"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_APP_NAME = "extra_app_name"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_TIMESTAMP = "extra_timestamp"
        const val EXTRA_DEVICE_NAME = "extra_device_name"
    }
}
