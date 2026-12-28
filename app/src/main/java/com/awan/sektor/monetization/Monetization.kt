package com.awan.sektor.monetization

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.awan.sektor.BuildConfig

/**
 * Titik penempatan monetisasi yang aman (tidak pernah tampil saat proses USB aktif).
 */
enum class AdPlacement {
    HOME_BOTTOM_BANNER,
    POST_OPERATION
}

/**
 * Kontrak abstrak untuk modul monetisasi (iklan / dukungan).
 * Implementasi default adalah [NoOpMonetizationProvider] tanpa SDK pihak ketiga.
 */
interface MonetizationProvider {
    val isEnabled: Boolean get() = false
    fun initialize(context: Context)
    @Composable
    fun BannerSlot(placement: AdPlacement, modifier: Modifier = Modifier)
    fun onOperationCompleted(activity: Activity?)
}

object NoOpMonetizationProvider : MonetizationProvider {
    override fun initialize(context: Context) = Unit

    @Composable
    override fun BannerSlot(placement: AdPlacement, modifier: Modifier) = Unit

    override fun onOperationCompleted(activity: Activity?) = Unit
}

object MonetizationManager {
    @Volatile
    var provider: MonetizationProvider = NoOpMonetizationProvider

    val isEnabled: Boolean
        get() = BuildConfig.MONETIZATION_ENABLED && provider.isEnabled

    fun initialize(context: Context) {
        if (isEnabled) {
            provider.initialize(context.applicationContext)
        }
    }

    @Composable
    fun BannerSlot(placement: AdPlacement, modifier: Modifier = Modifier) {
        if (isEnabled) {
            provider.BannerSlot(placement, modifier)
        }
    }

    fun onOperationCompleted(activity: Activity?) {
        if (isEnabled) {
            provider.onOperationCompleted(activity)
        }
    }
}
