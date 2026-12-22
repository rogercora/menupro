package com.menupro.mesadigital.printer

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.printerDataStore: DataStore<Preferences> by preferencesDataStore(name = "printer_prefs")

data class PrinterConfig(
    val connectionType: String = MODE_PREVIEW, // PREVIEW_ONLY, TCP, BLUETOOTH
    val tcpHost: String = "",
    val tcpPort: Int = 9100,
    val bluetoothAddress: String = "",
    val bluetoothName: String = "",
    val paperWidthCols: Int = 48, // 32 = 58mm, 48 = 80mm
    val storeHeader: String = "MESADIGITAL PRO",
    val footerMessage: String = "Obrigado pela preferencia!",
    val autoCut: Boolean = true
) {
    val paperLabel: String get() = if (paperWidthCols <= 32) "58mm" else "80mm"

    companion object {
        const val MODE_PREVIEW = "PREVIEW_ONLY"
        const val MODE_TCP = "TCP"
        const val MODE_BLUETOOTH = "BLUETOOTH"
    }
}

@Singleton
class PrinterPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val KEY_MODE = stringPreferencesKey("connection_type")
        private val KEY_TCP_HOST = stringPreferencesKey("tcp_host")
        private val KEY_TCP_PORT = intPreferencesKey("tcp_port")
        private val KEY_BT_ADDRESS = stringPreferencesKey("bt_address")
        private val KEY_BT_NAME = stringPreferencesKey("bt_name")
        private val KEY_COLS = intPreferencesKey("paper_cols")
        private val KEY_HEADER = stringPreferencesKey("store_header")
        private val KEY_FOOTER = stringPreferencesKey("footer_message")
        private val KEY_AUTO_CUT = booleanPreferencesKey("auto_cut")
    }

    val configFlow: Flow<PrinterConfig> = context.printerDataStore.data.map { prefs ->
        PrinterConfig(
            connectionType = prefs[KEY_MODE] ?: PrinterConfig.MODE_PREVIEW,
            tcpHost = prefs[KEY_TCP_HOST].orEmpty(),
            tcpPort = prefs[KEY_TCP_PORT] ?: 9100,
            bluetoothAddress = prefs[KEY_BT_ADDRESS].orEmpty(),
            bluetoothName = prefs[KEY_BT_NAME].orEmpty(),
            paperWidthCols = prefs[KEY_COLS] ?: 48,
            storeHeader = prefs[KEY_HEADER] ?: "MESADIGITAL PRO",
            footerMessage = prefs[KEY_FOOTER] ?: "Obrigado pela preferencia!",
            autoCut = prefs[KEY_AUTO_CUT] ?: true
        )
    }

    suspend fun getConfig(): PrinterConfig = configFlow.first()

    suspend fun saveConfig(config: PrinterConfig) {
        context.printerDataStore.edit { prefs ->
            prefs[KEY_MODE] = config.connectionType
            prefs[KEY_TCP_HOST] = config.tcpHost.trim()
            prefs[KEY_TCP_PORT] = config.tcpPort.coerceIn(1, 65535)
            prefs[KEY_BT_ADDRESS] = config.bluetoothAddress.trim()
            prefs[KEY_BT_NAME] = config.bluetoothName.trim()
            prefs[KEY_COLS] = if (config.paperWidthCols <= 32) 32 else 48
            prefs[KEY_HEADER] = config.storeHeader.trim().ifBlank { "MESADIGITAL PRO" }
            prefs[KEY_FOOTER] = config.footerMessage.trim()
            prefs[KEY_AUTO_CUT] = config.autoCut
        }
    }
}

