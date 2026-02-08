package com.menupro.mesadigital.kiosk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.menupro.mesadigital.ui.MainActivity
import timber.log.Timber

/**
 * Boot Receiver to auto-start the app in kiosk mode.
 * Only works when app is set as device owner.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Timber.d("Boot completed, starting MesaDigital Pro")
            
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            
            context.startActivity(launchIntent)
        }
    }
}
