package com.draftassistant

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("draft_assistant", Context.MODE_PRIVATE) }
    private lateinit var unitsContainer: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var nameInput: EditText
    private lateinit var autoStartSwitch: Switch

    private val bg = Color.rgb(10, 14, 28)
    private val cardColor = Color.rgb(20, 27, 47)
    private val accent = Color.rgb(123, 92, 255)
    private val muted = Color.rgb(160, 172, 198)
    private val white = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(32))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(label("DRAFT SHOWDOWN", 13, muted, true))
        root.addView(label("ASSISTANT", 31, white, true).apply {
            setPadding(0, dp(4), 0, dp(3))
        })
        root.addView(label("Your picks. Always within reach.", 14, muted, false))
        root.addView(space(22))

        val overlayCard = makeCard()
        overlayCard.addView(label("FLOATING CONTROL", 12, muted, true))
        overlayCard.addView(label("Ovládání nad hrou", 20, white, true).apply {
            setPadding(0, dp(8), 0, dp(4))
        })
        overlayCard.addView(label(
            "Spusť malé plovoucí kolečko. Klepnutím ho rozbalíš, šipkou zmenšíš a křížkem zavřeš.",
            13, muted, false
        ))
        statusText = label("", 12, muted, true).apply {
            setPadding(0, dp(12), 0, dp(10))
        }
        overlayCard.addView(statusText)
        overlayCard.addView(actionButton("SPUSTIT PLOVOUCÍ PANEL") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                startActivityForResult(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                    REQUEST_OVERLAY
                )
            } else {
                startOverlay()
            }
        })
        root.addView(overlayCard)
        root.addView(space(10))

        autoStartSwitch = Switch(this).apply {
            text = "AUTO START"
            textSize = 14f
            setTextColor(white)
            isChecked = prefs.getBoolean("auto_start", false)
            setOnCheckedChangeListener { _, enabled ->
                prefs.edit().putBoolean("auto_start", enabled).apply()
                if (enabled) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this@MainActivity)) {
                        startActivityForResult(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                            REQUEST_OVERLAY
                        )
                    } else {
                        startOverlay()
                    }
                } else {
                    stopService(Intent(this@MainActivity, OverlayService::class.java))
                    statusText.text = "Automatické spuštění je vypnuté."
                }
            }
        }
        overlayCard.addView(autoStartSwitch)
        overlayCard.addView(label(
            "ON = plovoucí kolečko se spustí při otevření aplikace. OFF = nespustí se automaticky.",
            11, muted, false
        ).apply { setPadding(0, dp(5), 0, 0) })
        root.addView(space(16))

        val unitsCard = makeCard()
        unitsCard.addView(label("MOJE JEDNOTKY", 12, muted, true))
        unitsCard.addView(label("Všechny jednotky", 20, white, true).apply {
            setPadding(0, dp(8), 0, dp(5))
        })
        unitsCard.addView(label(
            "Zaškrtni OWNED u jednotek, které máš odemčené. Nezaškrtnuté jednotky se v plovoucím výběru nezobrazí.",
            12, muted, false
        ).apply { setPadding(0, 0, 0, dp(12)) })
        unitsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        unitsCard.addView(unitsContainer)
        root.addView(unitsCard)
        root.addView(space(16))

        val info = makeCard()
        info.addView(label("JAK TO FUNGUJE", 12, muted, true))
        info.addView(label(
            "1. Přidej názvy jednotek, které vlastníš.\n" +
            "2. V plovoucím panelu nastav Main Pick a Left Pick.\n" +
            "3. Kolečko může zůstat viditelné i při otevřené hře.",
            14, white, false
        ).apply { setPadding(0, dp(10), 0, 0) })
        info.addView(space(10))
        info.addView(label(
            "Tato první verze je pomocný výběrový panel. Zatím neumí číst účet Google, načítat inventář hry ani sama potvrzovat výběr přímo ve hře.",
            12, muted, false
        ))
        root.addView(info)

        renderUnits()
        updateOverlayStatus()
        if (prefs.getBoolean("auto_start", false) &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))) {
            startOverlay()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::statusText.isInitialized) updateOverlayStatus()
    }

    @Deprecated("Deprecated in Android API; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OVERLAY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            // Start the panel after permission, even when AUTO START is off.
            if (Settings.canDrawOverlays(this)) startOverlay()
            updateOverlayStatus()
        }
    }

    private fun startOverlay() {
        val intent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
        statusText.text = "Panel se spouští…"
    }

    private fun updateOverlayStatus() {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        statusText.text = if (allowed) "✓ Povolení plovoucího okna je aktivní"
        else "Je potřeba povolit zobrazování přes ostatní aplikace."
    }

    private fun readUnits(): List<String> =
        prefs.getString("owned_units", prefs.getString("units", "")).orEmpty()
            .split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    private fun saveUnits(units: List<String>) {
        prefs.edit().putString("owned_units", units.joinToString("\n")).apply()
    }

    private fun renderUnits() {
        if (!::unitsContainer.isInitialized) return
        unitsContainer.removeAllViews()
        val owned = readUnits().toMutableSet()
        UnitRoster.all.forEach { unit ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = rounded(Color.rgb(14, 21, 39), 10, Color.rgb(42, 52, 78))
                setOnClickListener {
                    if (owned.contains(unit)) owned.remove(unit) else owned.add(unit)
                    saveUnits(UnitRoster.all.filter { owned.contains(it) })
                    renderUnits()
                }
            }
            row.addView(label(unit, 14, white, true),
                LinearLayout.LayoutParams(0, dp(38), 1f))
            val state = label(if (owned.contains(unit)) "✓ OWNED" else "＋ OWN",
                11, if (owned.contains(unit)) Color.rgb(105, 230, 160) else muted, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(7), dp(8), dp(7))
            }
            row.addView(state)
            unitsContainer.addView(row)
            unitsContainer.addView(space(6))
        }
        unitsContainer.addView(label(
            "Vlastníš ${owned.size} / ${UnitRoster.all.size} jednotek",
            12, muted, true
        ).apply { setPadding(0, dp(8), 0, 0) })
    }

    private fun makeCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(cardColor, 18, Color.rgb(38, 48, 75))
        elevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun actionButton(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        textSize = 12f
        isAllCaps = false
        setTextColor(white)
        typeface = Typeface.DEFAULT_BOLD
        background = rounded(accent, 13, accent)
        setPadding(dp(12), dp(5), dp(12), dp(5))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(50)
        )
    }

    private fun space(height: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    private fun rounded(color: Int, radius: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_OVERLAY = 2301
    }
}
