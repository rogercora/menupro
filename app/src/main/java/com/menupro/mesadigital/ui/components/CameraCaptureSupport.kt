package com.menupro.mesadigital.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.menupro.mesadigital.ui.i18n.AppLocaleManager
import java.io.File
import java.util.UUID

/**
 * Reusable Compose helper that creates temporary cache URIs via FileProvider,
 * checks/requests the runtime CAMERA permission cleanly, and delivers the
 * captured Uri or a localized inline error message.
 */
@Composable
fun rememberCameraCaptureLauncher(
    onCaptured: (Uri) -> Unit,
    onError: (String) -> Unit
): () -> Unit {
    val context = LocalContext.current
    var pendingUri by remember { mutableStateOf<Uri?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingUri
        pendingUri = null
        if (success && uri != null) {
            onCaptured(uri)
        }
    }

    fun launchCameraCapture() {
        val uri = createTempPhotoUri(context)
        if (uri == null) {
            onError(
                AppLocaleManager.t(
                    "Não foi possível preparar a câmera neste dispositivo.",
                    "Could not prepare camera capture on this device."
                )
            )
            return
        }
        pendingUri = uri
        runCatching { takePictureLauncher.launch(uri) }.onFailure {
            pendingUri = null
            onError(
                AppLocaleManager.t(
                    "Nenhuma câmera disponível. Use a Galeria.",
                    "No camera app available. Please use Gallery instead."
                )
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            onError(
                AppLocaleManager.t(
                    "Permissão de câmera negada. Use a Galeria ou libere nas configurações.",
                    "Camera permission denied. Use Gallery or allow access in settings."
                )
            )
        }
    }

    return remember(context) {
        {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                launchCameraCapture()
            } else {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }
}

private fun createTempPhotoUri(context: Context): Uri? = runCatching {
    val dir = File(context.cacheDir, "camera_photos").apply { mkdirs() }
    val file = File(dir, "capture_${UUID.randomUUID()}.jpg")
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}.getOrNull()

