package com.neural.trigger.sho.custom

import android.content.Context

/** Extension contract for independent, user-enabled button features. */
interface ShoButtonFeature {
    val id: String
    fun isEnabled(context: Context): Boolean
    fun onButtonTap(context: Context): Boolean
}
