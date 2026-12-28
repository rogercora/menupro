package com.menupro.mesadigital.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class CompressedImage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val contentType: String = "image/webp"
)

object ImageCompressor {
    private const val DEFAULT_MAX_DIMENSION = 600
    private const val INITIAL_QUALITY = 75
    private const val FALLBACK_QUALITY = 60
    private const val TARGET_MAX_BYTES = 120 * 1024 // 120 KB target; kiosk WebP is usually 25-50 KB

    fun compressUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = DEFAULT_MAX_DIMENSION
    ): CompressedImage? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: return null

        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
        }

        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val rotationDegrees = readExifRotation(context, uri)
        val oriented = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }

        return try {
            compressBitmap(oriented, maxDimension)
        } finally {
            oriented.recycle()
        }
    }

    fun compressBitmap(
        bitmap: Bitmap,
        maxDimension: Int = DEFAULT_MAX_DIMENSION
    ): CompressedImage {
        val scaled = scaleDownIfNeeded(bitmap, maxDimension)
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

        var bytes = encode(scaled, format, INITIAL_QUALITY)
        if (bytes.size > TARGET_MAX_BYTES) {
            bytes = encode(scaled, format, FALLBACK_QUALITY)
        }

        val result = CompressedImage(
            bytes = bytes,
            width = scaled.width,
            height = scaled.height,
            contentType = "image/webp"
        )
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return result
    }

    private fun encode(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int): ByteArray {
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(format, quality, out)
            out.toByteArray()
        }
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDimension: Int): Bitmap {
        val largestSide = max(source.width, source.height)
        if (largestSide <= maxDimension) return source

        val scale = maxDimension.toFloat() / largestSide.toFloat()
        val targetWidth = (source.width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var inSampleSize = 1
        val largestSide = max(width, height)
        while ((largestSide / inSampleSize) > maxDimension * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun readExifRotation(context: Context, uri: Uri): Float {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
    }
}

