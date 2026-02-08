package com.menupro.mesadigital.kiosk

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import timber.log.Timber

/**
 * Device Admin Receiver for Kiosk Mode.
 * 
 * To enable as device owner (requires ADB on factory reset device):
 * adb shell dpm set-device-owner com.menupro.mesadigital/.kiosk.DeviceAdminReceiver
 */
class DeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Timber.d("Device Admin enabled")
        Toast.makeText(context, "Modo Kiosk ativado", Toast.LENGTH_SHORT).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Timber.d("Device Admin disabled")
    }

    override fun onLockTaskModeEntering(context: Context, intent: Intent, pkg: String) {
        super.onLockTaskModeEntering(context, intent, pkg)
        Timber.d("Entering lock task mode for package: $pkg")
    }

    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        super.onLockTaskModeExiting(context, intent)
        Timber.d("Exiting lock task mode")
    }

    companion object {
        fun getComponentName(context: Context) =
            android.content.ComponentName(context, DeviceAdminReceiver::class.java)
    }
}
