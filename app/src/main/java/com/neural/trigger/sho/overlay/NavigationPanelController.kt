package com.neural.trigger.sho.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.neural.trigger.sho.access.ShoAccessibilityService

class NavigationPanelController(private val context: Context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private lateinit var params: WindowManager.LayoutParams
    private val prefs get() = context.getSharedPreferences("sho_navigation_panel", Context.MODE_PRIVATE)

    fun refresh() { if (prefs.getBoolean("enabled", false)) show() else hide() }
    fun show() {
        if (root != null) return
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
            setBackgroundColor(0xE8222630.toInt())
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 12).coerceAtLeast(0)
            y = prefs.getInt("y", 220).coerceAtLeast(0)
        }
        val handle = TextView(context).apply {
            text = "SHO NAV • DRAG"
            setTextColor(Color.WHITE); textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setPadding(12, 8, 12, 8)
        }
        panel.addView(handle)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: String, globalAction: Int) {
            row.addView(Button(context).apply {
                text = label; isAllCaps = false
                setOnClickListener {
                    val svc = ShoAccessibilityService.instance
                    if (svc != null) svc.performGlobalAction(globalAction)
                }
            })
        }
        action("Back", android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        action("Home", android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
        action("Recent", android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
        panel.addView(row)
        panel.addView(Button(context).apply {
            text = "Notifications"; isAllCaps = false
            setOnClickListener { ShoAccessibilityService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
        })
        handle.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { sx=e.rawX; sy=e.rawY; ox=params.x; oy=params.y; return true }
                    MotionEvent.ACTION_MOVE -> {
                        params.x=(ox + e.rawX-sx).toInt().coerceAtLeast(0)
                        params.y=(oy + e.rawY-sy).toInt().coerceAtLeast(0)
                        runCatching { wm.updateViewLayout(panel, params) }; return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        prefs.edit().putInt("x",params.x).putInt("y",params.y).apply(); return true
                    }
                }
                return false
            }
        })
        root = panel
        runCatching { wm.addView(panel, params) }.onFailure { root = null; android.util.Log.e("SHONavPanel", "Overlay add failed", it) }
    }
    fun hide() { val v=root ?: return; runCatching { wm.removeView(v) }; root=null }
}
