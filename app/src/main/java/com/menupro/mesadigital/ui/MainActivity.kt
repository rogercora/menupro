package com.menupro.mesadigital.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.menupro.mesadigital.ui.navigation.MesaDigitalNavHost
import com.menupro.mesadigital.ui.theme.MesaDigitalTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        
        setContent {
            MesaDigitalTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MesaDigitalNavHost()
                }
            }
        }
    }
    
    // Kiosk Mode: Intercept back button
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // In kiosk mode, don't allow back navigation
        // TODO: Implement kiosk mode detection and alert trigger
        // For now, do nothing (block back button)
    }
}
