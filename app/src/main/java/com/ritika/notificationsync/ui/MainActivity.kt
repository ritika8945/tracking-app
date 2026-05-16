package com.ritika.notificationsync.ui

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ritika.notificationsync.network.MqttManager
import com.ritika.notificationsync.service.NotificationCaptureService
import com.ritika.notificationsync.ui.screens.PrimaryScreen
import com.ritika.notificationsync.ui.screens.SecondaryScreen
import com.ritika.notificationsync.ui.screens.SetupScreen
import com.ritika.notificationsync.ui.theme.NotificationSyncTheme
import com.ritika.notificationsync.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private var notificationAccessGranted = mutableStateOf(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Result handled via UI state */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestNotificationPermissionIfNeeded()

        setContent {
            NotificationSyncTheme {
                val viewModel: MainViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsState()
                val notifications by viewModel.notifications.collectAsState()
                val notificationCount by viewModel.notificationCount.collectAsState()
                val hasNotificationAccess = notificationAccessGranted.value

                if (!uiState.isConfigured) {
                    SetupScreen(
                        onStartSync = { role, code ->
                            viewModel.selectRole(role)
                            viewModel.setPairingCode(code)
                            viewModel.startSync()
                        }
                    )
                } else {
                    when (uiState.role) {
                        MqttManager.DeviceRole.PRIMARY -> {
                            PrimaryScreen(
                                notifications = notifications,
                                notificationCount = notificationCount,
                                isRunning = uiState.isServiceRunning,
                                isConnected = uiState.isConnected,
                                pairingCode = uiState.pairingCode,
                                onDeleteNotification = viewModel::deleteNotification,
                                onClearAll = viewModel::clearAllNotifications,
                                onStop = viewModel::stopSync,
                                onReset = viewModel::resetConfig
                            )
                        }
                        MqttManager.DeviceRole.SECONDARY -> {
                            SecondaryScreen(
                                isRunning = uiState.isServiceRunning,
                                isConnected = uiState.isConnected,
                                pairingCode = uiState.pairingCode,
                                hasNotificationAccess = hasNotificationAccess,
                                onStop = viewModel::stopSync,
                                onReset = viewModel::resetConfig
                            )
                        }
                        null -> {
                            SetupScreen(
                                onStartSync = { role, code ->
                                    viewModel.selectRole(role)
                                    viewModel.setPairingCode(code)
                                    viewModel.startSync()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        notificationAccessGranted.value = isNotificationListenerEnabled()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val componentName = ComponentName(this, NotificationCaptureService::class.java)
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        return flat?.contains(componentName.flattenToString()) == true
    }
}
