package com.awan.sektor.monetization

import android.app.Activity
import android.content.Context

/**
 * Inisialisasi modul monetisasi untuk flavor FLOSS (murni tanpa SDK pihak ketiga).
 */
object MonetizationBootstrap {
    fun init(context: Context) {
        MonetizationManager.provider = NoOpMonetizationProvider
        MonetizationManager.initialize(context)
    }

    fun onActivityCreated(activity: Activity) = Unit

    fun onActivityResumed(activity: Activity) = Unit
}
