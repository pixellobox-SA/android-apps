package za.co.pixello.spark

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * Keeps a live, half-resolution mirror of the screen and hands out the latest frame on request.
 * Android asks the user once ("Start recording or casting?") per session.
 */
class ScreenGrabber(private val ctx: Context, private val onLost: () -> Unit) {
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var latest: Image? = null
    private val lock = Any()
    private val thread = HandlerThread("spark-grab").apply { start() }
    private val handler = Handler(thread.looper)

    val active get() = projection != null

    fun start(resultCode: Int, data: Intent) {
        stop()
        val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
        val proj = mpm.getMediaProjection(resultCode, data) ?: return
        projection = proj
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                releaseParts()
                projection = null
                onLost()
            }
        }, handler)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (ctx.getSystemService(WindowManager::class.java)).defaultDisplay.getRealMetrics(metrics)
        val w = (metrics.widthPixels / 2) and 1.inv()
        val h = (metrics.heightPixels / 2) and 1.inv()

        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        r.setOnImageAvailableListener({ ir ->
            val img = try { ir.acquireLatestImage() } catch (e: Exception) { null }
            if (img != null) synchronized(lock) {
                latest?.close()
                latest = img
            }
        }, handler)
        reader = r
        display = proj.createVirtualDisplay("spark-eyes", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
    }

    /** Latest screen frame, or null if nothing has been captured yet. */
    fun grab(): Bitmap? = synchronized(lock) {
        val img = latest ?: return null
        try {
            val plane = img.planes[0]
            val buf = plane.buffer
            buf.rewind()
            val rowPixels = plane.rowStride / plane.pixelStride
            val full = Bitmap.createBitmap(rowPixels, img.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(buf)
            if (rowPixels == img.width) full else Bitmap.createBitmap(full, 0, 0, img.width, img.height)
        } catch (e: Exception) {
            null
        }
    }

    private fun releaseParts() {
        display?.release(); display = null
        synchronized(lock) { latest?.close(); latest = null }
        reader?.close(); reader = null
    }

    fun stop() {
        val p = projection
        projection = null
        releaseParts()
        try { p?.stop() } catch (e: Exception) { }
    }

    fun shutdown() {
        stop()
        thread.quitSafely()
    }
}
