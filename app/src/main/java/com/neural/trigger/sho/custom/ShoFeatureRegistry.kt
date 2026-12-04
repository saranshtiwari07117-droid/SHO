package com.neural.trigger.sho.custom

import android.content.Context

/** Register user features here; disabled features must do nothing. */
object ShoFeatureRegistry {
    private val features = mutableListOf<ShoButtonFeature>()
    @Synchronized fun initialize(context: Context) {
        if (features.none { it.id == "color_magic" }) register(ColorMagicFeature())
    }
    @Synchronized fun register(feature: ShoButtonFeature) {
        if (features.none { it.id == feature.id }) features += feature
    }
    @Synchronized fun dispatchTap(context: Context): Boolean {
        for (feature in features) {
            if (feature.isEnabled(context) && feature.onButtonTap(context)) return true
        }
        return false
    }
    @Synchronized fun all(): List<ShoButtonFeature> = features.toList()
}
