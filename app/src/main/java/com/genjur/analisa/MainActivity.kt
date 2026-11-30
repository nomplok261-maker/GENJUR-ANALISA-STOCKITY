package com.genjur.analisa

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var statusText: TextView
    private var downloadedId: Long = -1L

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != downloadedId) return
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val apkUri = manager.getUriForDownloadedFile(id)
            if (apkUri != null) installApk(apkUri)
            else statusText.text = "Unduhan gagal. Silakan coba lagi."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.statusText)
        findViewById<Button>(R.id.updateButton).setOnClickListener { checkForUpdate() }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(downloadReceiver, filter)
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
            } catch (e: Exception) {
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
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            downloadedId = manager.enqueue(request)
            statusText.text = "MENGUNDUH PEMBARUAN..."
        } catch (e: Exception) {
            statusText.text = "GAGAL MEMULAI UNDUHAN."
        }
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
