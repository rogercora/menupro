package com.menupro.mesadigital.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.data.mqtt.MqttManager
import com.menupro.mesadigital.kiosk.DeviceAdminReceiver
import com.menupro.mesadigital.ui.navigation.MesaDigitalNavHost
import com.menupro.mesadigital.ui.theme.MesaDigitalTheme
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authDataStore: AuthDataStore
    
    @Inject
    lateinit var mqttManager: MqttManager
    
    // Kiosk mode tracking
    private var backPressCount = 0
    private var lastBackPressTime = 0L
    private val BACK_PRESS_THRESHOLD = 3
    private val BACK_PRESS_WINDOW_MS = 2000L // 2 seconds
    
    // Current table info (set when in kiosk mode)
    private var currentTableId: String = "unknown"
    private var currentTableNumber: Int = 0
    
    // Device Policy Manager for kiosk
    private val devicePolicyManager: DevicePolicyManager by lazy {
        getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    }
    
    private val adminComponentName: ComponentName by lazy {
        ComponentName(this, DeviceAdminReceiver::class.java)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        
        // Start lock task mode if device owner
        startKioskModeIfOwner()
        
        setContent {
            MesaDigitalTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainContent(authDataStore = authDataStore)
                }
            }
        }
    }
    
    /**
     * Set the current table info for security alerts.
     * Called when the app is configured for a specific table.
     */
    fun setTableInfo(tableId: String, tableNumber: Int) {
        currentTableId = tableId
        currentTableNumber = tableNumber
    }
    
    private fun startKioskModeIfOwner() {
        if (isDeviceOwner()) {
            try {
                // Set this app as a lock task package
                devicePolicyManager.setLockTaskPackages(
                    adminComponentName,
                    arrayOf(packageName)
                )
                // Start lock task mode
                startLockTask()
                Timber.d("Kiosk mode activated")
            } catch (e: Exception) {
                Timber.e(e, "Failed to start kiosk mode")
            }
        }
    }
    
    private fun isDeviceOwner(): Boolean {
        return devicePolicyManager.isDeviceOwnerApp(packageName)
    }
    
    // Kiosk Mode: Intercept back button
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val currentTime = System.currentTimeMillis()
        
        // Reset counter if too much time has passed
        if (currentTime - lastBackPressTime > BACK_PRESS_WINDOW_MS) {
            backPressCount = 0
        }
        
        backPressCount++
        lastBackPressTime = currentTime
        
        when {
            backPressCount == 1 -> {
                // First press: show educational message
                Toast.makeText(
                    this,
                    "Use os botoes na tela para navegar",
                    Toast.LENGTH_SHORT
                ).show()
            }
            backPressCount == 2 -> {
                // Second press: warning
                Toast.makeText(
                    this,
                    "Tentativa de saida detectada",
                    Toast.LENGTH_SHORT
                ).show()
            }
            backPressCount >= BACK_PRESS_THRESHOLD -> {
                // Multiple presses: alert staff
                triggerSecurityAlert("back_button")
                backPressCount = 0
            }
        }
        
        // Don't call super - block back navigation in kiosk mode
    }
    
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // User pressed Home or Recent Apps
        if (isDeviceOwner()) {
            Timber.w("User attempted to leave app via Home/Recent")
            triggerSecurityAlert("home_button")
        }
    }
    
    private fun triggerSecurityAlert(reason: String) {
        Timber.w("Security alert triggered: $reason")
        Toast.makeText(
            this,
            "Alerta de seguranca enviado ao garcom",
            Toast.LENGTH_LONG
        ).show()
        
        // Send alert via MQTT to waiter tablet
        mqttManager.publishTableAlert(
            tableId = currentTableId,
            tableNumber = currentTableNumber,
            reason = reason
        )
    }
    
    override fun onDestroy() {
        super.onDestroy()
        // Stop lock task if we're the device owner
        if (isDeviceOwner()) {
            try {
                stopLockTask()
            } catch (e: Exception) {
                Timber.e(e, "Failed to stop lock task")
            }
        }
    }
}

@Composable
private fun MainContent(authDataStore: AuthDataStore) {
    val isLoggedIn by authDataStore.isLoggedIn.collectAsState(initial = null)
    
    when (isLoggedIn) {
        null -> {
            // Loading state
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
        true -> {
            // User is logged in, go to main app
            MesaDigitalNavHost(startWithLogin = false)
        }
        false -> {
            // User not logged in, show login
            MesaDigitalNavHost(startWithLogin = true)
        }
    }
}
