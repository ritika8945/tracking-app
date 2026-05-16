package com.ritika.notificationsync.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.ritika.notificationsync.NotificationSyncApp
import com.ritika.notificationsync.R
import com.ritika.notificationsync.data.db.AppDatabase
import com.ritika.notificationsync.data.model.NotificationData
import com.ritika.notificationsync.data.model.NotificationPayload
import com.ritika.notificationsync.network.MqttManager
import com.ritika.notificationsync.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SyncForegroundService : Service() {

    private var mqttManager: MqttManager? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var notificationReceiver: BroadcastReceiver? = null
    private val database by lazy { AppDatabase.getDatabase(applicationContext) }

    private var currentRole: MqttManager.DeviceRole? = null

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pairingCode = intent?.getStringExtra(EXTRA_PAIRING_CODE) ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        val roleName = intent.getStringExtra(EXTRA_ROLE) ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        val role = MqttManager.DeviceRole.valueOf(roleName)

        startForeground(NOTIFICATION_ID, createForegroundNotification(role))

        currentRole = role
        when (role) {
            MqttManager.DeviceRole.PRIMARY -> startAsPrimary(pairingCode)
            MqttManager.DeviceRole.SECONDARY -> {
                instance = this
                startAsSecondary(pairingCode)
            }
        }

        return START_STICKY
    }

    private fun startAsPrimary(pairingCode: String) {
        mqttManager = MqttManager(
            context = applicationContext,
            onNotificationReceived = { payload ->
                serviceScope.launch {
                    saveNotification(payload)
                }
            },
            onConnectionChanged = { connected ->
                Log.d(TAG, "Primary connection: $connected")
                _connectionState.value = connected
                updateNotification(connected, MqttManager.DeviceRole.PRIMARY)
            }
        )

        serviceScope.launch {
            mqttManager?.connect(pairingCode, MqttManager.DeviceRole.PRIMARY)
        }
    }

    private fun startAsSecondary(pairingCode: String) {
        mqttManager = MqttManager(
            context = applicationContext,
            onConnectionChanged = { connected ->
                Log.d(TAG, "Secondary connection: $connected")
                _connectionState.value = connected
                updateNotification(connected, MqttManager.DeviceRole.SECONDARY)
            }
        )

        serviceScope.launch {
            mqttManager?.connect(pairingCode, MqttManager.DeviceRole.SECONDARY)
        }

        registerNotificationReceiver()
    }

    fun publishCapturedNotification(payload: NotificationPayload) {
        serviceScope.launch {
            mqttManager?.publishNotification(payload)
        }
    }

    private fun registerNotificationReceiver() {
        notificationReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                intent ?: return
                val payload = NotificationPayload(
                    packageName = intent.getStringExtra(NotificationCaptureService.EXTRA_PACKAGE_NAME) ?: "",
                    appName = intent.getStringExtra(NotificationCaptureService.EXTRA_APP_NAME) ?: "",
                    title = intent.getStringExtra(NotificationCaptureService.EXTRA_TITLE) ?: "",
                    text = intent.getStringExtra(NotificationCaptureService.EXTRA_TEXT) ?: "",
                    timestamp = intent.getLongExtra(NotificationCaptureService.EXTRA_TIMESTAMP, System.currentTimeMillis()),
                    deviceName = intent.getStringExtra(NotificationCaptureService.EXTRA_DEVICE_NAME) ?: Build.MODEL
                )

                serviceScope.launch {
                    mqttManager?.publishNotification(payload)
                }
            }
        }

        val filter = IntentFilter(NotificationCaptureService.ACTION_NOTIFICATION_CAPTURED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(notificationReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(notificationReceiver, filter)
        }
    }

    private suspend fun saveNotification(payload: NotificationPayload) {
        val notificationData = NotificationData(
            packageName = payload.packageName,
            appName = payload.appName,
            title = payload.title,
            text = payload.text,
            timestamp = payload.timestamp,
            deviceName = payload.deviceName
        )
        database.notificationDao().insert(notificationData)
    }

    private fun createForegroundNotification(role: MqttManager.DeviceRole): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val roleText = when (role) {
            MqttManager.DeviceRole.PRIMARY -> "Primary - Receiving notifications"
            MqttManager.DeviceRole.SECONDARY -> "Secondary - Sending notifications"
        }

        return NotificationCompat.Builder(this, NotificationSyncApp.CHANNEL_ID)
            .setContentTitle("Notification Sync Active")
            .setContentText(roleText)
            .setSmallIcon(R.drawable.ic_sync)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(connected: Boolean, role: MqttManager.DeviceRole) {
        val statusText = if (connected) {
            when (role) {
                MqttManager.DeviceRole.PRIMARY -> "Connected - Receiving notifications"
                MqttManager.DeviceRole.SECONDARY -> "Connected - Sending notifications"
            }
        } else {
            "Reconnecting..."
        }

        val notification = NotificationCompat.Builder(this, NotificationSyncApp.CHANNEL_ID)
            .setContentTitle("Notification Sync")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_sync)
            .setOngoing(true)
            .build()

        try {
            val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update notification: ${e.message}")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (currentRole == MqttManager.DeviceRole.SECONDARY) {
            instance = null
        }
        _connectionState.value = false
        notificationReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {}
        }
        mqttManager?.disconnect()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SyncForegroundService"
        private const val NOTIFICATION_ID = 1001
        const val EXTRA_PAIRING_CODE = "extra_pairing_code"
        const val EXTRA_ROLE = "extra_role"

        private val _connectionState = MutableStateFlow(false)
        val connectionState: StateFlow<Boolean> = _connectionState.asStateFlow()

        @Volatile
        var instance: SyncForegroundService? = null
            private set

        fun start(context: Context, pairingCode: String, role: MqttManager.DeviceRole) {
            val intent = Intent(context, SyncForegroundService::class.java).apply {
                putExtra(EXTRA_PAIRING_CODE, pairingCode)
                putExtra(EXTRA_ROLE, role.name)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SyncForegroundService::class.java))
        }
    }
}
