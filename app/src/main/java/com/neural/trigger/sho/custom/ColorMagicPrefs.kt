package com.neural.trigger.sho.custom

import android.content.Context

/** Color Magic is a manual visual theme option, not screen scanning. */
object ColorMagicPrefs {
    private const val FILE = "sho_color_magic"
    private const val ENABLED = "enabled"
    private const val COLOR = "color_argb"
    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ENABLED, false)
    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
    }
    fun color(context: Context): Int =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(COLOR, 0xFF2A66DC.toInt())
    fun setColor(context: Context, colorArgb: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(COLOR, colorArgb).apply()
    }
}
