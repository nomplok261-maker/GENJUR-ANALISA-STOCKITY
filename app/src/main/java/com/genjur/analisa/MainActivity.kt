package com.genjur.analisa

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private lateinit var statusText: TextView
    private lateinit var detailText: TextView
    private lateinit var scoreText: TextView
    private lateinit var factorText: TextView
    private var downloadedId: Long = -1L

    private val capturePermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val service = Intent(this, ChartCaptureService::class.java).apply {
                putExtra(ChartCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ChartCaptureService.EXTRA_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
            statusText.text = "MEMULAI PEMBACAAN CHART..."
        } else statusText.text = "IZIN SCREEN CAPTURE DIBATALKAN"
    }

    private val poll = object : Runnable {
        override fun run() {
            renderLatestAnalysis()
            uiHandler.postDelayed(this, 1000)
        }
    }

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != downloadedId) return
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val apkUri = manager.getUriForDownloadedFile(id)
            if (apkUri != null) installApk(apkUri) else statusText.text = "Unduhan gagal. Silakan coba lagi."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.statusText)
        detailText = findViewById(R.id.detailText)
        scoreText = findViewById(R.id.scoreText)
        factorText = findViewById(R.id.factorsText)
        findViewById<Button>(R.id.startCaptureButton).setOnClickListener { requestChartCapture() }
        findViewById<Button>(R.id.stopCaptureButton).setOnClickListener { stopChartCapture() }
        findViewById<Button>(R.id.updateButton).setOnClickListener { checkForUpdate() }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(downloadReceiver, filter)
    }

    override fun onResume() {
        super.onResume()
        uiHandler.post(poll)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(poll)
        super.onPause()
    }

    private fun requestChartCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        capturePermission.launch(manager.createScreenCaptureIntent())
    }

    private fun stopChartCapture() {
        startService(Intent(this, ChartCaptureService::class.java).setAction(ChartCaptureService.ACTION_STOP))
        statusText.text = "PEMBACAAN DIHENTIKAN"
    }

    private fun renderLatestAnalysis() {
        val prefs = getSharedPreferences(ChartCaptureService.PREFS, MODE_PRIVATE)
        val running = prefs.getBoolean(ChartCaptureService.KEY_RUNNING, false)
        val reliable = prefs.getBoolean(ChartCaptureService.KEY_RELIABLE, false)
        val buy = prefs.getFloat(ChartCaptureService.KEY_BUY, 50f)
        val sell = prefs.getFloat(ChartCaptureService.KEY_SELL, 50f)
        statusText.text = prefs.getString(ChartCaptureService.KEY_STATUS,
            if (running) "MEMBACA CHART STOCKITY" else "SIAP MEMBACA CHART") ?: "SIAP MEMBACA CHART"
        detailText.text = prefs.getString(ChartCaptureService.KEY_DETAIL,
            "Tekan MULAI, izinkan screen capture, lalu pindah ke chart Stockity.") ?: ""
        scoreText.text = if (reliable) "PRICE ACTION  •  BUY ${buy.toInt()}  /  SELL ${sell.toInt()}"
            else "PRICE ACTION  •  BUY —  /  SELL —  •  WAIT"
        factorText.text = "Trend — (belum terhubung)\nMomentum — (belum terhubung)\nRSI — (belum terhubung)\nMACD — (belum terhubung)\nCandlestick — (belum terhubung)\nSupport / Resistance — (belum terhubung)\nPrice Action — ${if (reliable) "TERBACA" else "WAIT"}\nVolatility — (belum terhubung)"
    }

    private fun checkForUpdate() {
        statusText.text = "MEMERIKSA PEMBARUAN..."
        executor.execute {
            try {
                val connection = URL("https://raw.githubusercontent.com/nomplok261-maker/GENJUR-STOKITY-UPDATES/main/analisa/version.json")
                    .openConnection() as HttpURLConnection
                connection.connectTimeout = 12000
                connection.readTimeout = 12000
                connection.setRequestProperty("Cache-Control", "no-cache")
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                connection.disconnect()
                val latestCode = json.getInt("versionCode")
                val latestName = json.getString("versionName")
                val apkUrl = json.getString("apkUrl")
                val currentCode = if (Build.VERSION.SDK_INT >= 28) packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()
                    else @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, 0).versionCode
                runOnUiThread {
                    if (latestCode > currentCode) {
                        statusText.text = "PEMBARUAN TERSEDIA: v$latestName"
                        downloadUpdate(apkUrl, latestName)
                    } else statusText.text = "APLIKASI SUDAH TERBARU"
                }
            } catch (_: Exception) {
                runOnUiThread { statusText.text = "GAGAL MEMERIKSA UPDATE. PERIKSA INTERNET." }
            }
        }
    }

    private fun downloadUpdate(apkUrl: String, versionName: String) {
        try {
            val request = DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("GENJUR Analisa v$versionName")
                .setDescription("Mengunduh pembaruan aplikasi")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, "genjur-analisa-update.apk")
            downloadedId = (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            statusText.text = "MENGUNDUH PEMBARUAN..."
        } catch (_: Exception) { statusText.text = "GAGAL MEMULAI UNDUHAN." }
    }

    private fun installApk(uri: Uri) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            statusText.text = "IZINKAN INSTALASI DARI APLIKASI INI, LALU COBA LAGI."
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        statusText.text = "PEMBARUAN SIAP DIPASANG."
        startActivity(intent)
    }

    override fun onDestroy() {
        try { unregisterReceiver(downloadReceiver) } catch (_: Exception) {}
        executor.shutdown()
        super.onDestroy()
    }
}
