package com.ritika.notificationsync.ui.viewmodel

import android.app.Application
import android.content.SharedPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ritika.notificationsync.data.db.AppDatabase
import com.ritika.notificationsync.data.model.NotificationData
import com.ritika.notificationsync.network.MqttManager
import com.ritika.notificationsync.service.SyncForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs: SharedPreferences =
        application.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)

    private val database = AppDatabase.getDatabase(application)
    private val dao = database.notificationDao()

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    val notifications: StateFlow<List<NotificationData>> = dao.getAllNotifications()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notificationCount: StateFlow<Int> = dao.getCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    init {
        val savedRole = prefs.getString(KEY_ROLE, null)
        val savedCode = prefs.getString(KEY_PAIRING_CODE, null)
        val wasActive = prefs.getBoolean(KEY_IS_ACTIVE, false)

        if (savedRole != null && savedCode != null) {
            _uiState.value = _uiState.value.copy(
                role = MqttManager.DeviceRole.valueOf(savedRole),
                pairingCode = savedCode,
                isConfigured = true,
                isServiceRunning = wasActive
            )
        }

        viewModelScope.launch {
            SyncForegroundService.connectionState.collectLatest { connected ->
                _uiState.value = _uiState.value.copy(isConnected = connected)
            }
        }
    }

    fun generatePairingCode(): String {
        val code = UUID.randomUUID().toString().take(8).uppercase()
        _uiState.value = _uiState.value.copy(pairingCode = code)
        return code
    }

    fun setPairingCode(code: String) {
        _uiState.value = _uiState.value.copy(pairingCode = code)
    }

    fun selectRole(role: MqttManager.DeviceRole) {
        _uiState.value = _uiState.value.copy(role = role)
    }

    fun startSync() {
        val state = _uiState.value
        val code = state.pairingCode
        val role = state.role ?: return

        if (code.isBlank()) return

        prefs.edit()
            .putString(KEY_ROLE, role.name)
            .putString(KEY_PAIRING_CODE, code)
            .putBoolean(KEY_IS_ACTIVE, true)
            .apply()

        SyncForegroundService.start(getApplication(), code, role)

        _uiState.value = _uiState.value.copy(
            isConfigured = true,
            isServiceRunning = true
        )
    }

    fun stopSync() {
        SyncForegroundService.stop(getApplication())
        prefs.edit().putBoolean(KEY_IS_ACTIVE, false).apply()
        _uiState.value = _uiState.value.copy(isServiceRunning = false)
    }

    fun resetConfig() {
        stopSync()
        prefs.edit().clear().apply()
        _uiState.value = UiState()
    }

    fun deleteNotification(id: Long) {
        viewModelScope.launch {
            dao.deleteById(id)
        }
    }

    fun clearAllNotifications() {
        viewModelScope.launch {
            dao.deleteAll()
        }
    }

    fun updateConnectionStatus(connected: Boolean) {
        _uiState.value = _uiState.value.copy(isConnected = connected)
    }

    data class UiState(
        val role: MqttManager.DeviceRole? = null,
        val pairingCode: String = "",
        val isConfigured: Boolean = false,
        val isServiceRunning: Boolean = false,
        val isConnected: Boolean = false
    )

    companion object {
        private const val PREFS_NAME = "notification_sync_prefs"
        private const val KEY_ROLE = "device_role"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val KEY_IS_ACTIVE = "is_active"
    }
}
