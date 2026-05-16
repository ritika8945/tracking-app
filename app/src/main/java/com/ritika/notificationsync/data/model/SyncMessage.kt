package com.ritika.notificationsync.data.model

data class SyncMessage(
    val type: String,
    val notification: NotificationPayload? = null
)

data class NotificationPayload(
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val timestamp: Long,
    val deviceName: String
)
