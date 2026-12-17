package com.draftassistant

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val processing = AtomicBoolean(false)
    private var lastFrameAt = 0L

    private data class CardTarget(val text: String, val x: Float, val y: Float)
    private var candidateScreenKey: String? = null
    private var candidateFrames = 0
    private var lastTappedScreenKey: String? = null
    private var emptyFrames = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startCaptureForeground()
        if (projection != null) return START_STICKY

        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (code != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(code, data)
            val metrics = resources.displayMetrics
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            thread = HandlerThread("DraftScreenOCR").also { it.start() }
            handler = Handler(thread!!.looper)
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            reader?.setOnImageAvailableListener({ source ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastFrameAt < 1200L || !processing.compareAndSet(false, true)) {
                    source.acquireLatestImage()?.close()
                    return@setOnImageAvailableListener
                }
                val frame = source.acquireLatestImage()
                if (frame == null) {
                    processing.set(false)
                    return@setOnImageAvailableListener
                }
                lastFrameAt = now
                processImage(frame)
            }, handler)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopSelf()
                }
            }, handler)
            virtualDisplay = projection?.createVirtualDisplay(
                "DraftAssistantCapture", width, height,
                metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader?.surface, null, handler
            )
        } catch (_: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun processImage(image: Image) {
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val paddedWidth = plane.rowStride / plane.pixelStride
            val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(buffer)
            val croppedBitmap = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            padded.recycle()
            image.close()

            recognizer.process(InputImage.fromBitmap(croppedBitmap, 0))
                .addOnSuccessListener { result ->
                    val found = UnitRoster.all.filter { unit ->
                        containsUnit(result.text, unit)
                    }

                    // Use the complete OCR text block for recommendation (including
                    // effects on a separate line), but tap the unit-name line itself.
                    val cardTargets = result.textBlocks.mapNotNull { block ->
                        val cardText = block.text.replace(Regex("\\s+"), " ").trim()
                        if (cardText.isBlank() || UnitRoster.all.none { containsUnit(cardText, it) }) {
                            return@mapNotNull null
                        }

                        val unitLine = block.lines.firstOrNull { line ->
                            UnitRoster.all.any { containsUnit(line.text, it) }
                        }
                        val bounds = unitLine?.boundingBox ?: block.boundingBox
                            ?: return@mapNotNull null

                        CardTarget(
                            cardText,
                            bounds.centerX().toFloat(),
                            bounds.centerY().toFloat()
                        )
                    }.distinctBy { it.text.lowercase() }

                    val cardTexts = cardTargets.map { it.text }
                    getSharedPreferences("draft_assistant", Context.MODE_PRIVATE).edit()
                        .putString("detected_units", found.joinToString("\n"))
                        .putString("detected_cards", cardTexts.joinToString("\n"))
                        .putLong("detected_at", System.currentTimeMillis())
                        .apply()

                    maybeAutoPick(cardTargets)
                    sendBroadcast(Intent(ACTION_SCAN_UPDATE).setPackage(packageName))
                }
                .addOnCompleteListener {
                    croppedBitmap.recycle()
                    processing.set(false)
                }
        } catch (_: Exception) {
            try { image.close() } catch (_: Exception) { }
            processing.set(false)
        }
    }

    private fun containsUnit(text: String, unit: String): Boolean =
        Regex("(?i)(?<![A-Za-z])" + Regex.escape(unit) + "(?![A-Za-z])")
            .containsMatchIn(text)

    private fun maybeAutoPick(targets: List<CardTarget>) {
        val prefs = getSharedPreferences("draft_assistant", Context.MODE_PRIVATE)
        val main = prefs.getString("main_pick", "").orEmpty()
        val left = prefs.getString("left_pick", "").orEmpty()
        val recommendation = DraftPicker.recommend(targets.map { it.text }, main, left)

        if (recommendation == null || targets.isEmpty()) {
            emptyFrames++
            candidateScreenKey = null
            candidateFrames = 0
            if (emptyFrames >= 2) lastTappedScreenKey = null
            if (prefs.getBoolean("auto_pick_enabled", false)) {
                prefs.edit().putString("auto_pick_status", "Čekám na nabídku s MAIN nebo LEFT PICK.").apply()
            }
            return
        }

        emptyFrames = 0
        val screenKey = targets.map { it.text.lowercase() }.sorted().joinToString("||")
        if (screenKey == lastTappedScreenKey) return

        if (screenKey != candidateScreenKey) {
            candidateScreenKey = screenKey
            candidateFrames = 1
            if (prefs.getBoolean("auto_pick_enabled", false)) {
                prefs.edit().putString("auto_pick_status", "Rozpoznávám nabídku…").apply()
            }
            return
        }

        candidateFrames++
        if (candidateFrames < 2) return
        if (!prefs.getBoolean("auto_pick_enabled", false)) return

        if (prefs.getBoolean("panel_visible", false)) {
            prefs.edit().putString("auto_pick_status", "Sbal plovoucí panel, aby nezakrýval karty.").apply()
            return
        }

        if (!AutoPickAccessibilityService.isConnected()) {
            prefs.edit().putString(
                "auto_pick_status",
                "Povol službu Draft Assistant Auto Pick v Nastavení přístupnosti."
            ).apply()
            return
        }

        val target = targets.firstOrNull {
            it.text.equals(recommendation, ignoreCase = true)
        }
        if (target == null) {
            prefs.edit().putString("auto_pick_status", "Kartu jsem rozpoznal, ale nemám její polohu.").apply()
            return
        }

        if (AutoPickAccessibilityService.dispatchTap(target.x, target.y)) {
            lastTappedScreenKey = screenKey
            prefs.edit().putString("auto_pick_status", "Kliknutí odesláno: $recommendation").apply()
        } else {
            prefs.edit().putString("auto_pick_status", "Klepnutí se nepodařilo odeslat.").apply()
        }
    }

    private fun startCaptureForeground() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Rozpoznávání hry", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Draft Assistant rozpoznává obrazovku")
            .setContentText("Hledá názvy jednotek v nabídce hry.")
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        thread?.quitSafely()
        recognizer.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val ACTION_SCAN_UPDATE = "com.draftassistant.SCAN_UPDATE"
        private const val CHANNEL_ID = "draft_capture"
        private const val NOTIFICATION_ID = 75
    }
}
