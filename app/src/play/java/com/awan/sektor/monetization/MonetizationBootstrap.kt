package com.awan.sektor.monetization

import android.content.Context

/**
 * Inisialisasi modul monetisasi khusus flavor ini.
 */
object MonetizationBootstrap {
    fun init(context: Context) {
        MonetizationManager.provider = NoOpMonetizationProvider
        MonetizationManager.initialize(context)
    }
}
