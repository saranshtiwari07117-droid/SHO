package com.neural.trigger.sho.overlay

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.*
import android.widget.TextView
import com.neural.trigger.sho.access.ShoAccessibilityService
import com.neural.trigger.sho.custom.ColorMagicPrefs
import com.neural.trigger.sho.custom.ShoFeatureRegistry
import kotlin.math.abs

class FloatingButtonService : Service() {
    companion object { const val ACTION_REFRESH_BUTTON = "com.neural.trigger.sho.REFRESH_FLOATING_BUTTON" }
    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { applyButtonAppearance(); navigationPanelController?.refresh() }
    }
    private lateinit var wm: WindowManager
    private var v: TextView? = null
    private var navigationPanelController: NavigationPanelController? = null
    private lateinit var lp: WindowManager.LayoutParams
    private var downX=0f; private var downY=0f; private var originX=0; private var originY=0; private var dragged=false; private var locked=false; private var longPress=false
    override fun onCreate() {
        super.onCreate()
        if (!android.provider.Settings.canDrawOverlays(this)) { stopSelf(); return }
        ShoFeatureRegistry.initialize(this)
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("sho_overlay","SHO Floating Button",NotificationManager.IMPORTANCE_LOW))
        startForeground(30, Notification.Builder(this,"sho_overlay").setContentTitle("System Optimization SHO").setContentText("Floating control active").setSmallIcon(android.R.drawable.ic_menu_view).build())
        wm=getSystemService(WINDOW_SERVICE) as WindowManager
        navigationPanelController = NavigationPanelController(this)
        navigationPanelController?.refresh()
        val size=(56*resources.displayMetrics.density).toInt()
        val pos=getSharedPreferences("sho_overlay",0)
        locked=pos.getBoolean("locked",false)
        val button=TextView(this).apply {
            text=if(locked) "SHO • LOCK" else "SHO"; textSize=12f; gravity=Gravity.CENTER; setTextColor(Color.WHITE)
            elevation=10f
        }
        v=button
        applyButtonAppearance()
        lp=WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT).apply {
            gravity=Gravity.TOP or Gravity.START
            x=pos.getInt("x",resources.displayMetrics.widthPixels-size-16).coerceIn(0,(resources.displayMetrics.widthPixels-size).coerceAtLeast(0))
            y=pos.getInt("y",resources.displayMetrics.heightPixels/2).coerceIn(0,(resources.displayMetrics.heightPixels-size-80).coerceAtLeast(0))
        }
        button.setOnTouchListener { _,e ->
            when(e.action) {
                MotionEvent.ACTION_DOWN -> { downX=e.rawX; downY=e.rawY; originX=lp.x; originY=lp.y; dragged=false; longPress=false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx=(e.rawX-downX).toInt(); val dy=(e.rawY-downY).toInt()
                    if(abs(dx)>8 || abs(dy)>8) dragged=true
                    if(dragged && !locked) {
                        lp.x=(originX+dx).coerceIn(0,(resources.displayMetrics.widthPixels-size).coerceAtLeast(0))
                        lp.y=(originY+dy).coerceIn(0,(resources.displayMetrics.heightPixels-size-80).coerceAtLeast(0))
                        runCatching { wm.updateViewLayout(button,lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                    if(e.action==MotionEvent.ACTION_UP && !dragged && e.eventTime-e.downTime>=550) {
                        locked=!locked; pos.edit().putBoolean("locked",locked).apply()
                        button.text=if(locked) "SHO • LOCK" else "SHO"
                        button.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        longPress=true
                    }
                    pos.edit().putInt("x",lp.x).putInt("y",lp.y).apply()
                    if(e.action==MotionEvent.ACTION_UP && !dragged && !longPress && !ShoFeatureRegistry.dispatchTap(this)) ShoAccessibilityService.instance?.manualSwipe("up")
                    true
                }
                else -> false
            }
        }
        runCatching { wm.addView(button,lp) }.onFailure { stopSelf(); return }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(refreshReceiver, android.content.IntentFilter(ACTION_REFRESH_BUTTON), RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(refreshReceiver, android.content.IntentFilter(ACTION_REFRESH_BUTTON))
        }
    }
    private fun applyButtonAppearance() {
        val color = if (ColorMagicPrefs.enabled(this)) ColorMagicPrefs.color(this) else Color.rgb(42,102,220)
        (v as? TextView)?.background = GradientDrawable().apply {
            shape=GradientDrawable.OVAL
            setColor(color)
            setStroke(2,Color.WHITE)
        }
    }
    override fun onDestroy() {
        runCatching { unregisterReceiver(refreshReceiver) }
        navigationPanelController?.hide()
        navigationPanelController = null
        v?.let { runCatching { wm.removeView(it) } }
        v=null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder?=null
}
