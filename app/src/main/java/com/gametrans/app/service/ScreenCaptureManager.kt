package com.gametrans.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class ScreenCaptureManager(
    private val context: Context,
    private val onProjectionStopped: () -> Unit
) {
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            release()
            onProjectionStopped()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            resize(width, height)
        }
    }

    fun initProjection(resultCode: Int, data: Intent): Boolean {
        return try {
            val metrics = DisplayMetrics()
            val windowManager = context.getSystemService(WindowManager::class.java)
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            val manager = context.getSystemService(MediaProjectionManager::class.java)
            val projection = manager.getMediaProjection(resultCode, data) ?: return false
            mediaProjection = projection
            projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

            val reader = createReader(metrics.widthPixels, metrics.heightPixels)
            imageReader = reader
            virtualDisplay = projection.createVirtualDisplay(
                "GameTransCapture",
                metrics.widthPixels,
                metrics.heightPixels,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                null
            )
            if (virtualDisplay != null) true else {
                release()
                false
            }
        } catch (e: Exception) {
            Log.w("GameTransCapture", "Screen capture could not start", e)
            release()
            false
        }
    }

    fun resize(width: Int, height: Int) {
        val display = virtualDisplay ?: return
        val previous = imageReader ?: return
        if (width <= 0 || height <= 0 || (width == previous.width && height == previous.height)) return

        try {
            val replacement = createReader(width, height)
            try {
                display.resize(width, height, context.resources.displayMetrics.densityDpi)
                display.surface = replacement.surface
            } catch (e: Exception) {
                replacement.close()
                throw e
            }
            imageReader = replacement
            synchronized(previous) { previous.close() }
        } catch (e: Exception) {
            Log.w("GameTransCapture", "Screen capture could not resize", e)
            release()
            onProjectionStopped()
        }
    }

    @SuppressLint("WrongConstant")
    private fun createReader(width: Int, height: Int): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)

    fun discardQueuedFrames() {
        val reader = imageReader ?: return
        synchronized(reader) { reader.acquireLatestImage()?.close() }
    }

    suspend fun captureScreen(): Bitmap? {
        val reader = imageReader ?: return null
        return withContext(Dispatchers.Default) {
            repeat(5) {
                try {
                    synchronized(reader) {
                        reader.acquireLatestImage()?.use { image ->
                            val plane = image.planes[0]
                            val paddedWidth = plane.rowStride / plane.pixelStride
                            val bitmap = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
                            try {
                                plane.buffer.rewind()
                                bitmap.copyPixelsFromBuffer(plane.buffer)
                                if (paddedWidth == image.width) return@withContext bitmap
                                return@withContext Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
                                    .also { bitmap.recycle() }
                            } catch (e: Exception) {
                                bitmap.recycle()
                                throw e
                            }
                        }
                    }
                } catch (e: IllegalStateException) {
                    return@withContext null
                } catch (e: RuntimeException) {
                    Log.w("GameTransCapture", "Could not read screen frame", e)
                    return@withContext null
                }
                delay(40)
            }
            null
        }
    }

    fun release() {
        val projection = mediaProjection
        mediaProjection = null
        projection?.unregisterCallback(projectionCallback)
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.let { reader -> synchronized(reader) { reader.close() } }
        imageReader = null
        projection?.stop()
    }
}
