/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.utils

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.RequiresApi
import com.owncloud.android.lib.common.utils.Log_OC
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Gainmap-preserving image decoding for UltraHDR JPEGs (and other HDR-capable formats
 * the platform decoder supports).
 *
 * The legacy [android.graphics.BitmapFactory] API silently discards the secondary gainmap
 * stream of an UltraHDR JPEG, producing an SDR [Bitmap] even on Android 14+. Using
 * [ImageDecoder] preserves the gainmap so that subsequent rendering on a window with
 * HDR color mode displays the image in extended range.
 *
 * A software-allocated bitmap is requested so the result can survive a
 * [Bitmap.compress] round-trip through the disk cache (the JPEG encoder on API 34+
 * re-emits the gainmap when [Bitmap.hasGainmap] is true, but only for non-HARDWARE
 * bitmaps).
 */
object HdrImageDecoding {

    private const val TAG = "HdrImageDecoding"

    @JvmStatic
    fun decodeFile(file: File): Bitmap? = decodeFile(file, NO_TARGET_SIZE, NO_TARGET_SIZE)

    @JvmStatic
    fun decodeFile(file: File, targetWidth: Int, targetHeight: Int): Bitmap? = if (isSupported()) {
        decodeOrNull(ImageDecoder.createSource(file), targetWidth, targetHeight)
    } else {
        null
    }

    @JvmStatic
    fun decodeBytes(bytes: ByteArray): Bitmap? = decodeBytes(bytes, NO_TARGET_SIZE, NO_TARGET_SIZE)

    @JvmStatic
    fun decodeBytes(bytes: ByteArray, targetWidth: Int, targetHeight: Int): Bitmap? = if (isSupported()) {
        decodeOrNull(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), targetWidth, targetHeight)
    } else {
        null
    }

    @JvmStatic
    fun decodeInputStream(stream: InputStream): Bitmap? = decodeInputStream(stream, NO_TARGET_SIZE, NO_TARGET_SIZE)

    @JvmStatic
    fun decodeInputStream(stream: InputStream, targetWidth: Int, targetHeight: Int): Bitmap? = if (isSupported()) {
        readBytesOrNull(stream)?.let { decodeBytes(it, targetWidth, targetHeight) }
    } else {
        null
    }

    private fun readBytesOrNull(stream: InputStream): ByteArray? = try {
        stream.readBytes()
    } catch (e: IOException) {
        Log_OC.e(TAG, "Failed to buffer input stream for ImageDecoder", e)
        null
    }

    @RequiresApi(Build.VERSION_CODES.P)
    @Suppress("TooGenericExceptionCaught")
    private fun decodeOrNull(source: ImageDecoder.Source, targetWidth: Int, targetHeight: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            applyTargetSize(decoder, info, targetWidth, targetHeight)
        }
    } catch (e: IOException) {
        Log_OC.e(TAG, "ImageDecoder failed (IO)", e)
        null
    } catch (e: ImageDecoder.DecodeException) {
        Log_OC.e(TAG, "ImageDecoder failed (decode)", e)
        null
    } catch (e: RuntimeException) {
        Log_OC.e(TAG, "ImageDecoder failed (runtime)", e)
        null
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun applyTargetSize(
        decoder: ImageDecoder,
        info: ImageDecoder.ImageInfo,
        targetWidth: Int,
        targetHeight: Int
    ) {
        if (targetWidth <= 0 || targetHeight <= 0) {
            return
        }
        val srcWidth = info.size.width
        val srcHeight = info.size.height
        if (srcWidth <= targetWidth && srcHeight <= targetHeight) {
            return
        }
        val scale = minOf(
            targetWidth.toFloat() / srcWidth,
            targetHeight.toFloat() / srcHeight
        )
        val scaledWidth = (srcWidth * scale).toInt().coerceAtLeast(1)
        val scaledHeight = (srcHeight * scale).toInt().coerceAtLeast(1)
        decoder.setTargetSize(scaledWidth, scaledHeight)
    }

    @JvmStatic
    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    /**
     * Convenience for callers that want one log line confirming the gainmap survived
     * the decode. No-op on API levels below 34 where [Bitmap.hasGainmap] does not exist.
     */
    @JvmStatic
    fun hasGainmapSafe(bitmap: Bitmap?): Boolean =
        bitmap != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()

    private const val NO_TARGET_SIZE = 0
}
