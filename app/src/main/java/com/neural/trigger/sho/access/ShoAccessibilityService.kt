package com.neural.trigger.sho.access

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.view.WindowManager
import android.util.DisplayMetrics

class ShoAccessibilityService : AccessibilityService() {
    companion object { @Volatile var instance: ShoAccessibilityService? = null }
    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
    fun manualSwipe(direction: String = "up"): Boolean {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        val width = dm.widthPixels; val height = dm.heightPixels
        val cx = width * .5f; val cy = height * .55f; val d = minOf(width, height) * .24f
        val pts = when(direction) {
            "down" -> floatArrayOf(cx,cy-d/2,cx,cy+d/2)
            "left" -> floatArrayOf(cx+d/2,cy,cx-d/2,cy)
            "right" -> floatArrayOf(cx-d/2,cy,cx+d/2,cy)
            else -> floatArrayOf(cx,cy+d/2,cx,cy-d/2)
        }
        val path = Path().apply { moveTo(pts[0],pts[1]); lineTo(pts[2],pts[3]) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path,0,GestureOptimizer.durationMs(this))).build()
        return dispatchGesture(g,null,null)
    }
}
