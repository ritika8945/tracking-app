package com.ritika.notificationsync.network

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.ritika.notificationsync.data.model.NotificationPayload
import com.ritika.notificationsync.data.model.SyncMessage
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import kotlinx.coroutines.delay
import java.util.UUID

class MqttManager(
    private val context: Context,
    private val onNotificationReceived: ((NotificationPayload) -> Unit)? = null,
    private val onConnectionChanged: ((Boolean) -> Unit)? = null
) {
    private var mqttClient: MqttClient? = null
    private val gson = Gson()
    private val clientId = "notisync-${UUID.randomUUID().toString().take(8)}"

    @Volatile
    var isConnected = false
        private set

    private var currentTopic: String? = null

    suspend fun connect(pairingCode: String, role: DeviceRole) {
        currentTopic = "$TOPIC_PREFIX$pairingCode"

        for (attempt in 0 until MAX_RETRY_ATTEMPTS) {
            try {
                try { mqttClient?.close() } catch (_: Exception) {}
                mqttClient = null

                val persistence = MemoryPersistence()
                mqttClient = MqttClient(BROKER_URL, clientId, persistence)

                val options = MqttConnectOptions().apply {
                    isCleanSession = true
                    connectionTimeout = CONNECTION_TIMEOUT
                    keepAliveInterval = KEEP_ALIVE_INTERVAL
                    isAutomaticReconnect = true
                }

                mqttClient?.setCallback(object : MqttCallback {
                    override fun connectionLost(cause: Throwable?) {
                        Log.w(TAG, "Connection lost: ${cause?.message}")
                        isConnected = false
                        onConnectionChanged?.invoke(false)
                    }

                    override fun messageArrived(topic: String?, message: MqttMessage?) {
                        if (message == null) return
                        try {
                            val json = String(message.payload)
                            val syncMessage = gson.fromJson(json, SyncMessage::class.java)
                            if (syncMessage.type == MSG_TYPE_NOTIFICATION && syncMessage.notification != null) {
                                onNotificationReceived?.invoke(syncMessage.notification)
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error parsing message: ${e.message}")
                        }
                    }

                    override fun deliveryComplete(token: IMqttDeliveryToken?) {}
                })

                mqttClient?.connect(options)
                isConnected = true

                if (role == DeviceRole.PRIMARY) {
                    mqttClient?.subscribe(currentTopic, QOS_AT_LEAST_ONCE)
                    Log.d(TAG, "Primary subscribed to topic: $currentTopic")
                }

                onConnectionChanged?.invoke(true)
                Log.d(TAG, "Connected to MQTT broker as ${role.name} (attempt ${attempt + 1})")
                return
            } catch (e: MqttException) {
                Log.e(TAG, "Connection attempt ${attempt + 1}/$MAX_RETRY_ATTEMPTS failed: ${e.message}")
                isConnected = false
                try { mqttClient?.close() } catch (_: Exception) {}
                mqttClient = null

                if (attempt < MAX_RETRY_ATTEMPTS - 1) {
                    val delayMs = RETRY_BASE_DELAY_MS * (1L shl attempt.coerceAtMost(4))
                    Log.d(TAG, "Retrying in ${delayMs}ms...")
                    onConnectionChanged?.invoke(false)
                    delay(delayMs)
                }
            }
        }
        Log.e(TAG, "All $MAX_RETRY_ATTEMPTS connection attempts failed")
        onConnectionChanged?.invoke(false)
    }

    fun publishNotification(payload: NotificationPayload): Boolean {
        if (!isConnected) {
            Log.w(TAG, "Cannot publish: not connected")
            return false
        }
        val topic = currentTopic ?: return false
        return try {
            val message = SyncMessage(
                type = MSG_TYPE_NOTIFICATION,
                notification = payload
            )
            val json = gson.toJson(message)
            val mqttMessage = MqttMessage(json.toByteArray()).apply {
                qos = QOS_AT_LEAST_ONCE
                isRetained = false
            }
            mqttClient?.publish(topic, mqttMessage)
            Log.d(TAG, "Published: ${payload.appName} - ${payload.title}")
            true
        } catch (e: MqttException) {
            Log.e(TAG, "Publish failed: ${e.message}")
            false
        }
    }

    fun disconnect() {
        try {
            currentTopic?.let { topic ->
                try {
                    mqttClient?.unsubscribe(topic)
                } catch (_: Exception) {}
            }
            mqttClient?.disconnect()
            mqttClient?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Disconnect error: ${e.message}")
        } finally {
            isConnected = false
            mqttClient = null
            currentTopic = null
            onConnectionChanged?.invoke(false)
        }
    }

    enum class DeviceRole {
        PRIMARY, SECONDARY
    }

    companion object {
        private const val TAG = "MqttManager"
        private const val BROKER_URL = "tcp://broker.hivemq.com:1883"
        private const val TOPIC_PREFIX = "notisync/room/"
        private const val CONNECTION_TIMEOUT = 15
        private const val KEEP_ALIVE_INTERVAL = 30
        private const val QOS_AT_LEAST_ONCE = 1
        private const val MSG_TYPE_NOTIFICATION = "notification"
        private const val MAX_RETRY_ATTEMPTS = 5
        private const val RETRY_BASE_DELAY_MS = 2000L
    }
}
