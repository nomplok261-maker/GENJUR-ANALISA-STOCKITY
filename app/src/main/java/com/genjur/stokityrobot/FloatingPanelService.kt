package com.genjur.stokityrobot

import android.app.Service
import android.app.AlertDialog
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Handler
import android.os.Looper
import java.util.Calendar
import java.text.SimpleDateFormat
import java.util.Locale

class FloatingPanelService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var panel: View

    private val bg = Color.rgb(9, 11, 16)
    private val cardBg = Color.rgb(23, 27, 36)
    private val cyan = Color.rgb(0, 214, 154)
    private val buyGreen = Color.rgb(0, 230, 118)
    private val muted = Color.rgb(170, 190, 198)
    private val white = Color.rgb(239, 247, 255)
    private val amber = Color.rgb(255, 190, 65)
    private val clockHandler = Handler(Looper.getMainLooper())
    private var signalReceiver: BroadcastReceiver? = null
    private var screenReceiver: BroadcastReceiver? = null

    // Scale the expanded panel to the available screen height so the complete
    // dashboard fits without the user scrolling over Stockity's market header.
    private val panelScale: Float by lazy {
        val heightDp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        // Reserve room for system bars and scale more aggressively on compact phones.
        ((heightDp - 32f) / 940f).coerceIn(0.56f, 0.86f)
    }
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density * panelScale).toInt()

    private fun showOverlayDialog(dialog: AlertDialog) {
        val type = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        dialog.window?.setType(type)
        dialog.show()
    }

    private fun shape(color: Int, stroke: Int = Color.TRANSPARENT): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(14).toFloat()
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size * panelScale
            setTextColor(color)
            includeFontPadding = false
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }

    private fun card(title: String, body: View, accent: Int = cyan): LinearLayout {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(cardBg, Color.rgb(55, 65, 75))
            setPadding(dp(9), dp(7), dp(9), dp(7))
        }
        val heading = text(title.uppercase(), 10f, accent, true)
        wrap.addView(heading)
        val params = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
        wrap.addView(body, params)
        return wrap
    }

    private fun valueCard(title: String, value: String, detail: String, accent: Int): LinearLayout {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(text(value, 17f, white, true))
        body.addView(text(detail, 10f, muted))
        return card(title, body, accent)
    }

    private fun factorCell(name: String): LinearLayout {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(Color.rgb(18, 22, 29))
            setPadding(dp(9), dp(8), dp(9), dp(8))
        }
        body.addView(text(name, 11f, white, true))
        body.addView(text("Menunggu data", 9f, muted))
        return body
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(bg, Color.rgb(0, 214, 154))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        lateinit var windowParams: WindowManager.LayoutParams
        var minimized = false

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val brandTitle = text("◈  GENJUR AI", 16f, cyan, true)
        val brandSubtitle = text("Stockity ROBOT  •  LIVE PANEL", 9f, muted, true)
        val installedVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        val brandVersion = text("v$installedVersion", 9f, muted, true)
        val readyLabel = text("● READY", 9f, Color.rgb(95, 235, 160), true)
        brand.addView(brandTitle)
        brand.addView(brandSubtitle)
        brand.addView(brandVersion)
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val compactInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        // Tighten only the compact text's vertical padding. This balances
        // the top and bottom whitespace without increasing the mini-panel height.
        val compactMarketView = text("MARKET: --", 9f, cyan, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        val compactPayoutView = text("PAYOUT: --", 9f, muted, true).apply {
            maxLines = 1
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        val compactScoreView = text("BUY --  |  SELL --", 9f, white, true).apply {
            maxLines = 1
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        val compactSignalView = text("⏸ WAIT", 11f, amber, true).apply {
            maxLines = 1
            // Enlarge the signal label visually without changing its measured
            // layout size, so the compact panel keeps exactly the same height.
            scaleX = 1.18f
            scaleY = 1.18f
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        val compactCountdownView = text("01:00", 10f, cyan, true).apply {
            maxLines = 1
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        val compactStatusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(compactSignalView, LinearLayout.LayoutParams(0, -2, 1f))
            addView(compactCountdownView)
        }
        compactInfo.addView(compactMarketView)
        compactInfo.addView(compactPayoutView)
        compactInfo.addView(compactScoreView)
        compactInfo.addView(compactStatusRow)
        header.addView(compactInfo, LinearLayout.LayoutParams(0, -2, 1.15f))
        header.addView(readyLabel)
        val minimize = text("  ━  ", 17f, cyan, true).apply {
            gravity = Gravity.CENTER
            background = shape(Color.rgb(28, 34, 43), Color.rgb(0, 214, 154))
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener {
                minimized = !minimized
                for (i in 1 until root.childCount) {
                    root.getChildAt(i).visibility = if (minimized) View.GONE else View.VISIBLE
                }
                brandSubtitle.visibility = if (minimized) View.GONE else View.VISIBLE
                readyLabel.visibility = if (minimized) View.GONE else View.VISIBLE
                compactInfo.visibility = if (minimized) View.VISIBLE else View.GONE
                brandTitle.textSize = if (minimized) 14f else 16f
                text = if (minimized) "  ▣  " else "  ━  "
                windowParams.width = if (minimized) {
                    // Use the real screen width, not the scaled dashboard dp().
                    // The compact panel should remain nearly full-width on every phone.
                    (resources.displayMetrics.widthPixels -
                        (16f * resources.displayMetrics.density).toInt()).coerceAtLeast(1)
                } else WindowManager.LayoutParams.MATCH_PARENT
                windowParams.height = if (minimized) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT
                if (minimized) {
                    // The Stockity market title is in the upper screen area.
                    // Do not place the compact overlay over that OCR target.
                    windowParams.x = (8f * resources.displayMetrics.density).toInt()
                    windowParams.y = dp(150)
                } else {
                    windowParams.x = 0
                    windowParams.y = 0
                }
                wm.updateViewLayout(panel, windowParams)
            }
        }
        header.addView(minimize)

        val exit = text("  ✕  ", 16f, Color.rgb(255, 69, 79), true).apply {
            gravity = Gravity.CENTER
            background = shape(Color.rgb(62, 22, 30), Color.rgb(190, 65, 82))
            setPadding(dp(9), dp(5), dp(9), dp(5))
            contentDescription = "Keluar dari panel"
            setOnClickListener {
                stopSelf()
            }
        }
        header.addView(exit)
        root.addView(header)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        // The expanded dashboard is a fixed, auto-scaled layout rather than a
        // scroll area. Its spacing and typography are scaled to the phone height.
        content.clipChildren = false
        content.clipToPadding = false
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        // Keep the market card clean: only the two useful values are shown.
        val marketValueView = text("Belum terbaca", 17f, white, true)
        val marketPayoutView = text("Payout: --", 12f, cyan, true)
        val marketBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(marketValueView)
            addView(marketPayoutView)
        }
        content.addView(card("Market aktif", marketBody, cyan),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val signalBody = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val signal = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("⏸  WAIT", 22f, amber, true))
            addView(text("Belum ada arah valid", 10f, muted))
        }
        val timerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val strategyCountdownView = text("01:00", 11f, cyan, true)
        val expiryCountdownView = text("1 MENIT", 11f, cyan, true)
        val cycleTimer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("SIKLUS M5", 7f, muted, true))
            addView(strategyCountdownView)
        }
        val expiryTimer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("EXPIRY", 7f, muted, true))
            addView(expiryCountdownView)
        }
        timerRow.addView(cycleTimer, LinearLayout.LayoutParams(0, -2, 1f))
        timerRow.addView(expiryTimer, LinearLayout.LayoutParams(0, -2, 1f))
        signal.addView(timerRow)
        signalBody.addView(signal, LinearLayout.LayoutParams(0, -2, 1f))
        val score = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = shape(Color.rgb(28, 34, 43), Color.rgb(0, 214, 154))
            setPadding(dp(12), dp(7), dp(12), dp(7))
            addView(text("--", 23f, cyan, true))
            addView(text("SCORE / 100", 8f, muted, true))
        }
        signalBody.addView(score)
        content.addView(card("Analisis sinyal", signalBody, amber),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        // Results are stored independently for each strategy and survive app restarts.
        // The current screen reader does not provide trustworthy entry/expiry prices,
        // so outcomes are recorded only after the user verifies them in Stockity.
        val statsPrefs = getSharedPreferences("strategy_win_loss_stats", MODE_PRIVATE)
        fun activeStatsPrefix() = "mode5"
        val winCountView = text("0", 15f, Color.rgb(95, 235, 160), true)
        val lossCountView = text("0", 15f, Color.rgb(255, 69, 79), true)
        val drawCountView = text("0", 15f, amber, true)
        val winRateView = text("--", 15f, cyan, true)
        fun metric(label: String, value: TextView): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(value)
                addView(text(label, 8f, muted, true))
            }
        val statsMetrics = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(metric("WIN", winCountView), LinearLayout.LayoutParams(0, -2, 1f))
            addView(metric("LOSS", lossCountView), LinearLayout.LayoutParams(0, -2, 1f))
            addView(metric("DRAW", drawCountView), LinearLayout.LayoutParams(0, -2, 1f))
            addView(metric("WIN RATE", winRateView), LinearLayout.LayoutParams(0, -2, 1f))
        }
        fun refreshWinLossStats() {
            val prefix = activeStatsPrefix()
            val wins = statsPrefs.getInt("${prefix}_win", 0)
            val losses = statsPrefs.getInt("${prefix}_loss", 0)
            val draws = statsPrefs.getInt("${prefix}_draw", 0)
            val decided = wins + losses
            winCountView.text = wins.toString()
            lossCountView.text = losses.toString()
            drawCountView.text = draws.toString()
            winRateView.text = if (decided > 0) "${(wins * 100 / decided)}%" else "--"
        }
        var confirmHistoryOutcome: ((String, String) -> Boolean)? = null
        fun recordOutcome(outcome: String) {
            val prefix = activeStatsPrefix()
            val dialog = AlertDialog.Builder(this)
                .setTitle("Konfirmasi hasil $outcome?")
                .setMessage("Hanya sinyal terbaru yang masih MENUNGGU dapat dikonfirmasi. Statistik dan riwayat akan diperbarui bersamaan.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Konfirmasi") { _, _ ->
                    val updated = confirmHistoryOutcome?.invoke(outcome, prefix) == true
                    if (updated) {
                        val key = when (outcome) {
                            "WIN" -> "${prefix}_win"
                            "LOSS" -> "${prefix}_loss"
                            else -> "${prefix}_draw"
                        }
                        statsPrefs.edit().putInt(key, statsPrefs.getInt(key, 0) + 1).apply()
                        refreshWinLossStats()
                    } else {
                        android.widget.Toast.makeText(this, "Tidak ada sinyal yang menunggu hasil", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                .create()
            showOverlayDialog(dialog)
        }
        fun resetActiveStats() {
            val prefix = activeStatsPrefix()
            val dialog = AlertDialog.Builder(this)
                .setTitle("Reset statistik strategi aktif?")
                .setMessage("Hanya statistik 5 menit yang akan direset.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Reset") { _, _ ->
                    statsPrefs.edit()
                        .remove("${prefix}_win")
                        .remove("${prefix}_loss")
                        .remove("${prefix}_draw")
                        .apply()
                    refreshWinLossStats()
                }
                .create()
            dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            dialog.show()
        }
        fun statsAction(label: String, fill: Int, foreground: Int, action: () -> Unit): TextView =
            text(label, 8f, foreground, true).apply {
                gravity = Gravity.CENTER
                background = shape(fill)
                setPadding(dp(5), dp(6), dp(5), dp(6))
                setOnClickListener { action() }
            }
        val statsActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(statsAction("+ WIN", Color.rgb(12, 64, 48), Color.rgb(120, 255, 180)) { recordOutcome("WIN") },
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(3) })
            addView(statsAction("+ LOSS", Color.rgb(72, 29, 38), Color.rgb(255, 145, 155)) { recordOutcome("LOSS") },
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
            addView(statsAction("+ DRAW", Color.rgb(68, 53, 25), amber) { recordOutcome("DRAW") },
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
            addView(statsAction("RESET", Color.rgb(42, 53, 67), white) { resetActiveStats() },
                LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(3) })
        }
        val statsBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(statsMetrics, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            addView(statsActions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        }
        content.addView(card("WIN / LOSS", statsBody, Color.rgb(0, 214, 154)),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        refreshWinLossStats()

        val scoreSides = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val buyScoreValue = text("-- / 100", 15f, white, true)
        val sellScoreValue = text("-- / 100", 15f, white, true)
        val buyScoreBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(buyScoreValue); addView(text("Skor BUY", 9f, muted)) }
        val sellScoreBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(sellScoreValue); addView(text("Skor SELL", 9f, muted)) }
        val differenceBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val differenceValue = text("-- poin", 16f, white, true)
        val differenceStatus = text("Menunggu skor", 9f, muted)
        differenceBody.addView(differenceValue)
        differenceBody.addView(differenceStatus)

        scoreSides.addView(card("BUY", buyScoreBody, cyan),
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(3) })
        scoreSides.addView(card("SELISIH", differenceBody, amber),
            LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        scoreSides.addView(card("SELL", sellScoreBody, Color.rgb(255, 69, 79)),
            LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(3) })
        content.addView(scoreSides, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val factors = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        factors.addView(text("FAKTOR PENILAIAN", 10f, cyan, true))
        val names = listOf("Trend", "Momentum", "RSI", "MACD", "Candlestick", "Support / Resistance", "Price Action", "Bollinger Bands")
        // Keep visual interpretation and weighted BUY/SELL contribution in separate fields.
        val factorDescriptionViews = linkedMapOf<String, TextView>()
        val factorContributionViews = linkedMapOf<String, TextView>()
        fun makeFactorCell(name: String): LinearLayout {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = shape(Color.rgb(18, 22, 29))
                setPadding(dp(6), dp(5), dp(6), dp(5))
            }
            cell.addView(text(name, 11f, white, true))
            val description = text("Menunggu data visual", 8.5f, cyan)
            description.maxLines = 2
            factorDescriptionViews[name] = description
            cell.addView(description, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            val contribution = text("BUY -- | SELL --", 8f, muted)
            contribution.maxLines = 3
            factorContributionViews[name] = contribution
            cell.addView(contribution, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            return cell
        }
        for (i in names.indices step 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val left = makeFactorCell(names[i])
            row.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
            if (i + 1 < names.size) {
                row.addView(makeFactorCell(names[i + 1]), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) })
            }
            factors.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        }
        content.addView(card("Detail faktor", factors),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        // Jadwal internal sinyal tetap berjalan tanpa kartu waktu terpisah.





        // Persist the five newest BUY/SELL signals and their confirmed outcomes.
        val historyPrefs = getSharedPreferences("strategy_win_loss_stats", MODE_PRIVATE)
        val historyBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val historyRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun historyCell(value: String, weight: Float, color: Int, bold: Boolean = false): TextView =
            text(value, 8f, color, bold).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, dp(18), weight)
            }
        fun refreshSignalHistory() {
            historyRows.removeAllViews()
            val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            heading.addView(historyCell("WAKTU", 0.9f, muted, true))
            heading.addView(historyCell("MARKET", 1.6f, muted, true))
            heading.addView(historyCell("SINYAL", 0.9f, muted, true))
            heading.addView(historyCell("HASIL", 0.8f, muted, true))
            historyRows.addView(heading)
            val records = runCatching {
                org.json.JSONArray(historyPrefs.getString("signal_history", "[]") ?: "[]")
            }.getOrElse { org.json.JSONArray() }
            if (records.length() == 0) {
                historyRows.addView(text("Belum ada sinyal BUY/SELL", 9f, muted))
                return
            }
            for (index in 0 until minOf(records.length(), 3)) {
                val item = records.optJSONObject(index) ?: continue
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val direction = item.optString("direction", "--")
                val result = item.optString("result", "MENUNGGU")
                val resultColor = when (result) {
                    "WIN" -> Color.rgb(95, 235, 160)
                    "LOSS" -> Color.rgb(255, 69, 79)
                    "DRAW" -> amber
                    "TIDAK VALID" -> Color.rgb(255, 190, 65)
                    else -> muted
                }
                row.addView(historyCell(item.optString("time", "--:--:--"), 0.9f, white))
                row.addView(historyCell(item.optString("market", "--"), 1.6f, white))
                row.addView(historyCell(direction, 0.9f, if (direction == "BUY") cyan else Color.rgb(255, 69, 79), true))
                row.addView(historyCell(result, 0.8f, resultColor, true))
                historyRows.addView(row)
                if (index < minOf(records.length(), 5) - 1) {
                    historyRows.addView(View(this).apply {
                        setBackgroundColor(Color.rgb(55, 65, 75))
                        layoutParams = LinearLayout.LayoutParams(-1, dp(1))
                    })
                }
            }
        }
        fun saveSignalHistory(issuedAt: Long, market: String, direction: String, buy: Int, sell: Int, factors: List<String>) {
            val records = runCatching {
                org.json.JSONArray(historyPrefs.getString("signal_history", "[]") ?: "[]")
            }.getOrElse { org.json.JSONArray() }
            // Repeated broadcasts for one issued signal must not create duplicate rows.
            for (index in 0 until records.length()) {
                if (records.optJSONObject(index)?.optLong("issuedAt") == issuedAt) return
            }
            val updated = org.json.JSONArray()
            updated.put(org.json.JSONObject().apply {
                put("issuedAt", issuedAt)
                put("time", SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(issuedAt)))
                put("market", market)
                put("direction", direction)
                put("buyScore", buy)
                put("sellScore", sell)
                put("factors", factors.joinToString(" | "))
                put("result", "MENUNGGU")
                put("strategy", "mode5")
            })
            for (index in 0 until minOf(records.length(), 4)) {
                records.optJSONObject(index)?.let { updated.put(it) }
            }
            historyPrefs.edit().putString("signal_history", updated.toString()).apply()
            refreshSignalHistory()
        }
        fun confirmLatestHistoryOutcome(outcome: String, strategyPrefix: String): Boolean {
            val records = runCatching {
                org.json.JSONArray(historyPrefs.getString("signal_history", "[]") ?: "[]")
            }.getOrElse { org.json.JSONArray() }
            var updated = false
            for (index in 0 until records.length()) {
                val item = records.optJSONObject(index) ?: continue
                if (item.optString("strategy") == strategyPrefix &&
                    item.optString("result") == "MENUNGGU") {
                    item.put("result", outcome)
                    updated = true
                    break
                }
            }
            if (updated) {
                historyPrefs.edit().putString("signal_history", records.toString()).apply()
                refreshSignalHistory()
            }
            return updated
        }
        fun recordAutomaticOutcome(issuedAt: Long, outcome: String) {
            val records = runCatching { org.json.JSONArray(historyPrefs.getString("signal_history", "[]") ?: "[]") }.getOrElse { org.json.JSONArray() }
            for (index in 0 until records.length()) {
                val item = records.optJSONObject(index) ?: continue
                if (item.optLong("issuedAt") == issuedAt && item.optString("result") == "MENUNGGU") {
                    item.put("result", outcome)
                    val prefix = item.optString("strategy", "mode5")
                    val key = when (outcome) {
                        "WIN" -> "${prefix}_win"
                        "LOSS" -> "${prefix}_loss"
                        "DRAW" -> "${prefix}_draw"
                        else -> null
                    }
                    if (key != null) statsPrefs.edit().putInt(key, statsPrefs.getInt(key, 0) + 1).apply()
                    break
                }
            }
            historyPrefs.edit().putString("signal_history", records.toString()).apply()
            refreshWinLossStats()
            refreshSignalHistory()
        }
        confirmHistoryOutcome = { outcome, strategyPrefix ->
            confirmLatestHistoryOutcome(outcome, strategyPrefix)
        }
        historyBody.addView(historyRows)
        val exportCsv = text("EXPORT LOG CSV", 9f, cyan, true).apply {
            gravity = Gravity.CENTER
            background = shape(Color.rgb(28, 34, 43), Color.rgb(0, 214, 154))
            setPadding(dp(6), dp(4), dp(6), dp(4))
            setOnClickListener {
                val records = org.json.JSONArray(historyPrefs.getString("signal_history", "[]") ?: "[]")
                val csv = StringBuilder("waktu,market,sinyal,buy_score,sell_score,faktor,hasil\\n")
                for (i in 0 until records.length()) {
                    val item = records.optJSONObject(i) ?: continue
                    val values = listOf(item.optString("time"), item.optString("market"), item.optString("direction"), item.optInt("buyScore").toString(), item.optInt("sellScore").toString(), item.optString("factors"), item.optString("result"))
                    csv.append(values.joinToString(",") { it.replace(",", ";").replace("\n", " ") }).append("\n")
                }
                val share = Intent(Intent.ACTION_SEND).apply { type = "text/csv"; putExtra(Intent.EXTRA_SUBJECT, "GENJUR AI Stockity signal log"); putExtra(Intent.EXTRA_TEXT, csv.toString()) }
                startActivity(Intent.createChooser(share, "Ekspor log CSV").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        historyBody.addView(exportCsv)
        content.addView(card("History sinyal • 3 terbaru", historyBody, cyan),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        refreshSignalHistory()

        // Expand dashboard cards to use available panel height, removing the
        // large unused area below signal history on taller screens.
        // Give the factor section most of the available height for descriptions plus score contributions.
        val dashboardHeightWeights = floatArrayOf(0.70f, 0.78f, 0.78f, 0.58f, 4.05f, 0.65f)
        content.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (content.height <= 0 || content.childCount != dashboardHeightWeights.size) return
                content.viewTreeObserver.removeOnGlobalLayoutListener(this)
                val children = (0 until content.childCount).map { content.getChildAt(it) }
                val usedHeight = children.sumOf { child ->
                    val lp = child.layoutParams as LinearLayout.LayoutParams
                    child.measuredHeight + lp.topMargin + lp.bottomMargin
                }
                val extraHeight = (content.height - usedHeight).coerceAtLeast(0)
                if (extraHeight == 0) return
                val totalWeight = dashboardHeightWeights.sum()
                var assigned = 0
                children.forEachIndexed { index, child ->
                    val addition = if (index == children.lastIndex) extraHeight - assigned
                        else (extraHeight * dashboardHeightWeights[index] / totalWeight).toInt()
                    assigned += addition
                    val lp = child.layoutParams as LinearLayout.LayoutParams
                    lp.height = child.measuredHeight + addition
                    child.layoutParams = lp
                    if (child is LinearLayout) {
                        child.gravity = child.gravity or Gravity.CENTER_VERTICAL
                        if (child === scoreSides) {
                            for (i in 0 until child.childCount) {
                                val scoreCard = child.getChildAt(i)
                                val scoreLp = scoreCard.layoutParams as LinearLayout.LayoutParams
                                scoreLp.height = lp.height
                                scoreCard.layoutParams = scoreLp
                            }
                        }
                    }
                }
            }
        })

        val signalDirectionView = signal.getChildAt(0) as TextView
        val signalSubtitleView = signal.getChildAt(1) as TextView
        val scoreValueView = score.getChildAt(0) as TextView

        var entryAtMillis = 0L
        var expiryAtMillis = 0L
        var signalScoreVisibleUntilMillis = 0L
        var latestAnalysisScore = "--"
        var activeSignalDirection: String? = null
        // Locks every published M5 decision (BUY, SELL, or WAIT) until its expiry.
        var snapshotLockedUntilMillis = 0L
        val signalExpiryHandler = Handler(Looper.getMainLooper())
        var lastSoundIssuedAt = 0L

        fun refreshSignalScoreVisibility(now: Long = System.currentTimeMillis()) {
            val intervalMillis = 5L * 60_000L
            val remainder = now % intervalMillis
            val remainingMillis = if (remainder == 0L) intervalMillis else intervalMillis - remainder
            val inFinalMinute = remainingMillis in 1L..60_000L
            val withinSignalExpiry = signalScoreVisibleUntilMillis > 0L && now < signalScoreVisibleUntilMillis
            // Freeze the visible score while the dashboard is full screen.
            // The reader continues calculating and broadcasting fresh values.
            if (minimized) {
                scoreValueView.text = if (inFinalMinute || withinSignalExpiry) latestAnalysisScore else "--"
            }
        }

        fun showWaiting() {
            val now = System.currentTimeMillis()
            if (now < snapshotLockedUntilMillis) return
            snapshotLockedUntilMillis = 0L
            activeSignalDirection = null
            entryAtMillis = 0L
            expiryAtMillis = 0L
            signalDirectionView.text = "⏸ WAIT"
            signalDirectionView.setTextColor(amber)
            signalSubtitleView.text = "Menunggu sinyal valid"
            compactSignalView.text = "⏸ WAIT"
            compactSignalView.setTextColor(amber)
            compactScoreView.text = "BUY --  |  SELL --"
            expiryCountdownView.text = "1 MENIT"
            expiryCountdownView.setTextColor(cyan)
        }

        signalReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ACTION_NEW_SIGNAL) return
                if (intent.hasExtra(EXTRA_OUTCOME_ISSUED_AT)) {
                    recordAutomaticOutcome(intent.getLongExtra(EXTRA_OUTCOME_ISSUED_AT, 0L), intent.getStringExtra(EXTRA_OUTCOME_RESULT) ?: "TIDAK VALID")
                    return
                }
                val buyScore = intent.getIntExtra(EXTRA_BUY_SCORE, -1)
                val sellScore = intent.getIntExtra(EXTRA_SELL_SCORE, -1)
                val issued = intent.getLongExtra(EXTRA_ISSUED_AT, System.currentTimeMillis())
                val entryAt = intent.getLongExtra(EXTRA_ENTRY_AT, 0L)
                val expiryAt = intent.getLongExtra(EXTRA_EXPIRY_AT, 0L)
                if (expiryAt > issued) signalScoreVisibleUntilMillis = expiryAt
                if (buyScore in 0..100 && sellScore in 0..100) {
                    latestAnalysisScore = maxOf(buyScore, sellScore).toString()
                }
                refreshSignalScoreVisibility()

                if (buyScore !in 0..100 || sellScore !in 0..100) {
                    showWaiting()
                    compactSignalView.text = "⏸ WAIT"
                    compactSignalView.setTextColor(amber)
                    return
                }
                val difference = kotlin.math.abs(buyScore - sellScore)
                val visualReason = intent.getStringExtra(EXTRA_REASON) ?: "Selisih BUY-SELL $difference poin"
                val visualDirection = intent.getStringExtra(EXTRA_DIRECTION) ?: "WAIT"
                if (entryAt <= issued || expiryAt <= entryAt) {
                    showWaiting()
                    return
                }
                if (snapshotLockedUntilMillis > System.currentTimeMillis() && issued < snapshotLockedUntilMillis) return

                if (visualDirection == "WAIT" || difference < MIN_SIGNAL_DIFFERENCE) {
                    // WAIT is a real decision snapshot too: preserve its scores and every
                    // factor readout/contribution until the same expiry as an ENTRY signal.
                    snapshotLockedUntilMillis = expiryAt
                    entryAtMillis = entryAt
                    expiryAtMillis = expiryAt
                    activeSignalDirection = null
                    signalDirectionView.text = "⏸  WAIT"
                    signalDirectionView.setTextColor(amber)
                    compactSignalView.text = "⏸ WAIT"
                    compactSignalView.setTextColor(amber)
                    latestAnalysisScore = maxOf(buyScore, sellScore).toString()
                    buyScoreValue.text = "$buyScore / 100"
                    sellScoreValue.text = "$sellScore / 100"
                    compactScoreView.text = "BUY $buyScore  |  SELL $sellScore"
                    compactScoreView.setTextColor(if (buyScore >= sellScore) buyGreen else Color.rgb(255, 69, 79))
                    differenceValue.text = "$difference poin"
                    differenceStatus.text = "SKOR DIKUNCI • WAIT"
                    differenceStatus.setTextColor(amber)
                    val waitDescriptions = intent.getStringArrayListExtra(EXTRA_VISUAL_FACTORS)
                    waitDescriptions?.let { values ->
                        names.forEachIndexed { index, name ->
                            factorDescriptionViews[name]?.text = values.getOrNull(index) ?: "Menunggu data visual"
                        }
                    }
                    val waitContributions = intent.getStringArrayListExtra(EXTRA_VISUAL_CONTRIBUTIONS)
                    waitContributions?.let { values ->
                        names.forEachIndexed { index, name ->
                            factorContributionViews[name]?.text = values.getOrNull(index) ?: "Menunggu skor"
                        }
                    }
                    refreshSignalScoreVisibility()
                    signalSubtitleView.text = "WAIT • $visualReason • Terkunci sampai expiry"
                    val waitMarket = marketValueView.text.toString().takeIf {
                        it.isNotBlank() && it != "Belum terbaca" && it != "Market tidak terbaca"
                    } ?: "Market tidak terbaca"
                    saveSignalHistory(issued, waitMarket, "WAIT", buyScore, sellScore,
                        waitContributions?.toList().orEmpty())
                    signalExpiryHandler.removeCallbacksAndMessages(null)
                    val expectedExpiry = expiryAtMillis
                    signalExpiryHandler.postDelayed({
                        if (snapshotLockedUntilMillis == expectedExpiry && System.currentTimeMillis() >= expectedExpiry) {
                            snapshotLockedUntilMillis = 0L
                            showWaiting()
                            differenceStatus.text = "ANALISIS TERBARU • Expiry WAIT tercapai"
                            differenceStatus.setTextColor(amber)
                            signalSubtitleView.text = "WAIT • Analisis dibuka kembali"
                            if (minimized) scoreValueView.text = "--"
                        }
                    }, (expiryAtMillis - System.currentTimeMillis()).coerceAtLeast(0L))
                    return
                }

                val calculatedDirection = visualDirection;
                // Play once only after a BUY/SELL signal passes every validity check.
                if (issued > lastSoundIssuedAt) {
                    lastSoundIssuedAt = issued
                    SignalSound.play(this@FloatingPanelService, calculatedDirection)
                }
                val scoreNumber = maxOf(buyScore, sellScore)
                // Apply the factor descriptions and weighted contributions from the exact
                // frame that emitted this signal, then hold them until the expiry timestamp.
                val signalFactorDescriptions = intent.getStringArrayListExtra(EXTRA_VISUAL_FACTORS)
                signalFactorDescriptions?.let { values ->
                    names.forEachIndexed { index, name ->
                        factorDescriptionViews[name]?.text = values.getOrNull(index) ?: "Menunggu data visual"
                    }
                }
                val signalFactorContributions = intent.getStringArrayListExtra(EXTRA_VISUAL_CONTRIBUTIONS)
                signalFactorContributions?.let { values ->
                    names.forEachIndexed { index, name ->
                        factorContributionViews[name]?.text = values.getOrNull(index) ?: "Menunggu skor"
                    }
                }
                // Freeze this signal snapshot until expiry; live analysis is displayed separately.
                signalSubtitleView.text = "$calculatedDirection • $buyScore/$sellScore • $visualReason"
                entryAtMillis = entryAt
                expiryAtMillis = expiryAt
                snapshotLockedUntilMillis = expiryAt
                activeSignalDirection = calculatedDirection
                // Lock the three comparison cards to the exact scores that issued this signal.
                // Live OCR and scoring continue; only these displayed values wait for expiry.
                buyScoreValue.text = "$buyScore / 100"
                sellScoreValue.text = "$sellScore / 100"
                compactScoreView.text = "BUY $buyScore  |  SELL $sellScore"
                compactScoreView.setTextColor(if (buyScore >= sellScore) buyGreen else Color.rgb(255, 69, 79))
                differenceValue.text = "$difference poin"
                differenceStatus.text = "SKOR SAAT SINYAL • $calculatedDirection"
                differenceStatus.setTextColor(if (calculatedDirection == "BUY") buyGreen else Color.rgb(255, 69, 79))
                signalDirectionView.text = if (calculatedDirection == "BUY") "↑  BUY" else "↓  SELL"
                compactSignalView.text = if (calculatedDirection == "BUY") "↑ BUY" else "↓ SELL"
                compactSignalView.setTextColor(if (calculatedDirection == "BUY") buyGreen else Color.rgb(255, 69, 79))
                signalDirectionView.setTextColor(if (calculatedDirection == "BUY") buyGreen else Color.rgb(255, 69, 79))
                latestAnalysisScore = scoreNumber.toString()
                refreshSignalScoreVisibility()
                val historyMarket = marketValueView.text.toString().takeIf {
                    it.isNotBlank() && it != "Belum terbaca" && it != "Market tidak terbaca"
                } ?: "Market tidak terbaca"
                saveSignalHistory(issued, historyMarket, calculatedDirection, buyScore, sellScore, intent.getStringArrayListExtra(EXTRA_VISUAL_CONTRIBUTIONS)?.toList().orEmpty())
                signalExpiryHandler.removeCallbacksAndMessages(null)
                val expectedExpiry = expiryAtMillis
                signalExpiryHandler.postDelayed({
                    if (expiryAtMillis == expectedExpiry && System.currentTimeMillis() >= expectedExpiry) {
                        snapshotLockedUntilMillis = 0L
                        showWaiting()
                        differenceStatus.text = "ANALISIS TERBARU • Waktu expiry tercapai"
                        differenceStatus.setTextColor(amber)
                        signalSubtitleView.text = "WAIT • Waktu expiry telah tercapai"
                        if (minimized) scoreValueView.text = "--"
                    }
                }, (expiryAtMillis - System.currentTimeMillis()).coerceAtLeast(0L))
            }
        }
        val signalFilter = IntentFilter(ACTION_NEW_SIGNAL)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(signalReceiver, signalFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(signalReceiver, signalFilter)
        }
        showWaiting()

        var currentScreenMarket: String? = null
        var currentScreenPayout: String? = null
        screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ScreenReaderService.ACTION_SCREEN_READER_UPDATE) return
                val detectedMarket = intent.getStringExtra(ScreenReaderService.EXTRA_MARKET)?.trim()?.takeIf { it.isNotEmpty() }
                val detectedPayout = intent.getStringExtra(ScreenReaderService.EXTRA_PAYOUT)?.trim()?.takeIf { it.isNotEmpty() }
                val status = intent.getStringExtra(ScreenReaderService.EXTRA_STATUS) ?: "Menunggu pembacaan layar"
                // Clear all old chart data whenever foreground-app verification says
                // Stockity is not active or Usage Access has been revoked/missing.
                // The chart itself does not display the Stockity brand name.
                val screenIsNotStockity =
                    status.contains("Layar bukan Stockity", ignoreCase = true) ||
                    status.contains("Aplikasi Stockity tidak aktif", ignoreCase = true) ||
                    status.contains("Izin akses penggunaan aplikasi belum diberikan", ignoreCase = true)
                if (screenIsNotStockity && (snapshotLockedUntilMillis == 0L || System.currentTimeMillis() >= snapshotLockedUntilMillis)) {
                    currentScreenMarket = null
                    currentScreenPayout = null
                    showWaiting()
                    if (minimized) {
                        buyScoreValue.text = "-- / 100"
                        sellScoreValue.text = "-- / 100"
                        compactScoreView.text = "BUY --  |  SELL --"
                        compactScoreView.setTextColor(muted)
                        differenceValue.text = "-- poin"
                        differenceStatus.text = "WAIT • Menunggu chart Stockity"
                        differenceStatus.setTextColor(amber)
                        scoreValueView.text = "--"
                        factorDescriptionViews.values.forEach { it.text = "Belum tersedia" }
                        factorContributionViews.values.forEach { it.text = "Menunggu skor" }
                    }
                    signalSubtitleView.text = "Menunggu chart Stockity"
                    signalDirectionView.text = "⏸ WAIT"
                    signalDirectionView.setTextColor(amber)
                    compactSignalView.text = "⏸ WAIT"
                    compactSignalView.setTextColor(amber)
                }
                // The reader's stabilizer already tolerates a few transient OCR misses.
                // Once it reports "Market tidak terbaca", the previous identity has expired;
                // clear it here instead of keeping a stale market on the panel indefinitely.
                val marketReadExpired = !screenIsNotStockity &&
                    detectedMarket == null &&
                    status.contains("Market tidak terbaca", ignoreCase = true)
                if (marketReadExpired) {
                    currentScreenMarket = null
                    currentScreenPayout = null
                }
                // A newly recognized market replaces the previous identity immediately.
                if (detectedMarket != null && detectedMarket != currentScreenMarket &&
                    (snapshotLockedUntilMillis == 0L || System.currentTimeMillis() >= snapshotLockedUntilMillis)) {
                    currentScreenMarket = detectedMarket
                    currentScreenPayout = null
                    showWaiting()
                    if (minimized) {
                        buyScoreValue.text = "-- / 100"
                        sellScoreValue.text = "-- / 100"
                        differenceValue.text = "-- poin"
                        differenceStatus.text = "ANALISIS TERBARU • Market baru, menunggu analisis"
                        differenceStatus.setTextColor(amber)
                        scoreValueView.text = "--"
                        factorDescriptionViews.values.forEach { it.text = "Menunggu data visual" }
                        factorContributionViews.values.forEach { it.text = "Menunggu skor" }
                    }
                    signalSubtitleView.text = "Market baru • menunggu analisis"
                    signalDirectionView.text = "⏸  WAIT"
                    signalDirectionView.setTextColor(amber)
                    compactSignalView.text = "⏸ WAIT"
                    compactSignalView.setTextColor(amber)
                }
                val visualFactors = intent.getStringArrayListExtra(ScreenReaderService.EXTRA_VISUAL_FACTORS)
                // Full-screen mode freezes only the score/factor presentation.
                // OCR, market detection, candle analysis and signal processing keep running.
                val signalSnapshotActive = snapshotLockedUntilMillis > System.currentTimeMillis()
                if (!screenIsNotStockity && minimized && !signalSnapshotActive) {
                    val liveBuy = intent.getIntExtra(ScreenReaderService.EXTRA_LIVE_BUY_SCORE, -1)
                    val liveSell = intent.getIntExtra(ScreenReaderService.EXTRA_LIVE_SELL_SCORE, -1)
                    val liveDirection = intent.getStringExtra(ScreenReaderService.EXTRA_LIVE_DIRECTION) ?: "WAIT"
                    val liveReason = intent.getStringExtra(ScreenReaderService.EXTRA_LIVE_REASON) ?: "Menunggu analisis"
                    val liveContributions = intent.getStringArrayListExtra(ScreenReaderService.EXTRA_LIVE_CONTRIBUTIONS)
                    if (liveBuy in 0..100 && liveSell in 0..100) {
                        buyScoreValue.text = "$liveBuy / 100"
                        sellScoreValue.text = "$liveSell / 100"
                        compactScoreView.text = "BUY $liveBuy  |  SELL $liveSell"
                        compactScoreView.setTextColor(if (liveBuy >= liveSell) buyGreen else Color.rgb(255, 69, 79))
                        differenceValue.text = "${kotlin.math.abs(liveBuy - liveSell)} poin"
                        differenceStatus.text = "ANALISIS TERBARU • $liveDirection • $liveReason"
                        differenceStatus.setTextColor(when (liveDirection) {
                            "BUY" -> buyGreen
                            "SELL" -> Color.rgb(255, 69, 79)
                            else -> amber
                        })
                        if (activeSignalDirection == null || System.currentTimeMillis() >= expiryAtMillis) {
                            latestAnalysisScore = maxOf(liveBuy, liveSell).toString()
                        }
                        refreshSignalScoreVisibility()
                        if (liveContributions != null) names.forEachIndexed { index, name ->
                            factorContributionViews[name]?.text = liveContributions.getOrNull(index) ?: "Menunggu skor"
                        }
                    } else {
                        buyScoreValue.text = "-- / 100"
                        sellScoreValue.text = "-- / 100"
                        differenceValue.text = "-- poin"
                        if (activeSignalDirection == null || System.currentTimeMillis() >= expiryAtMillis) {
                            latestAnalysisScore = "--"
                        }
                        refreshSignalScoreVisibility()
                        differenceStatus.text = "ANALISIS TERBARU • Menunggu data visual"
                        differenceStatus.setTextColor(amber)
                        factorContributionViews.values.forEach { it.text = "Menunggu skor" }
                    }
                    if (visualFactors != null) names.forEachIndexed { index, name ->
                        factorDescriptionViews[name]?.text = visualFactors.getOrNull(index) ?: "Menunggu data visual"
                    } else {
                        factorDescriptionViews.values.forEach { it.text = "Menunggu data visual" }
                    }
                }
                if (detectedPayout != null) currentScreenPayout = detectedPayout
                // Keep the last confirmed identity and payout through short OCR misses.
                // A real market switch above clears the old payout before new data arrives.
                marketValueView.text = currentScreenMarket ?: "Market tidak terbaca"
                marketPayoutView.text = "Payout: " + (currentScreenPayout ?: "--")
                compactPayoutView.text = "PAYOUT: " + (currentScreenPayout ?: "--")
                compactMarketView.text = "MARKET: " + (currentScreenMarket ?: "--")
            }
        }
        val screenFilter = IntentFilter(ScreenReaderService.ACTION_SCREEN_READER_UPDATE)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, screenFilter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(screenReceiver, screenFilter)
        }

        val clockTick = object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                val intervalMillis = 5L * 60_000L
                val remainder = now % intervalMillis
                val remainingMillis = if (remainder == 0L) intervalMillis else intervalMillis - remainder
                val remainingSeconds = ((remainingMillis + 999L) / 1000L).coerceAtLeast(0L)
                val countdownText = "%02d:%02d".format(
                    remainingSeconds / 60L, remainingSeconds % 60L
                )
                strategyCountdownView.text = countdownText
                compactCountdownView.text = countdownText
                refreshSignalScoreVisibility(now)
                if (activeSignalDirection != null && entryAtMillis > 0L && now >= entryAtMillis && now < expiryAtMillis) {
                    val expirySeconds = ((expiryAtMillis - now + 999L) / 1000L).coerceAtLeast(0L)
                    expiryCountdownView.text = "%02d:%02d".format(expirySeconds / 60L, expirySeconds % 60L)
                    expiryCountdownView.setTextColor(amber)
                } else {
                    expiryCountdownView.text = "1 MENIT"
                    expiryCountdownView.setTextColor(cyan)
                }
                clockHandler.postDelayed(this, 1000L)
            }
        }
        clockHandler.post(clockTick)

        panel = root
        windowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 0 }

        header.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0
            var sy = 0
            var wx = 0
            var wy = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = e.rawX.toInt(); sy = e.rawY.toInt()
                        wx = windowParams.x; wy = windowParams.y
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (minimized) {
                            windowParams.x = wx + e.rawX.toInt() - sx
                            windowParams.y = wy + e.rawY.toInt() - sy
                            wm.updateViewLayout(panel, windowParams)
                        }
                        return true
                    }
                }
                return true
            }
        })
        wm.addView(panel, windowParams)
    }

    companion object {
        const val ACTION_NEW_SIGNAL = "com.genjur.stokityrobot.ACTION_NEW_SIGNAL"
        const val EXTRA_SCORE = "score"
        const val EXTRA_BUY_SCORE = "buy_score"
        const val EXTRA_SELL_SCORE = "sell_score"
        const val EXTRA_ISSUED_AT = "issued_at"
        const val EXTRA_ENTRY_AT = "entry_at"
        const val EXTRA_EXPIRY_AT = "expiry_at"
        const val EXTRA_REASON = "visual_reason"
        const val EXTRA_DIRECTION = "visual_direction"
        const val EXTRA_VISUAL_CONTRIBUTIONS = "visual_contributions"
        const val EXTRA_VISUAL_FACTORS = "visual_factors"
        const val EXTRA_OUTCOME_ISSUED_AT = "outcome_issued_at"
        const val EXTRA_OUTCOME_RESULT = "outcome_result"
        const val MIN_SIGNAL_DIFFERENCE = 15
    }

    override fun onDestroy() {
        clockHandler.removeCallbacksAndMessages(null)
        signalReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        if (::panel.isInitialized) wm.removeView(panel)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
