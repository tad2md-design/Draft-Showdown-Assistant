package com.draftassistant

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private var bubble: TextView? = null
    private var panel: LinearLayout? = null
    private var selecting: String? = null
    private var scanStatus: TextView? = null
    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scanStatus?.text = buildScanStatus()
        }
    }

    private val prefs by lazy { getSharedPreferences("draft_assistant", Context.MODE_PRIVATE) }
    private val bg = Color.rgb(13, 18, 34)
    private val panelBg = Color.rgb(21, 29, 51)
    private val accent = Color.rgb(123, 92, 255)
    private val white = Color.WHITE
    private val muted = Color.rgb(164, 176, 202)

    override fun onCreate() {
        super.onCreate()
        prefs.edit().putBoolean("panel_visible", false).apply()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, makeNotification())
        val filter = IntentFilter(ScreenCaptureService.ACTION_SCAN_UPDATE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(scanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(scanReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        showBubble()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try { unregisterReceiver(scanReceiver) } catch (_: Exception) { }
        removePanel()
        removeBubble()
        super.onDestroy()
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            WindowManager.LayoutParams.TYPE_PHONE

    private fun showBubble() {
        if (bubble != null) return
        val view = TextView(this).apply {
            text = "D"
            textSize = 20f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = shape(accent, 28, accent)
            elevation = dp(8).toFloat()
        }
        val params = WindowManager.LayoutParams(
            dp(58), dp(58), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(18)
            y = dp(190)
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(5)) moved = true
                    if (moved) {
                        params.x = (startX - dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        try { windowManager.updateViewLayout(view, params) } catch (_: Exception) { }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) showPanel()
                    true
                }
                else -> true
            }
        }
        bubble = view
        try {
            windowManager.addView(view, params)
        } catch (_: Exception) {
            bubble = null
            stopSelf()
        }
    }

    private fun showPanel() {
        if (panel != null) return
        removeBubble()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(15))
            background = shape(panelBg, 20, Color.rgb(61, 72, 105))
            elevation = dp(12).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("DRAFT ASSISTANT", 13, white, true),
            LinearLayout.LayoutParams(0, dp(38), 1f))
        header.addView(smallControl("⌄", muted) {
            removePanel()
            showBubble()
        })
        header.addView(smallControl("×", Color.rgb(255, 135, 150)) { stopSelf() })
        root.addView(header)
        root.addView(text("QUICK PICK", 10, muted, true).apply {
            setPadding(0, dp(3), 0, dp(8))
        })

        val main = prefs.getString("main_pick", "").orEmpty().ifBlank { "SELECT" }
        val left = prefs.getString("left_pick", "").orEmpty().ifBlank { "SELECT" }
        root.addView(pickButton("MAIN PICK", main) {
            selecting = "main"
            renderSelection(root)
        })
        root.addView(space(8))
        root.addView(pickButton("LEFT PICK", left) {
            selecting = "left"
            renderSelection(root)
        })
        root.addView(space(8))
        root.addView(text("Nastav si jednotky v aplikaci Draft Assistant.", 10, muted, false))
        scanStatus = text(buildScanStatus(), 11, Color.rgb(190, 220, 255), true).apply {
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(scanStatus)

        panel = root
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val params = WindowManager.LayoutParams(
            (screenWidth - dp(28)).coerceAtLeast(dp(250)),
            (screenHeight / 3).coerceAtLeast(dp(190)),
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            x = 0
            y = 0
        }
        try {
            windowManager.addView(root, params)
            prefs.edit().putBoolean("panel_visible", true).apply()
        } catch (_: Exception) {
            panel = null
            prefs.edit().putBoolean("panel_visible", false).apply()
            showBubble()
        }
    }

    private fun renderSelection(root: LinearLayout) {
        root.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val targetTitle = if (selecting == "main") "MAIN PICK" else "LEFT PICK"
        header.addView(text("VYBER " + targetTitle, 12, white, true),
            LinearLayout.LayoutParams(0, dp(38), 1f))
        header.addView(smallControl("ZPĚT", muted) {
            selecting = null
            removePanel()
            showPanel()
        })
        header.addView(smallControl("×", Color.rgb(255, 135, 150)) { stopSelf() })
        root.addView(header)

        val units = prefs.getString("owned_units", prefs.getString("units", "")).orEmpty()
            .split("\n").map { it.trim() }.filter { it.isNotEmpty() }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(list)
        root.addView(scroll)

        if (units.isEmpty()) {
            list.addView(text("Nejdřív přidej jednotky v hlavní aplikaci.", 12, muted, false))
        } else {
            units.forEach { unit ->
                val item = TextView(this).apply {
                    text = unit
                    textSize = 13f
                    setTextColor(white)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), 0, dp(12), 0)
                    background = shape(bg, 10, Color.rgb(48, 59, 88))
                    setOnClickListener {
                        val key = if (selecting == "main") "main_pick" else "left_pick"
                        prefs.edit().putString(key, unit).apply()
                        selecting = null
                        removePanel()
                        showPanel()
                    }
                }
                list.addView(item, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(40)
                ).apply { topMargin = dp(6) })
            }
        }
    }


    private fun buildScanStatus(): String {
        val found = prefs.getString("detected_units", "").orEmpty()
            .split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val cards = prefs.getString("detected_cards", "").orEmpty()
            .split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val autoEnabled = prefs.getBoolean("auto_pick_enabled", false)
        val autoStatus = when {
            !autoEnabled -> "AUTO PICK: vypnutý"
            prefs.getBoolean("panel_visible", false) -> "AUTO PICK: sbal panel, aby nezakrýval hru"
            !AutoPickAccessibilityService.isConnected() ->
                "AUTO PICK: povol službu v Nastavení přístupnosti"
            else -> "AUTO PICK: " + prefs.getString("auto_pick_status", "čekám na nabídku")
        }

        if (cards.isEmpty()) {
            val scanStatus = if (found.isEmpty()) {
                "ROZPOZNÁNÍ: Zatím nebyly nalezeny žádné názvy jednotek."
            } else {
                "ROZPOZNÁNÍ: Jednotky vidím, ale text nabídkových karet zatím ne."
            }
            return scanStatus + "\n" + autoStatus
        }

        val main = prefs.getString("main_pick", "").orEmpty()
        val left = prefs.getString("left_pick", "").orEmpty()
        val recommendation = DraftPicker.recommend(cards, main, left)
        val recommendationText = recommendation?.let { "DOPORUČENÍ: $it" }
            ?: "DOPORUČENÍ: MAIN ani LEFT PICK jsem v kartách nenašel."
        return recommendationText + "\n" + autoStatus + "\nKARTY: " + cards.joinToString(" · ")
    }

    private fun pickButton(title: String, value: String, action: () -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = shape(bg, 12, Color.rgb(53, 65, 98))
            addView(text(title, 9, muted, true))
            addView(text(value, 14, white, true).apply { setPadding(0, dp(3), 0, 0) })
            setOnClickListener { action() }
        }

    private fun smallControl(title: String, color: Int, action: () -> Unit) =
        TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(color)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(9), 0, dp(9), 0)
            setOnClickListener { action() }
        }

    private fun text(value: String, size: Int, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun space(height: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    private fun shape(color: Int, radius: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun removePanel() {
        panel?.let {
            try { windowManager.removeView(it) } catch (_: Exception) { }
        }
        panel = null
        prefs.edit().putBoolean("panel_visible", false).apply()
    }

    private fun removeBubble() {
        bubble?.let {
            try { windowManager.removeView(it) } catch (_: Exception) { }
        }
        bubble = null
    }

    private fun makeNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Draft Assistant běží")
            .setContentText("Plovoucí kolečko je připravené.")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Draft Assistant", NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val CHANNEL_ID = "draft_assistant_overlay"
        private const val NOTIFICATION_ID = 74
    }
}
