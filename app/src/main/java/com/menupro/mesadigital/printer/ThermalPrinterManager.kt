package com.menupro.mesadigital.printer

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class BluetoothDeviceInfo(
    val name: String,
    val address: String
)

sealed class PrintResult {
    data class Success(val message: String) : PrintResult()
    data class PreviewOnly(val message: String) : PrintResult()
    data class Failure(val error: String) : PrintResult()
}

@Singleton
class ThermalPrinterManager @Inject constructor(
    @ApplicationContext private val context: Context,
    val preferences: PrinterPreferences
) {
    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun listPairedBluetoothDevices(): Result<List<BluetoothDeviceInfo>> {
        if (!hasBluetoothConnectPermission()) {
            return Result.failure(SecurityException("Permissão de Bluetooth não concedida."))
        }
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = manager?.adapter
        if (adapter == null) {
            return Result.failure(IllegalStateException("Dispositivo sem adaptador Bluetooth."))
        }
        if (!adapter.isEnabled) {
            return Result.failure(IllegalStateException("Bluetooth desativado."))
        }
        val devices = adapter.bondedDevices.orEmpty().map { d ->
            BluetoothDeviceInfo(
                name = d.name ?: "Impressora BT",
                address = d.address
            )
        }
        return Result.success(devices)
    }

    suspend fun sendRawTcp(host: String, port: Int, bytes: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(host.isNotBlank()) { "Informe o IP da impressora." }
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host.trim(), port), 5000)
                    socket.soTimeout = 5000
                    val out = socket.getOutputStream()
                    out.write(bytes)
                    out.flush()
                }
            }
        }

    @SuppressLint("MissingPermission")
    suspend fun sendRawBluetooth(address: String, bytes: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasBluetoothConnectPermission()) {
                    throw SecurityException("Permissão BLUETOOTH_CONNECT não concedida.")
                }
                require(address.isNotBlank()) { "Selecione uma impressora Bluetooth pareada." }
                val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = manager?.adapter
                    ?: throw IllegalStateException("Adaptador Bluetooth indisponível.")
                val device = adapter.getRemoteDevice(address.trim())
                device.createRfcommSocketToServiceRecord(SPP_UUID).use { socket ->
                    socket.connect()
                    val out = socket.outputStream
                    out.write(bytes)
                    out.flush()
                }
            }
        }

    suspend fun printDocument(document: EscPosDocument): PrintResult {
        val cfg = preferences.getConfig()
        return when (cfg.connectionType) {
            PrinterConfig.MODE_TCP -> {
                if (cfg.tcpHost.isBlank()) {
                    return PrintResult.Failure("IP da impressora TCP não configurado. Acesse Admin > Impressora.")
                }
                sendRawTcp(cfg.tcpHost, cfg.tcpPort, document.bytes).fold(
                    onSuccess = {
                        PrintResult.Success("Enviado para ${cfg.tcpHost}:${cfg.tcpPort} (${document.bytes.size} bytes)")
                    },
                    onFailure = { err ->
                        PrintResult.Failure("Falha TCP (${cfg.tcpHost}:${cfg.tcpPort}): ${err.message}")
                    }
                )
            }
            PrinterConfig.MODE_BLUETOOTH -> {
                if (cfg.bluetoothAddress.isBlank()) {
                    return PrintResult.Failure("Impressora Bluetooth não selecionada. Acesse Admin > Impressora.")
                }
                sendRawBluetooth(cfg.bluetoothAddress, document.bytes).fold(
                    onSuccess = {
                        PrintResult.Success("Enviado via Bluetooth para ${cfg.bluetoothName.ifBlank { cfg.bluetoothAddress }}")
                    },
                    onFailure = { err ->
                        PrintResult.Failure("Falha Bluetooth: ${err.message}")
                    }
                )
            }
            else -> PrintResult.PreviewOnly(
                "Modo Pré-visualização ativo (${document.bytes.size} bytes ESC/POS prontos). Configure TCP/Bluetooth em Admin > Impressora para imprimir."
            )
        }
    }
}

