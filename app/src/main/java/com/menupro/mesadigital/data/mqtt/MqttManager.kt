package com.menupro.mesadigital.data.mqtt

import android.content.Context
import com.menupro.mesadigital.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * MQTT Manager for real-time communication.
 * Singleton that handles MQTT connection and message distribution.
 */
@Singleton
class MqttManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private var mqttClient: MqttAsyncClient? = null
    private val persistence = MemoryPersistence()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    
    private var lojaId: String = "00000000-0000-0000-0000-000000000001" // Default loja
    private var isConnected = false
    
    // Event flows for different message types
    private val _newOrderEvents = MutableSharedFlow<NewOrderEvent>()
    val newOrderEvents: SharedFlow<NewOrderEvent> = _newOrderEvents.asSharedFlow()
    
    private val _orderStatusEvents = MutableSharedFlow<OrderStatusEvent>()
    val orderStatusEvents: SharedFlow<OrderStatusEvent> = _orderStatusEvents.asSharedFlow()
    
    private val _tableAlertEvents = MutableSharedFlow<TableAlertEvent>()
    val tableAlertEvents: SharedFlow<TableAlertEvent> = _tableAlertEvents.asSharedFlow()
    
    private val _waiterCallEvents = MutableSharedFlow<WaiterCallEvent>()
    val waiterCallEvents: SharedFlow<WaiterCallEvent> = _waiterCallEvents.asSharedFlow()
    
    private val json = Json { 
        ignoreUnknownKeys = true 
        isLenient = true
    }
    
    /**
     * Initialize and connect to the MQTT broker.
     */
    fun connect(lojaId: String? = null) {
        lojaId?.let { this.lojaId = it }
        
        if (isConnected) {
            Timber.d("MQTT already connected")
            return
        }
        
        scope.launch {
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
                        isConnected = false
                    }

                    override fun messageArrived(topic: String, message: MqttMessage) {
                        val payload = String(message.payload)
                        Timber.d("MQTT message: $topic -> $payload")
                        handleMessage(topic, payload)
                    }

                    override fun deliveryComplete(token: IMqttDeliveryToken?) {
                        Timber.d("MQTT delivery complete")
                    }
                })
                
                mqttClient?.connect(options, null, object : IMqttActionListener {
                    override fun onSuccess(asyncActionToken: IMqttToken?) {
                        Timber.d("MQTT connected successfully")
                        isConnected = true
                        subscribeToTopics()
                    }

                    override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                        Timber.e(exception, "MQTT connection failed")
                        isConnected = false
                    }
                })
                
            } catch (e: Exception) {
                Timber.e(e, "Error setting up MQTT client")
            }
        }
    }
    
    /**
     * Disconnect from the MQTT broker.
     */
    fun disconnect() {
        try {
            mqttClient?.disconnect()
            mqttClient?.close()
            isConnected = false
            Timber.d("MQTT disconnected")
        } catch (e: Exception) {
            Timber.e(e, "Error disconnecting MQTT")
        }
    }
    
    private fun subscribeToTopics() {
        val topics = arrayOf(
            "restaurant/$lojaId/orders/new",
            "restaurant/$lojaId/orders/+/status",
            "restaurant/$lojaId/table/+/alert",
            "restaurant/$lojaId/waiter/call"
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
        scope.launch {
            try {
                when {
                    topic.contains("/orders/new") -> {
                        val event = json.decodeFromString<NewOrderEvent>(payload)
                        _newOrderEvents.emit(event)
                    }
                    topic.contains("/status") -> {
                        val event = json.decodeFromString<OrderStatusEvent>(payload)
                        _orderStatusEvents.emit(event)
                    }
                    topic.contains("/alert") -> {
                        val event = json.decodeFromString<TableAlertEvent>(payload)
                        _tableAlertEvents.emit(event)
                    }
                    topic.contains("/waiter/call") -> {
                        val event = json.decodeFromString<WaiterCallEvent>(payload)
                        _waiterCallEvents.emit(event)
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "Error parsing MQTT message: $payload")
            }
        }
    }
    
    // ==================== PUBLISH METHODS ====================
    
    /**
     * Publish a new order event (called when order is created).
     */
    fun publishNewOrder(orderId: String, tableNumber: Int?, customerName: String, total: Double) {
        val event = NewOrderEvent(
            orderId = orderId,
            tableNumber = tableNumber,
            customerName = customerName,
            total = total,
            timestamp = System.currentTimeMillis()
        )
        publish("restaurant/$lojaId/orders/new", json.encodeToString(event))
    }
    
    /**
     * Publish order status change (called when kitchen updates status).
     */
    fun publishOrderStatus(orderId: String, status: String, tableNumber: Int?) {
        val event = OrderStatusEvent(
            orderId = orderId,
            status = status,
            tableNumber = tableNumber,
            timestamp = System.currentTimeMillis()
        )
        publish("restaurant/$lojaId/orders/$orderId/status", json.encodeToString(event))
    }
    
    /**
     * Publish security alert from kiosk (called when user tries to exit).
     */
    fun publishTableAlert(tableId: String, tableNumber: Int, reason: String) {
        val event = TableAlertEvent(
            tableId = tableId,
            tableNumber = tableNumber,
            reason = reason,
            timestamp = System.currentTimeMillis()
        )
        publish("restaurant/$lojaId/table/$tableId/alert", json.encodeToString(event))
    }
    
    /**
     * Publish waiter call request (called when customer requests waiter).
     */
    fun publishWaiterCall(tableId: String, tableNumber: Int, reason: String) {
        val event = WaiterCallEvent(
            tableId = tableId,
            tableNumber = tableNumber,
            reason = reason,
            timestamp = System.currentTimeMillis()
        )
        publish("restaurant/$lojaId/waiter/call", json.encodeToString(event))
    }
    
    private fun publish(topic: String, message: String, qos: Int = 1) {
        if (!isConnected) {
            Timber.w("MQTT not connected, cannot publish to $topic")
            return
        }
        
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

// ==================== EVENT DATA CLASSES ====================

@Serializable
data class NewOrderEvent(
    val orderId: String,
    val tableNumber: Int? = null,
    val customerName: String,
    val total: Double,
    val timestamp: Long
)

@Serializable
data class OrderStatusEvent(
    val orderId: String,
    val status: String,
    val tableNumber: Int? = null,
    val timestamp: Long
)

@Serializable
data class TableAlertEvent(
    val tableId: String,
    val tableNumber: Int,
    val reason: String,
    val timestamp: Long
)

@Serializable
data class WaiterCallEvent(
    val tableId: String,
    val tableNumber: Int,
    val reason: String,
    val timestamp: Long
)
