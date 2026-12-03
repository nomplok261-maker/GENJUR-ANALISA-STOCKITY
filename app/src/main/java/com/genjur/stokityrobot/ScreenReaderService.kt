package com.genjur.stokityrobot

import android.app.Notification
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.os.Process
import android.app.PendingIntent
import android.app.Service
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
import com.google.mlkit.vision.common.InputImage
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reads only visible screen text using Android's user-approved MediaProjection.
 * It detects candle-like colored shapes conservatively, but does not convert pixels
 * into prices/timestamps or feed unverified values into SignalEngine.
 */
/**
 * Extract Stockity's two visible timers from the OCR frame.
 * Only the timer attached to its label is accepted; unrelated chart times are ignored.
 */
internal data class StockityVisibleTimers(
    val buyRemainingSeconds: Int,
    val expiryRemainingSeconds: Int
)

internal object StockityTimerParser {
    private fun secondsAfterLabel(text: String, label: Regex): Int? {
        val match = label.find(text) ?: return null
        val tail = text.substring(match.range.last + 1).take(48)
        val timer = Regex("""(?<!\\d)(\\d{1,2})\\s*[:.]\\s*(\\d{2})(?!\\d)""")
            .find(tail) ?: return null
        val minutes = timer.groupValues[1].toIntOrNull() ?: return null
        val seconds = timer.groupValues[2].toIntOrNull() ?: return null
        if (seconds !in 0..59 || minutes !in 0..10) return null
        return minutes * 60 + seconds
    }

    fun parse(text: String): StockityVisibleTimers? {
        val normalized = text.replace('：', ':').replace('。', '.')
        val buy = secondsAfterLabel(
            normalized,
            Regex("""(?i)waktu\\s+untuk\\s+membeli\\s*[:：-]?""")
        ) ?: return null
        val expiry = secondsAfterLabel(
            normalized,
            Regex("""(?i)(?:hingga\\s+)?kedaluwarsa\\s*[:：-]?""")
        ) ?: return null
        if (expiry <= buy) return null
        return StockityVisibleTimers(buy, expiry)
    }
}

class ScreenReaderService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var projectionCallback: MediaProjection.Callback? = null
    @Volatile private var captureActive = false
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val processing = AtomicBoolean(false)
    private val framePending = AtomicBoolean(false)
    private val retryScheduled = AtomicBoolean(false)
    private var lastProcessedAt = 0L
    private var lastAxisDebugSavedAt = 0L
    private var lastMarket: String? = null
    private var lastVisualDecisionMinute: Long = -1L
    private var lastVisualDecision: VisualSignalEngine.Decision? = null
    private var lastVisualBroadcastMinute: Long = -1L
    private var lastDirectionalSignalAt: Long = 0L
    private var pendingOutcomeIssuedAt: Long = 0L
    private var pendingOutcomeEntryAt: Long = 0L
    private var pendingOutcomeExpiryAt: Long = 0L
    private var pendingOutcomeDirection: String = ""
    // Require repeated agreement before publishing a visual count. A median alone
    // can alternate between two very different frame detections (for example 41/19).
    private val visualBarCountStabilizer = VisualBarCountStabilizer(requiredAgreement = 4)
    private val calibratedBarCountStabilizer = VisualBarCountStabilizer(requiredAgreement = 3, tolerance = 0)
    private val marketNameStabilizer = MarketNameStabilizer()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, notification("Menyiapkan pembacaan layar"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultData == null) {
            publishStatus(null, "Izin pembacaan layar tidak tersedia")
            stopSelf()
            return START_NOT_STICKY
        }
        // A fresh user-consent token may restart capture after Android or another
        // screen-capture app ended the previous MediaProjection session.
        releaseCapture(stopProjection = true)
        startCapture(resultCode, resultData)
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, resultData: Intent) {
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val maxCaptureDimension = AdaptiveDeviceProfile.maxCaptureDimension(
                activityManager.isLowRamDevice,
                activityManager.memoryClass
            )
            val captureSize = AdaptiveDeviceProfile.captureSize(
                metrics.widthPixels,
                metrics.heightPixels,
                maxCaptureDimension
            )
            val width = captureSize.width
            val height = captureSize.height
            val density = metrics.densityDpi

            worker = HandlerThread("GenjurScreenReader").also { it.start() }
            handler = Handler(worker!!.looper)
            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader!!.setOnImageAvailableListener({ reader -> processLatestFrame(reader) }, handler)
            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    captureActive = false
                    // Android revokes a projection when another capture session starts.
                    // Keep the foreground service alive; a fresh user grant is required.
                    releaseCapture(stopProjection = false)
                    publishStatus(null, "Sesi pembacaan layar dihentikan Android/aplikasi perekam • kembali ke GENJUR lalu aktifkan pemindaian lagi")
                }
            }
            projectionCallback = callback
            projection?.registerCallback(callback, handler)
            val reader = imageReader!!
            virtualDisplay = projection?.createVirtualDisplay(
                "GENJUR AI Screen Reader", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface, null, handler
            )
            captureActive = true
            publishStatus(null, "Pemindaian layar aktif • membaca nama market")
            // Request the first available frame explicitly. Some devices do not
            // deliver the initial ImageReader callback until the display changes.
            handler?.postDelayed({ processLatestFrame(reader) }, 350L)
        } catch (error: Exception) {
            captureActive = false
            releaseCapture(stopProjection = true)
            publishStatus(null, "Gagal memulai pembacaan layar • periksa izin lalu aktifkan ulang")
        }
    }

    private fun processLatestFrame(reader: ImageReader) {
        if (!processing.compareAndSet(false, true)) {
            // Do not drain/discard the newest frame while OCR is busy. Keep a
            // pending marker so the latest queued frame is processed afterwards.
            framePending.set(true)
            return
        }
        val now = System.currentTimeMillis()
        val waitMillis = 1200L - (now - lastProcessedAt)
        if (waitMillis > 0L) {
            processing.set(false)
            framePending.set(true)
            schedulePendingFrame(reader, waitMillis)
            return
        }
        val image = try { reader.acquireLatestImage() } catch (_: Exception) { null }
        if (image == null) {
            processing.set(false)
            if (framePending.get()) schedulePendingFrame(reader, 120L)
            return
        }
        lastProcessedAt = now
        val bitmap = try { imageToBitmap(image) } catch (_: Exception) { null } finally { image.close() }
        if (bitmap == null) {
            processing.set(false)
            if (framePending.get()) schedulePendingFrame(reader, 120L)
            return
        }
        // OCR completion callbacks and pixel analysis run on the dedicated reader
        // thread, never the main/UI thread. This keeps the floating panel responsive.
        val callbackExecutor = Executor { command ->
            val target = handler
            if (target == null || !target.post(command)) command.run()
        }
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener(callbackExecutor) { result ->
                try {
                    // Verify the foreground Android package, not visible brand text.
                    // Stockity's chart screen does not necessarily contain its name.
                    if (!hasUsageAccess() || !isStockityForeground()) {
                        lastMarket = null
                        visualBarCountStabilizer.reset()
                        calibratedBarCountStabilizer.reset()
                        marketNameStabilizer.add(null)
                        publishStatus(
                            null,
                            if (hasUsageAccess()) "Aplikasi Stockity tidak aktif • buka Stockity untuk mulai membaca"
                            else "Izin akses penggunaan aplikasi belum diberikan • aktifkan untuk mengenali Stockity",
                            0,
                            null,
                            emptyList()
                        )
                        return@addOnSuccessListener
                    }
                    // Stockity's market chip is displayed in the upper band, while the
                    // floating GENJUR panel can cover or confuse full-screen OCR. Read that
                    // band separately at 2x resolution, then merge its text with the full frame.
                    val marketChipText = readMarketChipText(bitmap)
                    // The focused Stockity chip is authoritative. Put it first so a stale
                    // market label accidentally read from the GENJUR overlay/full frame
                    // cannot win via findMarkets(). The full frame remains a fallback.
                    val marketOcrText = marketChipText + "\n" + result.text
                    val frameMarkets = MarketTextParser.findMarkets(marketOcrText)
                    val market = marketNameStabilizer.add(frameMarkets.firstOrNull())
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    val detection = ChartCandleDetector.detect(pixels, bitmap.width, bitmap.height)
                    // Anchor OCR bands to the candle plot actually detected in this frame.
                    // This changes label-search geometry only; candle ROI remains untouched.
                    val plotBounds = ChartPlotBounds.from(detection.bars)
                    val rawVisualBars = detection.bars.size
                    // Use only OCR labels physically located in the chart's right axis band.
                    // Calibration remains diagnostic until candle timing/timeframe are verified.
                    // Reuse one set of ML Kit text boxes for all three chart regions.
                    // This lets the status distinguish "OCR saw no text here" from
                    // "OCR saw text but the value parser rejected its format".
                    // Run a dedicated, enlarged OCR pass over the right-hand price axis.
                    // This crop excludes the floating GENJUR panel and most chart controls.
                    val axisRegion = ChartAxisOcrPreprocessor.preparePriceAxis(bitmap)
                    if (System.currentTimeMillis() - lastAxisDebugSavedAt >= 10_000L) {
                        try {
                            FileOutputStream(java.io.File(cacheDir, "genjur-axis-roi-latest.png")).use {
                                axisRegion.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                            }
                            lastAxisDebugSavedAt = System.currentTimeMillis()
                            android.util.Log.i("GENJUR_OCR", "ROI sumbu Y tersimpan: ${java.io.File(cacheDir, "genjur-axis-roi-latest.png").absolutePath}")
                        } catch (error: Exception) {
                            android.util.Log.w("GENJUR_OCR", "Gagal menyimpan ROI debug", error)
                        }
                    }
                    val axisOcr = try {
                        Tasks.await(recognizer.process(InputImage.fromBitmap(axisRegion.bitmap, 0)))
                    } finally {
                        axisRegion.bitmap.recycle()
                    }
                    val rawOcrLines = axisOcr.textBlocks.flatMap { block -> block.lines }.mapNotNull { line ->
                        val bounds = line.boundingBox ?: return@mapNotNull null
                        ChartPriceAxisOcrParser.OcrLine(
                            text = line.text,
                            left = axisRegion.left + (bounds.left / axisRegion.scale).toInt(),
                            top = axisRegion.top + (bounds.top / axisRegion.scale).toInt(),
                            right = axisRegion.left + (bounds.right / axisRegion.scale).toInt(),
                            bottom = axisRegion.top + (bounds.bottom / axisRegion.scale).toInt()
                        )
                    }
                    val axisLines = rawOcrLines
                    val priceBandLineCount = ChartPriceAxisOcrParser.searchRegionLineCount(axisLines, bitmap.width, bitmap.height)
                    val priceTicks = ChartPriceAxisOcrParser.parse(axisLines, bitmap.width, bitmap.height, plotBounds)
                    val priceCalibration = ChartPriceScaleCalibrator.calibrate(priceTicks)
                    val calibratedBars = priceCalibration?.let { calibration ->
                        detection.bars.mapNotNull { calibration.candleFrom(it) }
                    }.orEmpty()

                    val timeAxisLines = rawOcrLines.map { line ->
                        ChartTimeAxisOcrParser.OcrLine(line.text, line.left, line.top, line.right, line.bottom)
                    }
                    val timeBandLineCount = ChartTimeAxisOcrParser.searchRegionLineCount(timeAxisLines, bitmap.width, bitmap.height)
                    val timeTicks = ChartTimeAxisOcrParser.parse(timeAxisLines, bitmap.width, bitmap.height, plotBounds)
                    val timeCalibration = ChartTimeScaleCalibrator.calibrate(timeTicks)
                    val cadenceMinutes = timeCalibration?.estimateCadenceMinutes(detection.bars.map { it.centerX })

                    val timeframeLines = rawOcrLines.map { line ->
                        ChartTimeframeOcrParser.OcrLine(line.text, line.left, line.top, line.right, line.bottom)
                    }
                    val timeframeBandLineCount = ChartTimeframeOcrParser.searchRegionLineCount(timeframeLines, bitmap.width, bitmap.height)
                    val chartTimeframe = ChartTimeframeOcrParser.parse(timeframeLines, bitmap.width, bitmap.height, plotBounds)
                    val timeframeValidation = ChartTimeframeValidator.validate(chartTimeframe, cadenceMinutes)
                    if (market != null && market != lastMarket) {
                        lastVisualDecisionMinute = -1L
                        lastVisualDecision = null
                        lastVisualBroadcastMinute = -1L
                        lastDirectionalSignalAt = 0L
                        visualBarCountStabilizer.reset()
                        calibratedBarCountStabilizer.reset()
                    }
                    val visualBars = rawVisualBars
                    val calibratedBarCount = if (priceCalibration != null) {
                        calibratedBarCountStabilizer.add(calibratedBars.size)
                    } else {
                        calibratedBarCountStabilizer.reset()
                        0
                    }
                    val stableVisual = visualBars >= VisualSignalEngine.MIN_BARS
                    // Calculate one fresh snapshot per frame. Scores, factor descriptions,
                    // and contribution points all come from this exact same visual read.
                    val visualDecision = if (stableVisual) {
                        VisualSignalEngine.analyze(
                            detection.bars,
                            getSharedPreferences("visual_signal_settings", MODE_PRIVATE).getInt("threshold", 15)
                        )
                    } else null
                    val factorReadouts = visualDecision?.descriptions.orEmpty()
                    // Classify by the visible expiry candle body direction only.
                    // No price-axis OCR, OHLC extraction, or pixel-to-price calibration is required.
                    val nowForOutcome = System.currentTimeMillis()
                    if (pendingOutcomeIssuedAt > 0L &&
                        pendingOutcomeExpiryAt > 0L && nowForOutcome >= pendingOutcomeExpiryAt) {
                        val expiryCandle = detection.bars.maxByOrNull { it.centerX }
                        val result = if (expiryCandle != null && expiryCandle.confidence >= 0.68) {
                            TradeOutcomeEvaluator.evaluate(
                                pendingOutcomeDirection,
                                expiryCandle.openY,
                                expiryCandle.closeY
                            )
                        } else "TIDAK VALID"
                        sendBroadcast(Intent(FloatingPanelService.ACTION_NEW_SIGNAL).setPackage(packageName)
                            .putExtra(FloatingPanelService.EXTRA_OUTCOME_ISSUED_AT, pendingOutcomeIssuedAt)
                            .putExtra(FloatingPanelService.EXTRA_OUTCOME_RESULT, result))
                        pendingOutcomeIssuedAt = 0L
                        pendingOutcomeEntryAt = 0L
                        pendingOutcomeExpiryAt = 0L
                        pendingOutcomeDirection = ""
                    }
                    // Use Stockity's own visible purchase/expiry timers as the clock
                    // source. This aligns signal entry and expiry with the platform UI,
                    // rather than assuming the phone wall-clock shares Stockity's phase.
                    val stockityTimers = StockityTimerParser.parse(result.text)
                    val minuteInM5 = ((nowForOutcome / 60_000L) % 5L).toInt()
                    if (market != null &&
                        stockityTimers != null &&
                        stockityTimers.buyRemainingSeconds <= 60 &&
                        stockityTimers.expiryRemainingSeconds <= 120 &&
                        lastVisualBroadcastMinute != (nowForOutcome / 60_000L)) {
                        lastVisualBroadcastMinute = nowForOutcome / 60_000L
                        val issuedAt = nowForOutcome
                        val entryAt = nowForOutcome + stockityTimers.buyRemainingSeconds * 1000L
                        val expiryAt = nowForOutcome + stockityTimers.expiryRemainingSeconds * 1000L
                        var publishDecision = visualDecision
                        if (publishDecision != null && publishDecision.direction != "WAIT") {
                            if (lastDirectionalSignalAt > 0L && issuedAt - lastDirectionalSignalAt < 120_000L) {
                                publishDecision = publishDecision.copy(direction = "WAIT", reason = "Cooldown setelah sinyal sebelumnya")
                            } else {
                                lastDirectionalSignalAt = issuedAt
                            }
                        }
                        val waitReason = if (stableVisual) {
                            "Analisis belum menghasilkan skor valid"
                        } else {
                            "Data candle kurang: $visualBars dari minimal ${VisualSignalEngine.MIN_BARS} candle"
                        }
                        sendBroadcast(Intent(FloatingPanelService.ACTION_NEW_SIGNAL).setPackage(packageName)
                            .putExtra(FloatingPanelService.EXTRA_BUY_SCORE, publishDecision?.buy ?: -1)
                            .putExtra(FloatingPanelService.EXTRA_SELL_SCORE, publishDecision?.sell ?: -1)
                            .putExtra(FloatingPanelService.EXTRA_ISSUED_AT, issuedAt)
                            .putExtra(FloatingPanelService.EXTRA_ENTRY_AT, entryAt)
                            .putExtra(FloatingPanelService.EXTRA_EXPIRY_AT, expiryAt)
                            .putExtra(FloatingPanelService.EXTRA_REASON, publishDecision?.reason ?: waitReason)
                            .putExtra(FloatingPanelService.EXTRA_DIRECTION, publishDecision?.direction ?: "WAIT")
                            .putStringArrayListExtra(FloatingPanelService.EXTRA_VISUAL_CONTRIBUTIONS, ArrayList(publishDecision?.factors.orEmpty()))
                            .putStringArrayListExtra(FloatingPanelService.EXTRA_VISUAL_FACTORS, ArrayList(factorReadouts)))
                        val issuedDirection = publishDecision?.direction
                        if (issuedDirection == "BUY" || issuedDirection == "SELL") {
                            pendingOutcomeIssuedAt = issuedAt
                            pendingOutcomeEntryAt = entryAt
                            pendingOutcomeExpiryAt = expiryAt
                            pendingOutcomeDirection = issuedDirection
                        }
                    }
                    val priceAxisStatus = when {
                        priceCalibration == null && priceBandLineCount == 0 -> "ROI sumbu Y kosong"
                        priceCalibration == null && priceTicks.size == 1 -> "hanya 1 label Y terbaca"
                        priceCalibration == null -> "${priceTicks.size} label Y terbaca tetapi kalibrasi belum konsisten"
                        calibratedBars.isEmpty() -> "skala harga terbaca • candle harga belum cukup yakin"
                        else -> "skala harga terbaca • ${priceTicks.size} label • ${calibratedBars.size} candle terkalibrasi"
                    }
                    val timeAxisStatus = when {
                        timeCalibration == null -> "sumbu waktu belum terbaca"
                        cadenceMinutes == null -> "jam chart terbaca • jarak candle belum stabil"
                        else -> "jarak candle ≈ ${String.format(Locale.US, "%.2f", cadenceMinutes)} menit (estimasi)"
                    }
                    val timeframeStatus = timeframeValidation.message
                    val gate = ChartReadinessGate.evaluate(
                        ChartReadinessGate.Inputs(
                            market = market,
                            visualBars = visualBars,
                            calibratedBars = calibratedBars.size,
                            priceAxisConfirmed = priceCalibration != null,
                            timeAxisConfirmed = timeCalibration != null,
                            timeframe = chartTimeframe,
                            cadenceMinutes = cadenceMinutes
                        )
                    )
                    // Never promote screen geometry/OCR diagnostics into a trading signal.
                    // Readiness is diagnostic only until candle-close timing and OHLC are validated.
                    val visualCountText = if (stableVisual) visualBars.toString() else "menstabilkan"
                    val calibratedCountText = if (calibratedBarCount > 0) calibratedBarCount.toString() else "--"
                    val chartStatus = "Harga: ${if (priceCalibration == null) "--" else "terkalibrasi"} • OCR sumbu Y: ${priceTicks.size} angka valid • Waktu: $timeAxisStatus • TF: $timeframeStatus • Candle visual: $visualCountText • harga: $calibratedCountText • Sinyal visual: ${visualDecision?.reason ?: "menunggu minimal 35 candle"}"
                    if (market != null) {
                        lastMarket = market
                        publishStatus(market, "Market terbaca • $chartStatus", visualBars, MarketTextParser.findPayout(marketOcrText, market), factorReadouts, visualDecision)
                    } else {
                        lastMarket = null
                        publishStatus(null, "Market tidak terbaca • $chartStatus", visualBars)
                    }
                } catch (_: Exception) {
                    publishStatus(marketNameStabilizer.add(null), "Analisis frame gagal • sinyal WAIT")
                }
            }
            .addOnFailureListener(callbackExecutor) {
                publishStatus(marketNameStabilizer.add(null), "Pembacaan teks gagal • sinyal WAIT")
            }
            .addOnCompleteListener(callbackExecutor) {
                bitmap.recycle()
                processing.set(false)
                if (framePending.get()) schedulePendingFrame(reader, 120L)
            }
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun isStockityForeground(): Boolean {
        val usage = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(now - 24L * 60L * 60L * 1000L, now)
        val event = UsageEvents.Event()
        var foregroundPackage: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> foregroundPackage = event.packageName
                UsageEvents.Event.MOVE_TO_BACKGROUND -> if (foregroundPackage == event.packageName) foregroundPackage = null
                else -> if (Build.VERSION.SDK_INT >= 29) {
                    when (event.eventType) {
                        UsageEvents.Event.ACTIVITY_RESUMED -> foregroundPackage = event.packageName
                        UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED ->
                            if (foregroundPackage == event.packageName) foregroundPackage = null
                    }
                }
            }
        }
        return foregroundPackage == "com.stockity.trading"
    }

    /**
     * Re-read Stockity's market-chip band independently from the full-screen OCR.
     * The chip sits below the account header and above the chart/GENJUR overlay.
     * Upscaling improves small currency-pair glyph recognition on phone captures.
     */
    private fun readMarketChipText(source: Bitmap): String {
        val cropHeight = (source.height * 0.22f).toInt().coerceIn(1, source.height)
        val crop = Bitmap.createBitmap(source, 0, 0, source.width, cropHeight)
        val enlarged = try {
            Bitmap.createScaledBitmap(crop, source.width * 2, cropHeight * 2, true)
        } finally {
            crop.recycle()
        }
        return try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(enlarged, 0))).text
        } finally {
            enlarged.recycle()
        }
    }

    private fun schedulePendingFrame(reader: ImageReader, delayMillis: Long) {
        if (!retryScheduled.compareAndSet(false, true)) return
        handler?.postDelayed({
            retryScheduled.set(false)
            if (framePending.getAndSet(false)) processLatestFrame(reader)
        }, delayMillis.coerceAtLeast(0L))
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val padded = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private fun publishStatus(market: String?, message: String, visualBarCount: Int = 0, payout: String? = null, factorReadouts: List<String> = emptyList(), decision: VisualSignalEngine.Decision? = null) {
        val update = Intent(ACTION_SCREEN_READER_UPDATE).setPackage(packageName)
            .putExtra(EXTRA_MARKET, market)
            .putExtra(EXTRA_PAYOUT, payout)
            .putExtra(EXTRA_STATUS, message)
            .putExtra(EXTRA_VISUAL_BAR_COUNT, visualBarCount)
            .putStringArrayListExtra(EXTRA_VISUAL_FACTORS, ArrayList(factorReadouts))
            .putExtra(EXTRA_LIVE_BUY_SCORE, decision?.buy ?: -1)
            .putExtra(EXTRA_LIVE_SELL_SCORE, decision?.sell ?: -1)
            .putExtra(EXTRA_LIVE_DIRECTION, decision?.direction ?: "WAIT")
            .putExtra(EXTRA_LIVE_REASON, decision?.reason ?: "Menunggu minimal 35 candle")
            .putStringArrayListExtra(EXTRA_LIVE_CONTRIBUTIONS, ArrayList(decision?.factors.orEmpty()))
            .putExtra(EXTRA_CAPTURED_AT, System.currentTimeMillis())
        sendBroadcast(update)
        val title = if (market == null) "GENJUR AI • WAIT" else "GENJUR AI • $market"
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification(title))
    }

    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.genjur_robot_logo)
            .setContentTitle("GENJUR AI – Stockity ROBOT")
            .setContentText(message)
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(
                this, 8403,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
            ))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "GENJUR Screen Reader", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun releaseCapture(stopProjection: Boolean) {
        val currentProjection = projection
        val callback = projectionCallback
        projection = null
        projectionCallback = null
        if (currentProjection != null && callback != null) {
            runCatching { currentProjection.unregisterCallback(callback) }
        }
        runCatching { virtualDisplay?.setSurface(null) }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { imageReader?.close() }
        imageReader = null
        if (stopProjection) runCatching { currentProjection?.stop() }
        handler?.removeCallbacksAndMessages(null)
        worker?.quitSafely()
        worker = null
        handler = null
        framePending.set(false)
        retryScheduled.set(false)
    }

    override fun onDestroy() {
        captureActive = false
        releaseCapture(stopProjection = true)
        runCatching { recognizer.close() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SCREEN_READER_UPDATE = "com.genjur.stokityrobot.SCREEN_READER_UPDATE"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val EXTRA_MARKET = "screen_market"
        const val EXTRA_PAYOUT = "screen_payout"
        const val EXTRA_STATUS = "screen_status"
        const val EXTRA_VISUAL_BAR_COUNT = "screen_visual_bar_count"
        const val EXTRA_VISUAL_FACTORS = "screen_visual_factors"
        const val EXTRA_LIVE_BUY_SCORE = "screen_live_buy_score"
        const val EXTRA_LIVE_SELL_SCORE = "screen_live_sell_score"
        const val EXTRA_LIVE_DIRECTION = "screen_live_direction"
        const val EXTRA_LIVE_REASON = "screen_live_reason"
        const val EXTRA_LIVE_CONTRIBUTIONS = "screen_live_contributions"
        const val EXTRA_CAPTURED_AT = "screen_captured_at"
        private const val CHANNEL_ID = "genjur_screen_reader"
        private const val NOTIFICATION_ID = 8402
    }
}

object MarketTextParser {
    private val pairPattern = Regex("\\b([A-Z]{3})\\s*[/_-]\\s*([A-Z]{3})(?:\\s*\\(?OTC\\)?)?\\b")
    private val compactForexPattern = Regex("\\b([A-Z]{6})\\b")
    private val currencyCodes = setOf(
        "USD", "EUR", "GBP", "JPY", "CHF", "CAD", "AUD", "NZD", "CNY", "CNH",
        "HKD", "SGD", "INR", "KRW", "THB", "IDR", "MYR", "PHP", "VND", "TWD",
        "TRY", "ZAR", "MXN", "BRL", "RUB", "PLN", "CZK", "HUF", "SEK", "NOK",
        "DKK", "ISK", "ILS", "AED", "SAR", "QAR", "KWD", "BHD", "OMR"
    )
    private val payoutPattern = Regex("(?:[5-9]\\d|100)\\s*%")
    private val otcSuffixPattern = Regex("^([A-Z][A-Z0-9 .&'/-]{1,35}?)\\s*(?:\\(OTC\\)|OTC)$")
    private val indexPattern = Regex("^(US|UK|GER|DE|JP|JAPAN|HONG KONG|AUS|EURO|FRANCE|CHINA)\\s*(?:TECH\\s*)?\\d{1,5}(?:\\s+(?:INDEX|IDX))?$")
    private val knownAssets = listOf(
        "BITCOIN CASH", "BITCOIN", "ETHEREUM", "LITECOIN", "RIPPLE",
        "FC BARCELONA TOKEN", "PANCAKE SWAP", "UNISWAP", "KUSAMA",
        "NVIDIA", "APPLE", "GOOGLE", "CRYPTO IDX", "GOLD", "SILVER", "OIL", "BRENT",
        "BTC", "ETH", "LTC", "XRP", "XAUUSD", "EURUSD", "GBPUSD", "USDJPY",
        "AUDUSD", "USDCAD", "NZDUSD", "USDCHF", "EURGBP", "EURJPY", "GBPJPY"
    )
    private val nonMarketWords = setOf(
        "DEPOSIT", "WITHDRAW", "BALANCE", "ACCOUNT", "TIME", "EXPIRY",
        "CHART", "TRADE", "TRADING", "HISTORY", "PROFILE", "SETTINGS",
        "MARKET", "SEARCH", "POPULAR", "FAVORITES", "FAVOURITES", "SCORE",
        "BUY", "SELL", "WAIT", "READY", "GENJUR", "ROBOT", "PANEL", "MODE", "POIN", "PAYOUT",
        // GENJUR AI panel text must never be interpreted as a Stockity market,
        // including when OCR merges it with a nearby payout percentage.
        "VISUAL", "CENDERUNG", "TURUN", "NAIK", "ANALISIS", "SINYAL",
        "FAKTOR", "PENILAIAN", "DORONGAN", "CAMPURAN", "BUTUH", "DATA", "OHLC",
        "HARGA", "TIMEFRAME", "VALIDASI", "TERBACA", "STRATEGI", "COUNTDOWN",
        "CANDLESTICK", "MOMENTUM", "TREND", "SUPPORT", "RESISTANCE", "VOLATILITY",
        "PRICE", "ACTION", "SELISIH", "ENTRY", "EXPIRY"
    )

    /** Parse labels present in this OCR frame only; never consult a saved market catalog. */
    fun findMarkets(text: String): List<String> {
        val rawLines = text.uppercase(Locale.ROOT).lines()
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotBlank() }

        // OCR sometimes places the OTC badge on its own line below the asset name.
        // Join only a standalone OTC marker to the preceding OCR line so the
        // market identity is preserved without inventing names from a catalog.
        val lines = mutableListOf<String>()
        for (line in rawLines) {
            val standaloneOtc = Regex("^\\(?OTC\\)?(?:\\s+(?:[5-9]\\d|100)\\s*%)?$").matches(line)
            val standalonePayout = Regex("^(?:[5-9]\\d|100)\\s*%$").matches(line)
            if ((standaloneOtc || standalonePayout) && lines.isNotEmpty()) {
                lines[lines.lastIndex] = lines.last() + " " + line
            } else {
                lines.add(line)
            }
        }

        val found = linkedSetOf<String>()
        for ((lineIndex, rawLine) in lines.withIndex()) {
            // GENJUR's floating panel can render a cached value as "MARKET: EUR/USD".
            // Remove only that cached forex value, not the rest of the OCR line:
            // the live Stockity chip may follow it (e.g. "MARKET: EUR/USD CRYPTO IDX 83%").
            // Keep any genuine chip that appears before the overlay field as well.
            val line = rawLine.replace(
                Regex("\\bMARKET\\s*:?\\s*(?:[A-Z]{3}\\s*[/_-]\\s*[A-Z]{3}(?:\\s+OTC)?|--)?"),
                " "
            ).replace(Regex("\\s+"), " ").trim()
            if (line.isBlank()) continue
            // Also ignore a cached value when OCR puts it on the line after MARKET.
            if (lineIndex > 0 && lines[lineIndex - 1].trim().removeSuffix(":") == "MARKET") continue

            // Try a valid currency pair before filtering GENJUR overlay words.
            // OCR can merge Stockity's market chip with the overlay's MARKET/PAYOUT/BUY
            // labels; rejecting the whole line would discard the real pair as well.
            // Recognize every ISO currency pair shown by Stockity, not only a
            // small hard-coded list. Accept spaced separators and compact six-letter
            // OCR labels (EURUSD), while validating both three-letter currency codes.
            val pair = pairPattern.find(line)
            val compactPair = compactForexPattern.findAll(line).firstOrNull { match ->
                val code = match.groupValues[1]
                code.substring(0, 3) in currencyCodes && code.substring(3, 6) in currencyCodes
            }
            val pairSymbol = when {
                pair != null &&
                    pair.groupValues[1] in currencyCodes &&
                    pair.groupValues[2] in currencyCodes ->
                    pair.groupValues[1] + "/" + pair.groupValues[2]
                compactPair != null ->
                    compactPair.groupValues[1].substring(0, 3) + "/" +
                        compactPair.groupValues[1].substring(3, 6)
                else -> null
            }
            if (pairSymbol != null) {
                found.add(pairSymbol + if (line.contains("OTC")) " OTC" else "")
                continue
            }

            // Ignore remaining complete OCR lines containing our own panel vocabulary.
            val lineWords = line.split(Regex("[^A-Z0-9]+")).filter { it.isNotBlank() }
            if (lineWords.any { it in nonMarketWords }) continue

            val payout = payoutPattern.find(line)
            if (payout != null) {
                val candidate = line.substring(0, payout.range.first)
                    .replace(Regex("[^A-Z0-9 /_()&'.-]"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim(' ', '/', '_', '-')
                    .trim()
                // OCR can prepend a stray leading digit to the visible "Crypto IDX"
                // label (for example "08 CRYPTO IDX 83%"). Prefer the exact known
                // asset name over that noisy payout-line prefix.
                val canonicalAsset = knownAssets.firstOrNull { token ->
                    Regex("(^|[^A-Z0-9])" + Regex.escape(token) + "([^A-Z0-9]|$)")
                        .containsMatchIn(candidate)
                }
                if (canonicalAsset != null) {
                    found.add(canonicalAsset + if (line.contains("OTC")) " OTC" else "")
                } else if (isMarketCandidate(candidate)) {
                    found.add(candidate)
                }
            }

            val otc = otcSuffixPattern.matchEntire(line)
            if (otc != null) {
                val candidate = otc.groupValues[1].trim().replace(Regex("\\s+"), " ")
                if (isMarketCandidate(candidate)) found.add(candidate + " OTC")
            }

            val normalized = line.removeSuffix(" OTC").removeSuffix(" (OTC)").trim()
            if (indexPattern.matches(normalized)) {
                found.add(normalized + if (line.contains("OTC")) " OTC" else "")
                continue
            }

            val asset = knownAssets.firstOrNull { token ->
                Regex("(^|[^A-Z0-9])" + Regex.escape(token) + "([^A-Z0-9]|$)").containsMatchIn(line)
            }
            if (asset != null) found.add(asset + if (line.contains("OTC")) " OTC" else "")
        }
        return found.toList()
    }

    private fun isMarketCandidate(candidate: String): Boolean {
        if (candidate.isBlank() || candidate.length > 40) return false
        val words = candidate.split(Regex("[^A-Z0-9]+")).filter { it.isNotBlank() }
        return words.isNotEmpty() &&
            words.none { it in nonMarketWords } &&
            words.any { word -> word.any { it.isLetter() } }
    }

    /** Return the payout printed on the same visible OCR label as this market. */
    fun findPayout(text: String, market: String): String? {
        val lines = mutableListOf<String>()
        val rawLines = text.uppercase(Locale.ROOT).lines()
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotBlank() }
        for (line in rawLines) {
            val standaloneOtc = Regex("^\\(?OTC\\)?(?:\\s+(?:[5-9]\\d|100)\\s*%)?$").matches(line)
            val standalonePayout = Regex("^(?:[5-9]\\d|100)\\s*%$").matches(line)
            if ((standaloneOtc || standalonePayout) && lines.isNotEmpty()) {
                lines[lines.lastIndex] = lines.last() + " " + line
            } else {
                lines.add(line)
            }
        }
        for (line in lines) {
            val payout = payoutPattern.find(line) ?: continue
            val candidate = line.substring(0, payout.range.first)
                .replace(Regex("[^A-Z0-9 /_()&'.-]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim(' ', '/', '_', '-')
                .trim()
            if (findMarket(candidate) == market) {
                return payout.value.replace(Regex("\\s+"), "")
            }
        }
        return null
    }

    fun findMarket(text: String): String? = findMarkets(text).firstOrNull()
}
