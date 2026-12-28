package com.awan.sektor.monetization

import android.app.Activity
import android.content.Context

/**
 * Inisialisasi modul monetisasi untuk flavor Google Play (AdMob, UMP & Play Billing).
 */
object MonetizationBootstrap {
    fun init(context: Context) {
        MonetizationManager.provider = PlayMonetizationProvider
        MonetizationManager.initialize(context)
    }

    fun onActivityCreated(activity: Activity) {
        MonetizationManager.onActivityCreated(activity)
    }

    fun onActivityResumed(activity: Activity) {
        MonetizationManager.onActivityResumed(activity)
    }
}
