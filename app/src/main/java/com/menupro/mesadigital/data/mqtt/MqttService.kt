package com.menupro.mesadigital.data.mqtt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.menupro.mesadigital.BuildConfig
import com.menupro.mesadigital.R
import dagger.hilt.android.AndroidEntryPoint
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import timber.log.Timber
import javax.inject.Inject

/**
 * MQTT Service for real-time notifications.
 * Handles connection to the local MQTT broker and message distribution.
 * 
 * Topics:
 * - restaurant/{loja_id}/orders/new - New orders for kitchen
 * - restaurant/{loja_id}/orders/{order_id}/status - Order status updates
 * - restaurant/{loja_id}/table/{mesa_id}/alert - Security alerts from kiosk
 * - restaurant/{loja_id}/waiter/call - Waiter call requests
 */
@AndroidEntryPoint
class MqttService : Service() {

    private var mqttClient: MqttAsyncClient? = null
    private val persistence = MemoryPersistence()
    
    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "mqtt_service_channel"
        private const val NOTIFICATION_ID = 1001
        
        // Topic patterns
        const val TOPIC_ORDERS_NEW = "restaurant/+/orders/new"
        const val TOPIC_ORDER_STATUS = "restaurant/+/orders/+/status"
        const val TOPIC_TABLE_ALERT = "restaurant/+/table/+/alert"
        const val TOPIC_WAITER_CALL = "restaurant/+/waiter/call"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        connectToBroker()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        disconnectFromBroker()
        super.onDestroy()
    }

    private fun connectToBroker() {
        try {
            val brokerUrl = BuildConfig.MQTT_BROKER_URL
            val clientId = "mesa_${System.currentTimeMillis()}"
            
            mqttClient = MqttAsyncClient(brokerUrl, clientId, persistence)
            
            val options = MqttConnectOptions().apply {
                isCleanSession = true
                connectionTimeout = 10
                keepAliveInterval = 30
                isAutomaticReconnect = true
            }
            
            mqttClient?.setCallback(object : MqttCallback {
                override fun connectionLost(cause: Throwable?) {
                    Timber.e(cause, "MQTT connection lost")
                }

                override fun messageArrived(topic: String, message: MqttMessage) {
                    Timber.d("MQTT message: $topic -> ${String(message.payload)}")
                    handleMessage(topic, String(message.payload))
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) {
                    Timber.d("MQTT delivery complete")
                }
            })
            
            mqttClient?.connect(options, null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {
                    Timber.d("MQTT connected successfully")
                    subscribeToTopics()
                }

                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    Timber.e(exception, "MQTT connection failed")
                }
            })
            
        } catch (e: Exception) {
            Timber.e(e, "Error setting up MQTT client")
        }
    }

    private fun subscribeToTopics() {
        // Subscribe based on user profile (will be configured dynamically)
        // For now, subscribe to all topics
        val topics = arrayOf(
            TOPIC_ORDERS_NEW,
            TOPIC_ORDER_STATUS,
            TOPIC_TABLE_ALERT,
            TOPIC_WAITER_CALL
        )
        
        topics.forEach { topic ->
            try {
                mqttClient?.subscribe(topic, 1)
                Timber.d("Subscribed to: $topic")
            } catch (e: Exception) {
                Timber.e(e, "Error subscribing to $topic")
            }
        }
    }

    private fun handleMessage(topic: String, payload: String) {
        // TODO: Parse message and dispatch to appropriate handler
        // - New order -> KitchenViewModel
        // - Status update -> OrdersViewModel
        // - Alert -> WaiterViewModel
        // - Waiter call -> WaiterViewModel
        
        when {
            topic.contains("/orders/new") -> {
                // New order received
                Timber.d("New order: $payload")
            }
            topic.contains("/status") -> {
                // Order status changed
                Timber.d("Order status update: $payload")
            }
            topic.contains("/alert") -> {
                // Security alert from table
                Timber.d("Security alert: $payload")
            }
            topic.contains("/waiter/call") -> {
                // Customer called waiter
                Timber.d("Waiter call: $payload")
            }
        }
    }

    private fun disconnectFromBroker() {
        try {
            mqttClient?.disconnect()
            mqttClient?.close()
            Timber.d("MQTT disconnected")
        } catch (e: Exception) {
            Timber.e(e, "Error disconnecting MQTT")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "MesaDigital Sync",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Sincronização em tempo real"
            }
            
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("MesaDigital Pro")
            .setContentText("Sincronizando pedidos...")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    /**
     * Publish a message to a topic.
     * Used to send alerts, order updates, etc.
     */
    fun publish(topic: String, message: String, qos: Int = 1) {
        try {
            val mqttMessage = MqttMessage(message.toByteArray()).apply {
                this.qos = qos
                isRetained = false
            }
            mqttClient?.publish(topic, mqttMessage)
            Timber.d("Published to $topic: $message")
        } catch (e: Exception) {
            Timber.e(e, "Error publishing to $topic")
        }
    }
}
