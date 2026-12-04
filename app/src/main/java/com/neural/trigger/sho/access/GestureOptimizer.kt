package com.neural.trigger.sho.access

import android.content.Context

/** Bounded timing profiles; affects only SHO's explicitly triggered manual swipe. */
object GestureOptimizer {
    private const val FILE = "sho_gesture_optimizer"
    val profiles = listOf("A1", "B0", "B1", "B2", "B4", "C4", "S0")
    val motions = listOf("STATIC", "SLOW", "MEDIUM", "FAST", "APPROACH", "RETREAT", "LOW", "FLAT", "PEAK")
    private val base = mapOf("A1" to 70, "B0" to 120, "B1" to 130, "B2" to 140, "B4" to 160, "C4" to 180, "S0" to 55)
    fun profile(c: Context) = c.getSharedPreferences(FILE, 0).getString("profile", "B0") ?: "B0"
    fun motion(c: Context) = c.getSharedPreferences(FILE, 0).getString("motion", "STATIC") ?: "STATIC"
    fun setProfile(c: Context, value: String) { if (value in profiles) c.getSharedPreferences(FILE, 0).edit().putString("profile", value).apply() }
    fun setMotion(c: Context, value: String) { if (value in motions) c.getSharedPreferences(FILE, 0).edit().putString("motion", value).apply() }
    fun durationMs(c: Context): Long {
        val p = profile(c); val m = motion(c)
        val motionScale = when (m) { "LOW" -> .85; "FLAT" -> 1.10; "PEAK", "FAST" -> .90; else -> 1.0 }
        return (5 * kotlin.math.round((base[p] ?: 120) * motionScale / 5.0)).toLong().coerceIn(50, 350)
    }
}
