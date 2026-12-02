package com.genjur.analisa

import android.app.*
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
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.genjur.analisa.analysis.VisualFrame
import com.genjur.analisa.analysis.VisualPriceActionAnalyzer
import kotlin.math.max

class ChartCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var worker: HandlerThread? = null
    private var lastAnalysisAt = 0L
    private val analyzer = VisualPriceActionAnalyzer()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            else @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        if (resultCode != Activity.RESULT_OK || data == null) {
            saveNeutral("Izin tangkapan layar tidak tersedia")
            stopSelf()
            return START_NOT_STICKY
        }
        startCapture(resultCode, data)
        return START_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val density = metrics.densityDpi
            worker = HandlerThread("genjur-chart-capture").also { it.start() }
            val handler = Handler(worker!!.looper)
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            reader!!.setOnImageAvailableListener({ source ->
                val now = System.currentTimeMillis()
                if (now - lastAnalysisAt < 1200L) {
                    source.acquireLatestImage()?.close()
                    return@setOnImageAvailableListener
                }
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                lastAnalysisAt = now
                try { analyzeImage(image) } catch (_: Exception) { saveNeutral("Gagal membaca gambar chart") }
                finally { image.close() }
            }, handler)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopCapture()
                    stopSelf()
                }
            }, handler)
            display = projection?.createVirtualDisplay(
                "GENJUR Stockity Chart", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader!!.surface, null, handler
            )
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean(KEY_RUNNING, true).putString(KEY_STATUS, "MEMBACA CHART STOCKITY").apply()
        } catch (e: Exception) {
            saveNeutral("Gagal memulai capture: ${e.javaClass.simpleName}")
            stopCapture()
            stopSelf()
        }
    }

    private fun analyzeImage(image: Image) {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val paddedWidth = rowStride / pixelStride
        val full = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(plane.buffer)
        val screen = Bitmap.createBitmap(full, 0, 0, image.width, image.height)
        full.recycle()
        // Stockity chart plot area: ignore account header, controls, price axis and trade buttons.
        val left = (screen.width * 0.015f).toInt().coerceAtLeast(0)
        val right = (screen.width * 0.985f).toInt().coerceAtMost(screen.width)
        val top = (screen.height * 0.17f).toInt().coerceAtLeast(0)
        val bottom = (screen.height * 0.64f).toInt().coerceAtMost(screen.height)
        if (right - left < 30 || bottom - top < 30) {
            screen.recycle()
            saveNeutral("Area chart tidak ditemukan")
            return
        }
        val chart = Bitmap.createBitmap(screen, left, top, right - left, bottom - top)
        screen.recycle()
        val pixels = IntArray(chart.width * chart.height)
        chart.getPixels(pixels, 0, chart.width, 0, 0, chart.width, chart.height)
        val result = analyzer.analyze(VisualFrame(chart.width, chart.height, pixels))
        chart.recycle()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_RUNNING, true)
            .putBoolean(KEY_RELIABLE, result.reliable)
            .putFloat(KEY_BUY, result.buy.toFloat())
            .putFloat(KEY_SELL, result.sell.toFloat())
            .putInt(KEY_BARS, result.detectedBars)
            .putString(KEY_STATUS, if (result.reliable) result.label else "WAIT • ${result.label}")
            .putString(KEY_DETAIL, result.detail)
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .apply()
    }

    private fun saveNeutral(message: String) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_RUNNING, false).putBoolean(KEY_RELIABLE, false)
            .putFloat(KEY_BUY, 50f).putFloat(KEY_SELL, 50f)
            .putString(KEY_STATUS, message).putString(KEY_DETAIL, "Belum ada pembacaan visual yang valid.")
            .apply()
    }

    private fun stopCapture() {
        try { display?.release() } catch (_: Exception) {}
        display = null
        try { reader?.setOnImageAvailableListener(null, null); reader?.close() } catch (_: Exception) {}
        reader = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        worker?.quitSafely()
        worker = null
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_RUNNING, false).apply()
    }

    private fun notification(): Notification {
        val channelId = "genjur_chart_capture"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "GENJUR Chart Reader", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("GENJUR membaca chart")
            .setContentText("Analisis visual Stockity sedang berjalan")
            .setOngoing(true).build()
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.genjur.analisa.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"
        const val PREFS = "genjur_visual_analysis"
        const val KEY_RUNNING = "running"
        const val KEY_RELIABLE = "reliable"
        const val KEY_BUY = "buy"
        const val KEY_SELL = "sell"
        const val KEY_BARS = "bars"
        const val KEY_STATUS = "status"
        const val KEY_DETAIL = "detail"
        const val KEY_UPDATED = "updated"
        private const val NOTIFICATION_ID = 41
    }
}
