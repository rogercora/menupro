package com.menupro.mesadigital.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.menupro.mesadigital.data.local.AuthDataStore
import com.menupro.mesadigital.kiosk.DeviceAdminReceiver
import com.menupro.mesadigital.network.ApiClient
import com.menupro.mesadigital.network.RealtimeClient
import com.menupro.mesadigital.repository.AuthRepository
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import com.menupro.mesadigital.ui.i18n.LocalAppLocale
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

    @Inject
    lateinit var apiClient: ApiClient

    @Inject
    lateinit var authRepository: AuthRepository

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
            val savedServer = authDataStore.getCustomServerUrl()
            if (!savedServer.isNullOrBlank()) {
                apiClient.setCustomServerUrl(savedServer)
                realtimeClient.setCustomServerUrl(savedServer)
            }
            val savedToken = authDataStore.getToken()
            val savedProfile = authDataStore.getUserProfile()
            if (savedToken.isNullOrBlank()) {
                AppLocaleManager.applyDeviceDefault()
            } else {
                authDataStore.getStoreLocale()?.let {
                    AppLocaleManager.update(it.copy(customerEnglishOverride = false))
                }
                if (savedProfile != "super_admin" && savedProfile != "admin_rede") {
                    authRepository.syncStoreSettings()
                }
            }
        }

        lifecycleScope.launch {
            realtimeClient.events.collectLatest { event ->
                if (event.type == "settings_updated" &&
                    currentProfile != "super_admin" &&
                    currentProfile != "admin_rede"
                ) {
                    authRepository.syncStoreSettings()
                }
            }
        }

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
            val appLocale by AppLocaleManager.state.collectAsState()
            CompositionLocalProvider(LocalAppLocale provides appLocale) {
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    devicePolicyManager.setLockTaskFeatures(
                        adminComponentName,
                        DevicePolicyManager.LOCK_TASK_FEATURE_NONE
                    )
                }
                listOf(
                    UserManager.DISALLOW_SAFE_BOOT,
                    UserManager.DISALLOW_FACTORY_RESET,
                    UserManager.DISALLOW_ADD_USER,
                    UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA
                ).forEach { restriction ->
                    devicePolicyManager.addUserRestriction(adminComponentName, restriction)
                }
                startLockTask()
                Timber.d("Hardened Kiosk mode activated")
            } catch (e: Exception) {
                Timber.e(e, "Failed to start kiosk mode")
            }
        }
    }

    fun exitKioskMode() {
        if (isDeviceOwner()) {
            try {
                stopLockTask()
                listOf(
                    UserManager.DISALLOW_SAFE_BOOT,
                    UserManager.DISALLOW_FACTORY_RESET,
                    UserManager.DISALLOW_ADD_USER,
                    UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA
                ).forEach { restriction ->
                    devicePolicyManager.clearUserRestriction(adminComponentName, restriction)
                }
                Timber.d("Kiosk mode exited by authorized staff")
            } catch (e: Exception) {
                Timber.e(e, "Failed to exit kiosk mode")
            }
        }
    }

    fun isKioskDeviceOwner(): Boolean = isDeviceOwner()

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
                    AppLocaleManager.t("Use os botões na tela para navegar", "Use the on-screen buttons to navigate"),
                    Toast.LENGTH_SHORT
                ).show()
            }
            backPressCount == 2 -> {
                Toast.makeText(
                    this,
                    AppLocaleManager.t("Tentativa de saída detectada", "Exit attempt detected"),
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
            AppLocaleManager.t("Alerta de segurança enviado ao garçom", "Security alert sent to staff"),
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

        lifecycleScope.launch {
            apiClient.createSecurityAlert(
                mesaNumero = currentTableNumber.takeIf { it > 0 },
                tabletId = currentTableId.takeIf { it != "unknown" },
                tipo = reason,
                nivel = if (reason == "home_button") "critico" else "atencao",
                descricao = "Tentativa de saída do Modo Kiosk detectada ($reason)."
            )
        }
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
