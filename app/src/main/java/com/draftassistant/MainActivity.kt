package com.draftassistant

import android.app.Activity
import android.media.projection.MediaProjectionManager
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
    private lateinit var autoPickSwitch: Switch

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
        overlayCard.addView(space(8))
        overlayCard.addView(actionButton("ZAPNOUT ROZPOZNÁVÁNÍ HRY") {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
        })
        overlayCard.addView(space(5))
        overlayCard.addView(actionButton("VYPNOUT ROZPOZNÁVÁNÍ") {
            stopService(Intent(this, ScreenCaptureService::class.java))
            statusText.text = "Rozpoznávání obrazovky je vypnuté."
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

        autoPickSwitch = Switch(this).apply {
            text = "AUTO PICK — SAMOVÝBĚR KARET"
            textSize = 14f
            setTextColor(white)
            isChecked = prefs.getBoolean("auto_pick_enabled", false)
            setOnCheckedChangeListener { _, enabled ->
                prefs.edit().putBoolean("auto_pick_enabled", enabled).apply()
                if (enabled) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                        prefs.edit().putBoolean("auto_pick_enabled", false).apply()
                        autoPickSwitch.isChecked = false
                        statusText.text = "Automatický výběr potřebuje Android 7.0 nebo novější."
                    } else if (!AutoPickAccessibilityService.isEnabled(this@MainActivity)) {
                        statusText.text = "Povol Draft Assistant Auto Pick v Nastavení přístupnosti."
                        openAccessibilitySettings()
                    } else {
                        statusText.text = "AUTO PICK je zapnutý. Nech plovoucí panel sbalený."
                    }
                } else {
                    statusText.text = "Automatický výběr je vypnutý."
                }
            }
        }
        overlayCard.addView(space(10))
        overlayCard.addView(autoPickSwitch)
        overlayCard.addView(label(
            "ON = aplikace sama klepne na doporučenou kartu. Vyžaduje povolení služby v Nastavení přístupnosti.",
            11, muted, false
        ).apply { setPadding(0, dp(5), 0, dp(5)) })
        overlayCard.addView(actionButton("NASTAVENÍ PŘÍSTUPNOSTI") {
            openAccessibilitySettings()
        })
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
            "3. Zapni AUTO PICK a povol službu v Nastavení přístupnosti.\n" +
            "4. Zapni rozpoznávání hry a plovoucí panel sbal.",
            14, white, false
        ).apply { setPadding(0, dp(10), 0, 0) })
        info.addView(space(10))
        info.addView(label(
            "AUTO PICK klepne na nalezenou kartu podle pořadí MAIN PICK → LEFT PICK. Před hraním ověř, že OCR správně rozpoznává karty; při nejasné nabídce aplikace raději nic nevybere.",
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
            if (Settings.canDrawOverlays(this)) startOverlay()
            updateOverlayStatus()
        } else if (requestCode == REQUEST_CAPTURE) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                val capture = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(capture)
                else startService(capture)
                statusText.text = "Rozpoznávání obrazovky je spuštěné."
            } else {
                statusText.text = "Sdílení obrazovky nebylo povoleno."
            }
        }
    }

    private fun startOverlay() {
        val intent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
        statusText.text = "Panel se spouští…"
    }

    private fun updateOverlayStatus() {
        val overlayAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        val autoPickEnabled = prefs.getBoolean("auto_pick_enabled", false)
        val accessibilityEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            AutoPickAccessibilityService.isEnabled(this)

        statusText.text = when {
            !overlayAllowed -> "Je potřeba povolit zobrazování přes ostatní aplikace."
            autoPickEnabled && Build.VERSION.SDK_INT < Build.VERSION_CODES.N ->
                "AUTO PICK vyžaduje Android 7.0 nebo novější."
            autoPickEnabled && !accessibilityEnabled ->
                "AUTO PICK je zapnutý. Ještě povol službu v Nastavení přístupnosti."
            autoPickEnabled ->
                "✓ AUTO PICK připravený. Nech plovoucí panel sbalený."
            else -> "✓ Povolení plovoucího okna je aktivní"
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            statusText.text = "Nastavení přístupnosti se nepodařilo otevřít."
        }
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

        // Two-column collection grid inspired by the actual Draft Showdown unit cards.
        var row: LinearLayout? = null
        UnitRoster.all.forEachIndexed { index, unit ->
            if (index % 2 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                }
                unitsContainer.addView(row)
            }

            val isOwned = owned.contains(unit)
            val palette = listOf(
                Color.rgb(91, 157, 238),
                Color.rgb(190, 94, 204),
                Color.rgb(235, 174, 103),
                Color.rgb(75, 166, 154)
            )
            val baseColor = palette[index % palette.size]
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(9))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(
                        Color.rgb(
                            (Color.red(baseColor) + 28).coerceAtMost(255),
                            (Color.green(baseColor) + 28).coerceAtMost(255),
                            (Color.blue(baseColor) + 28).coerceAtMost(255)
                        ),
                        Color.rgb(
                            (Color.red(baseColor) * 0.62).toInt(),
                            (Color.green(baseColor) * 0.62).toInt(),
                            (Color.blue(baseColor) * 0.62).toInt()
                        )
                    )
                ).apply {
                    cornerRadius = dp(15).toFloat()
                    setStroke(dp(if (isOwned) 2 else 1),
                        if (isOwned) Color.rgb(105, 235, 155) else Color.rgb(76, 86, 124))
                }
                isClickable = true
                isFocusable = true
                elevation = dp(2).toFloat()
                setOnClickListener {
                    if (owned.contains(unit)) owned.remove(unit) else owned.add(unit)
                    saveUnits(UnitRoster.all.filter { owned.contains(it) })
                    renderUnits()
                }
            }

            val emblem = TextView(this).apply {
                text = unit.take(2).uppercase()
                textSize = 21f
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = rounded(Color.argb(65, 255, 255, 255), 28,
                    Color.argb(110, 255, 255, 255))
                layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            }
            card.addView(emblem)
            card.addView(label(unit, 14, white, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(7), 0, dp(5))
            })
            card.addView(label(if (isOwned) "✓ OWNED" else "＋ ADD", 10,
                if (isOwned) Color.rgb(210, 255, 224) else Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(5), dp(8), dp(5))
                background = rounded(
                    if (isOwned) Color.rgb(35, 115, 76) else Color.argb(65, 20, 25, 45),
                    12, Color.argb(100, 255, 255, 255)
                )
            })
            row?.addView(card, LinearLayout.LayoutParams(0, dp(126), 1f).apply {
                setMargins(dp(3), dp(3), dp(3), dp(7))
            })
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
        private const val REQUEST_CAPTURE = 2302
    }
}
