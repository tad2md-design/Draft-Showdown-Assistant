package com.draftassistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

class AutoPickAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        setAutoPickStatus("Služba Auto Pick je připojená.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // This service only performs a tap explicitly requested by Draft Assistant.
    }

    override fun onInterrupt() {
        setAutoPickStatus("Android přerušil službu Auto Pick.")
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    private fun queueTap(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false

        return mainHandler.post {
            val path = Path().apply {
                moveTo(x, y)
                lineTo(x + 1f, y + 1f)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 100))
                .build()

            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        setAutoPickStatus("Klepnutí bylo provedeno.")
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        setAutoPickStatus("Android klepnutí zrušil.")
                    }
                },
                null
            )
            if (!accepted) setAutoPickStatus("Android odmítl provést klepnutí.")
        }
    }

    private fun setAutoPickStatus(message: String) {
        getSharedPreferences("draft_assistant", Context.MODE_PRIVATE)
            .edit()
            .putString("auto_pick_status", message)
            .apply()
        sendBroadcast(Intent(ScreenCaptureService.ACTION_SCAN_UPDATE).setPackage(packageName))
    }

    companion object {
        @Volatile
        private var activeInstance: AutoPickAccessibilityService? = null

        private val mainHandler = Handler(Looper.getMainLooper())

        fun isConnected(): Boolean = activeInstance != null

        fun dispatchTap(x: Float, y: Float): Boolean {
            val service = activeInstance ?: return false
            return service.queueTap(x, y)
        }

        fun isEnabled(context: Context): Boolean {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val expected = ComponentName(
                context,
                AutoPickAccessibilityService::class.java
            ).flattenToString()
            return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
