package com.menupro.mesadigital

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

@HiltAndroidApp
class MesaDigitalApp : Application() {

    override fun onCreate() {
        super.onCreate()
        
        // Initialize Timber for logging
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        
        Timber.d("MesaDigital Pro initialized")
        
        // Note: MQTT is initialized lazily when first accessed via Hilt injection
        // in Activities/ViewModels that need it
    }
}
