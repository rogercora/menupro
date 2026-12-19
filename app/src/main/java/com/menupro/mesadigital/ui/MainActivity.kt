package com.menupro.mesadigital.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.kiosk.DeviceAdminReceiver
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.ui.navigation.MesaDigitalNavHost
import com.menupro.mesadigital.ui.theme.MesaDigitalTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authDataStore: AuthDataStore

    @Inject
    lateinit var realtimeClient: RealtimeClient

    // Current user profile cached for kiosk back-button gating
    @Volatile
    private var currentProfile: String? = null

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

        lifecycleScope.launch {
            authDataStore.userProfile.collectLatest { profile ->
                currentProfile = profile
            }
        }

        // Intercept back button ONLY in Mesa/Kiosk mode (never trap staff roles)
        val kioskBackCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isKioskRestricted()) {
                    handleKioskBackPress()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, kioskBackCallback)

        // Start lock task mode if device owner
        startKioskModeIfOwner()

        setContent {
            MesaDigitalTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainContent()
                }
            }
        }
    }

    private fun isKioskRestricted(): Boolean {
        return isDeviceOwner() || currentProfile == "cliente_mesa"
    }

    /**
     * Set the current table info for security alerts.
     */
    fun setTableInfo(tableId: String, tableNumber: Int) {
        currentTableId = tableId
        currentTableNumber = tableNumber
    }

    private fun startKioskModeIfOwner() {
        if (isDeviceOwner()) {
            try {
                devicePolicyManager.setLockTaskPackages(
                    adminComponentName,
                    arrayOf(packageName)
                )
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

    private fun handleKioskBackPress() {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastBackPressTime > BACK_PRESS_WINDOW_MS) {
            backPressCount = 0
        }

        backPressCount++
        lastBackPressTime = currentTime

        when {
            backPressCount == 1 -> {
                Toast.makeText(
                    this,
                    "Use os botões na tela para navegar",
                    Toast.LENGTH_SHORT
                ).show()
            }
            backPressCount == 2 -> {
                Toast.makeText(
                    this,
                    "Tentativa de saída detectada",
                    Toast.LENGTH_SHORT
                ).show()
            }
            backPressCount >= BACK_PRESS_THRESHOLD -> {
                triggerSecurityAlert("back_button")
                backPressCount = 0
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isDeviceOwner()) {
            Timber.w("User attempted to leave app via Home/Recent")
            triggerSecurityAlert("home_button")
        }
    }

    private fun triggerSecurityAlert(reason: String) {
        Timber.w("Security alert triggered: $reason")
        Toast.makeText(
            this,
            "Alerta de segurança enviado ao garçom",
            Toast.LENGTH_LONG
        ).show()

        realtimeClient.sendEvent(
            type = "security_alert",
            payload = mapOf(
                "tableId" to currentTableId,
                "tableNumber" to currentTableNumber.toString(),
                "reason" to reason
            )
        )
    }

    override fun onDestroy() {
        super.onDestroy()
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
private fun MainContent() {
    MesaDigitalNavHost(startWithLogin = true, startRoute = null)
}
