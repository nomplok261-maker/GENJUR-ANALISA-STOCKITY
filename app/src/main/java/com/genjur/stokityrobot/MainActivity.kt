package com.genjur.stokityrobot

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Switch
import android.widget.Toast
import android.widget.ImageView
import android.widget.FrameLayout
import android.view.Gravity
import android.view.View
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.animation.ObjectAnimator
import android.animation.AnimatorSet
import android.view.animation.AccelerateDecelerateInterpolator
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.net.URL
import java.io.File

class MainActivity : Activity() {
    private var pendingDownloadId: Long = -1L
    private var receiverRegistered = false
    private val progressHandler = Handler(Looper.getMainLooper())
    private var progressDialog: AlertDialog? = null
    private var progressBar: ProgressBar? = null
    private var progressText: TextView? = null
    private var progressRunnable: Runnable? = null
    private var splashRunnable: Runnable? = null
    private val SCREEN_CAPTURE_REQUEST = 8401

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != pendingDownloadId) return
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val query = DownloadManager.Query().setFilterById(id)
            manager.query(query).use { cursor ->
                if (cursor.moveToFirst()) {
                    val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    stopProgressUpdates()
                    if (status == DownloadManager.STATUS_SUCCESSFUL) {
                        progressBar?.progress = 100
                        progressText?.text = "Unduhan selesai • 100%"
                        val uri = manager.getUriForDownloadedFile(id)
                        progressDialog?.dismiss()
                        progressDialog = null
                        if (uri != null) installUpdate(uri)
                    } else {
                        progressDialog?.dismiss()
                        progressDialog = null
                        AlertDialog.Builder(this@MainActivity).setMessage("Unduhan pembaruan gagal. Silakan coba lagi.").setPositiveButton("OK", null).show()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(36, 17, 61)
        window.navigationBarColor = Color.rgb(36, 17, 61)
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(downloadReceiver, filter)
        receiverRegistered = true
        showAnimatedSplash()
    }

    private fun showAnimatedSplash() {
        val bg = Color.rgb(36, 17, 61)
        val root = FrameLayout(this).apply { setBackgroundColor(bg) }
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val ring = TextView(this).apply {
            text = "◉"
            textSize = 174f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(179, 136, 255))
            alpha = 0.52f
        }
        val logo = ImageView(this).apply {
            setImageResource(com.genjur.stokityrobot.R.drawable.genjur_robot_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val logoFrame = FrameLayout(this)
        logoFrame.addView(ring, FrameLayout.LayoutParams(300, 300, Gravity.CENTER))
        logoFrame.addView(logo, FrameLayout.LayoutParams(218, 218, Gravity.CENTER))
        val title = TextView(this).apply {
            text = "GENJUR AI"
            textSize = 30f
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "Stockity ROBOT"
            textSize = 15f
            letterSpacing = 0.28f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(179, 136, 255))
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        val tagline = TextView(this).apply {
            text = "INTELLIGENT MARKET SCANNER"
            textSize = 10f
            letterSpacing = 0.16f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(192, 174, 218))
        }
        val loading = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.rgb(179, 136, 255))
        }
        center.addView(logoFrame, LinearLayout.LayoutParams(300, 300))
        center.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12 })
        center.addView(subtitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 5 })
        center.addView(tagline, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 15 })
        center.addView(loading, LinearLayout.LayoutParams(150, 5).apply { topMargin = 28 })
        root.addView(center, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        setContentView(root)

        val rotate = ObjectAnimator.ofFloat(ring, View.ROTATION, 0f, 360f).apply {
            duration = 2600L
            repeatCount = ObjectAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val pulseX = ObjectAnimator.ofFloat(logo, View.SCALE_X, 0.82f, 1.04f, 1f).apply { duration = 1050L }
        val pulseY = ObjectAnimator.ofFloat(logo, View.SCALE_Y, 0.82f, 1.04f, 1f).apply { duration = 1050L }
        val fade = ObjectAnimator.ofFloat(center, View.ALPHA, 0f, 1f).apply { duration = 750L }
        rotate.start()
        AnimatorSet().apply { playTogether(pulseX, pulseY, fade); start() }
        val task = Runnable {
            if (!isFinishing && !isDestroyed) {
                rotate.cancel()
                showHomeScreen()
                checkForUpdate()
            }
        }
        splashRunnable = task
        progressHandler.postDelayed(task, 2200L)
    }

    private fun showHomeScreen() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,48,32,32); setBackgroundColor(Color.rgb(22, 11, 38)) }
        val title = TextView(this).apply { text = "GENJUR AI\nStockity ROBOT"; textSize=26f; setTextColor(Color.rgb(179,136,255)); setTypeface(Typeface.DEFAULT, Typeface.BOLD) }
        val desc = TextView(this).apply { text = "Panel robot floating • pembaca layar eksperimental\n\nUnduh APK versi terbaru secara manual melalui GitHub Releases."; textSize=16f; setTextColor(Color.WHITE); setPadding(0,28,0,28) }
        val soundSettingsButton = Button(this).apply { text = "PENGATURAN NADA SINYAL" }
        soundSettingsButton.setOnClickListener { showSignalSoundSettings() }
        val btn = Button(this).apply { text = "AKTIFKAN PANEL + PEMINDAIAN LAYAR" }
        btn.setOnClickListener {
            val appOps = getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            val usageAccess = appOps.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                packageName
            ) == android.app.AppOpsManager.MODE_ALLOWED
            if (!usageAccess) {
                AlertDialog.Builder(this)
                    .setTitle("Izin mengenali aplikasi Stockity")
                    .setMessage("GENJUR AI memerlukan izin Akses penggunaan agar dapat memastikan aplikasi Stockity (com.stockity.trading) sedang terbuka. Izin ini hanya untuk mengenali aplikasi aktif, bukan membaca akun atau kata sandi.")
                    .setPositiveButton("BUKA PENGATURAN") { _, _ ->
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    }
                    .setNegativeButton("BATAL", null)
                    .show()
                return@setOnClickListener
            }
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                return@setOnClickListener
            }
            startService(Intent(this, FloatingPanelService::class.java))
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
            startActivityForResult(manager.createScreenCaptureIntent(), SCREEN_CAPTURE_REQUEST)
        }
        root.addView(title); root.addView(desc); root.addView(soundSettingsButton); root.addView(btn); setContentView(root)
    }

    private fun showSignalSoundSettings() {
        val prefs = getSharedPreferences(SignalSound.PREFS, Context.MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 12, 28, 8)
        }
        val enabled = Switch(this).apply {
            text = "Aktifkan nada saat sinyal valid"
            isChecked = prefs.getBoolean(SignalSound.KEY_ENABLED, true)
        }
        val volumeLabel = TextView(this).apply {
            text = "Volume: ${prefs.getInt(SignalSound.KEY_VOLUME, 80)}%"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(0, 22, 0, 4)
        }
        val volumeSlider = SeekBar(this).apply {
            max = 100
            progress = prefs.getInt(SignalSound.KEY_VOLUME, 80).coerceIn(0, 100)
        }
        val help = TextView(this).apply {
            text = "BUY: dua nada pendek • SELL: satu nada panjang. Suara hanya diputar saat sinyal valid diterbitkan."
            textSize = 13f
            setTextColor(Color.LTGRAY)
            setPadding(0, 12, 0, 16)
        }
        val testBuy = Button(this).apply { text = "UJI NADA BUY" }
        val testSell = Button(this).apply { text = "UJI NADA SELL" }
        enabled.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(SignalSound.KEY_ENABLED, checked).apply()
        }
        volumeSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                prefs.edit().putInt(SignalSound.KEY_VOLUME, progress).apply()
                volumeLabel.text = "Volume: $progress%"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        testBuy.setOnClickListener { showSoundTestResult(SignalSound.preview(this, "BUY")) }
        testSell.setOnClickListener { showSoundTestResult(SignalSound.preview(this, "SELL")) }
        layout.addView(enabled)
        layout.addView(volumeLabel)
        layout.addView(volumeSlider)
        layout.addView(help)
        layout.addView(testBuy)
        layout.addView(testSell)
        AlertDialog.Builder(this)
            .setTitle("Pengaturan Nada Sinyal")
            .setView(layout)
            .setPositiveButton("SIMPAN", null)
            .show()
    }

    private fun showSoundTestResult(started: Boolean) {
        val message = if (started) {
            "Nada uji diputar. Jika belum terdengar, naikkan volume Alarm perangkat."
        } else {
            "Nada gagal diputar. Periksa volume Alarm dan coba lagi."
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    @Deprecated("MediaProjection permission result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != SCREEN_CAPTURE_REQUEST) return
        if (resultCode != RESULT_OK || data == null) {
            AlertDialog.Builder(this).setTitle("Pemindaian layar belum aktif")
                .setMessage("Izin pembacaan layar diperlukan agar GENJUR AI dapat membaca market yang sedang dibuka. Sinyal tetap WAIT sampai izin diberikan.")
                .setPositiveButton("OK", null).show()
            return
        }
        val serviceIntent = Intent(this, ScreenReaderService::class.java).apply {
            putExtra(ScreenReaderService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenReaderService.EXTRA_RESULT_DATA, data)
        }
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
    }

    override fun onDestroy() {
        splashRunnable?.let { progressHandler.removeCallbacks(it) }
        stopProgressUpdates()
        progressDialog?.dismiss()
        if (receiverRegistered) unregisterReceiver(downloadReceiver)
        super.onDestroy()
    }

    private fun checkForUpdate() {
        Thread {
            try {
                val connection = URL("https://api.github.com/repos/nomplok261-maker/GENJUR-ANALISA-STOCKITY/releases/latest").openConnection()
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                val data = connection.getInputStream().bufferedReader().use { it.readText() }
                val json = JSONObject(data)
                val latestName = json.optString("tag_name").removePrefix("v")
                val assets = json.optJSONArray("assets") ?: return@Thread
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val url = asset.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                        apkUrl = url
                        break
                    }
                }
                val downloadUrl = apkUrl ?: return@Thread
                val latestCode = latestName.split(".").mapNotNull { it.toIntOrNull() }
                val installedName = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
                fun compareVersions(a: List<Int>, b: List<Int>): Int {
                    for (i in 0 until maxOf(a.size, b.size)) {
                        val av = a.getOrElse(i) { 0 }
                        val bv = b.getOrElse(i) { 0 }
                        if (av != bv) return av.compareTo(bv)
                    }
                    return 0
                }
                if (latestCode.isNotEmpty() && compareVersions(latestCode, installedName) > 0) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        AlertDialog.Builder(this)
                            .setTitle("Pembaruan GENJUR AI tersedia")
                            .setMessage("Versi terbaru $latestName tersedia. Unduh dan pasang sekarang?")
                            .setPositiveButton("PERBARUI") { _, _ -> downloadUpdate(downloadUrl, latestName) }
                            .setNegativeButton("NANTI", null)
                            .show()
                    }
                }
            } catch (_: Exception) { }
        }.start()
    }

    private fun downloadUpdate(url: String, version: String) {
        try {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("GENJUR AI – Stockity ROBOT")
                .setDescription("Mengunduh pembaruan $version")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, "genjur-stokity-update.apk")
                .setMimeType("application/vnd.android.package-archive")
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            pendingDownloadId = manager.enqueue(request)
            val progressLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 24, 48, 12)
            }
            progressText = TextView(this).apply {
                text = "Menyiapkan unduhan • 0%"
                textSize = 15f
                setTextColor(Color.WHITE)
            }
            progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = 0
                isIndeterminate = false
            }
            progressLayout.addView(progressText)
            progressLayout.addView(progressBar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 20 })
            progressDialog = AlertDialog.Builder(this)
                .setTitle("Memperbarui GENJUR AI")
                .setView(progressLayout)
                .setNegativeButton("SEMBUNYIKAN", null)
                .create()
            progressDialog?.show()
            startProgressUpdates(manager)
        } catch (_: Exception) {
            AlertDialog.Builder(this).setMessage("Tidak dapat memulai unduhan pembaruan.").setPositiveButton("OK", null).show()
        }
    }

    private fun startProgressUpdates(manager: DownloadManager) {
        stopProgressUpdates()
        val task = object : Runnable {
            override fun run() {
                if (pendingDownloadId < 0L) return
                val query = DownloadManager.Query().setFilterById(pendingDownloadId)
                manager.query(query).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        if (total > 0L) {
                            val percent = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            progressBar?.progress = percent
                            progressText?.text = "Mengunduh pembaruan • $percent%"
                        } else {
                            progressText?.text = "Mengunduh pembaruan • menghitung ukuran..."
                        }
                    }
                }
                progressHandler.postDelayed(this, 500L)
            }
        }
        progressRunnable = task
        progressHandler.post(task)
    }

    private fun stopProgressUpdates() {
        progressRunnable?.let { progressHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun installUpdate(uri: Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
            AlertDialog.Builder(this).setMessage("File pembaruan sudah diunduh, tetapi pemasang Android tidak dapat dibuka.").setPositiveButton("OK", null).show()
        }
    }
}
