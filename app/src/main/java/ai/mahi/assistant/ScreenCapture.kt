package ai.mahi.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Screen frames as small JPEGs.
 * Android 11+: uses the Accessibility screenshot API (no extra prompt).
 * Android 8-10 (or fallback): uses MediaProjection after the user allows screen capture once.
 */
object ScreenCapture {
    private val exec = Executors.newSingleThreadExecutor()
    private val projLock = Any()
    @Volatile private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var vd: VirtualDisplay? = null
    private var pw = 0
    private var ph = 0
    @Volatile private var lastJpeg: ByteArray? = null

    @Suppress("DEPRECATION")
    fun startProjection(ctx: Context, mp: MediaProjection) {
        synchronized(projLock) {
            stop()
            val dm = DisplayMetrics()
            ctx.getSystemService(WindowManager::class.java)?.defaultDisplay?.getRealMetrics(dm)
            val w = dm.widthPixels / 2
            val h = dm.heightPixels / 2
            val dpi = max(1, dm.densityDpi / 2)
            if (w <= 0 || h <= 0) {
                try { mp.stop() } catch (_: Exception) {}
                return
            }
            pw = w; ph = h
            projection = mp
            try {
                mp.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { stop() }
                }, Handler(Looper.getMainLooper()))
                val r = ImageReader.newInstance(pw, ph, PixelFormat.RGBA_8888, 2)
                reader = r
                vd = mp.createVirtualDisplay("yasmin", pw, ph, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
            } catch (_: Exception) {
                stop()
            }
        }
    }

    fun stop() {
        synchronized(projLock) {
            try { vd?.release() } catch (_: Exception) {}
            try { reader?.close() } catch (_: Exception) {}
            try { projection?.stop() } catch (_: Exception) {}
            vd = null; reader = null; projection = null
        }
    }

    fun grabJpeg(): ByteArray? {
        val acc = YasminAccessibilityService.inst
        if (Build.VERSION.SDK_INT >= 30 && acc != null) {
            var out: ByteArray? = null
            val l = CountDownLatch(1)
            try {
                acc.takeScreenshot(Display.DEFAULT_DISPLAY, exec, object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                        try {
                            val hb = r.hardwareBuffer
                            var copy: Bitmap? = null
                            try {
                                val bmp = Bitmap.wrapHardwareBuffer(hb, r.colorSpace)
                                copy = bmp?.copy(Bitmap.Config.ARGB_8888, false)
                                out = copy?.let { toJpeg(it) }
                            } finally {
                                try { copy?.recycle() } catch (_: Exception) {}
                                try { hb.close() } catch (_: Exception) {}
                            }
                        } catch (_: Exception) {}
                        l.countDown()
                    }
                    override fun onFailure(errorCode: Int) { l.countDown() }
                })
                l.await(2, TimeUnit.SECONDS)
            } catch (_: Exception) {}
            if (out != null) { lastJpeg = out; return out }
        }
        return grabProjection() ?: lastJpeg
    }

    private fun grabProjection(): ByteArray? {
        synchronized(projLock) {
            val img = try { reader?.acquireLatestImage() } catch (_: Exception) { null } ?: return lastJpeg
            var full: Bitmap? = null
            var cropped: Bitmap? = null
            try {
                val p = img.planes[0]
                if (p.pixelStride <= 0 || pw <= 0 || ph <= 0) return lastJpeg
                val rowPad = p.rowStride - p.pixelStride * pw
                if (rowPad < 0) return lastJpeg
                val buf = p.buffer
                buf.rewind()
                val fullW = pw + rowPad / p.pixelStride
                if (buf.remaining() < fullW * ph * 4) return lastJpeg
                full = Bitmap.createBitmap(fullW, ph, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(buf)
                cropped = Bitmap.createBitmap(full, 0, 0, pw, ph)
                val j = toJpeg(cropped)
                lastJpeg = j
                return j
            } catch (_: Exception) {
                return lastJpeg
            } finally {
                try { cropped?.recycle() } catch (_: Exception) {}
                try { full?.recycle() } catch (_: Exception) {}
                try { img.close() } catch (_: Exception) {}
            }
        }
    }

    private fun toJpeg(b: Bitmap): ByteArray {
        val s = 800f / max(b.width, b.height)
        val sc = if (s < 1f) Bitmap.createScaledBitmap(b, max(1, (b.width * s).toInt()), max(1, (b.height * s).toInt()), true) else b
        return try {
            val o = ByteArrayOutputStream()
            sc.compress(Bitmap.CompressFormat.JPEG, 55, o)
            o.toByteArray()
        } finally {
            if (sc !== b) try { sc.recycle() } catch (_: Exception) {}
        }
    }
}
