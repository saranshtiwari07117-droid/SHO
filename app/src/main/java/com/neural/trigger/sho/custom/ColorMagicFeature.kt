package com.neural.trigger.sho.custom

import android.content.Context

/** Separate opt-in feature. The UI can use ColorMagicPrefs.color() to style the button. */
class ColorMagicFeature : ShoButtonFeature {
    override val id: String = "color_magic"
    override fun isEnabled(context: Context): Boolean = ColorMagicPrefs.enabled(context)
    override fun onButtonTap(context: Context): Boolean = false
}
