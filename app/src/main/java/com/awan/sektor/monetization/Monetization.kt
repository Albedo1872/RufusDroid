package com.awan.sektor.monetization

import com.awan.sektor.R
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.awan.sektor.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale

/**
 * Titik penempatan iklan yang aman (tidak pernah tampil saat proses USB aktif atau untuk pengguna Pro).
 */
enum class AdPlacement {
    HOME_TOP_LARGE_BANNER,
    HOME_BOTTOM_BANNER,
    POST_OPERATION
}

/**
 * Status konektivitas untuk memuat iklan & layanan pembelian.
 */
enum class AdNetworkStatus {
    CHECKING,
    OK,
    OFFLINE,
    AD_BLOCKED
}

/**
 * Pemeriksa koneksi internet & pemblokir iklan / DNS pribadi secara ringan (tanpa izin tambahan).
 */
object AdNetworkChecker {
    private val AD_HOSTS = listOf(
        "googleads.g.doubleclick.net",
        "pagead2.googlesyndication.com"
    )
    private const val CONNECTIVITY_HOST = "www.google.com"
    private val AD_BLOCK_DNS_KEYWORDS = listOf(
        "adguard",
        "adblock",
        "pihole",
        "pi-hole",
        "ahadns"
    )

    private fun isSinkhole(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress) return true
        val host = addr.hostAddress ?: return false
        return host == "0.0.0.0" || host == "::" || host == "0:0:0:0:0:0:0:0" || host == "127.0.0.1"
    }

    private fun canResolvePublicHost(host: String): Boolean {
        return try {
            val addrs = InetAddress.getAllByName(host)
            addrs.isNotEmpty() && addrs.none { isSinkhole(it) }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Cek cepat sinkron hanya dari status ConnectivityManager (tidak memblokir UI).
     */
    fun quickCheck(context: Context): AdNetworkStatus {
        return runCatching {
            val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
                ?: return AdNetworkStatus.OFFLINE
            val network = cm.activeNetwork ?: return AdNetworkStatus.OFFLINE
            val caps = cm.getNetworkCapabilities(network) ?: return AdNetworkStatus.OFFLINE
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                AdNetworkStatus.OFFLINE
            } else {
                AdNetworkStatus.CHECKING
            }
        }.getOrDefault(AdNetworkStatus.OFFLINE)
    }

    /**
     * Cek penuh (koneksi internet + Private DNS + DNS sinkhole/NXDOMAIN) dengan batas waktu 2,5 detik.
     */
    suspend fun check(context: Context): AdNetworkStatus = withContext(Dispatchers.IO) {
        val cm = runCatching {
            context.applicationContext.getSystemService(ConnectivityManager::class.java)
        }.getOrNull() ?: return@withContext AdNetworkStatus.OFFLINE

        val network = runCatching { cm.activeNetwork }.getOrNull()
            ?: return@withContext AdNetworkStatus.OFFLINE
        val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
            ?: return@withContext AdNetworkStatus.OFFLINE

        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return@withContext AdNetworkStatus.OFFLINE
        }
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        val privateDnsLooksAdBlock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val host = runCatching { cm.getLinkProperties(network)?.privateDnsServerName }
                .getOrNull()
                ?.lowercase(Locale.US)
                .orEmpty()
            host.isNotEmpty() &&
                "unfiltered" !in host &&
                AD_BLOCK_DNS_KEYWORDS.any { it in host }
        } else {
            false
        }

        val probeResult = withTimeoutOrNull(2500L) {
            var sawSinkhole = false
            var sawRealAdIp = false
            var failedCount = 0

            for (adHost in AD_HOSTS) {
                try {
                    val addrs = InetAddress.getAllByName(adHost)
                    if (addrs.any { isSinkhole(it) }) {
                        sawSinkhole = true
                    } else if (addrs.isNotEmpty()) {
                        sawRealAdIp = true
                    }
                } catch (_: UnknownHostException) {
                    failedCount++
                } catch (_: Throwable) {
                    failedCount++
                }
            }

            when {
                sawSinkhole -> {
                    if (isValidated || canResolvePublicHost(CONNECTIVITY_HOST)) {
                        AdNetworkStatus.AD_BLOCKED
                    } else {
                        AdNetworkStatus.OFFLINE
                    }
                }
                sawRealAdIp -> AdNetworkStatus.OK
                failedCount >= AD_HOSTS.size -> {
                    if (canResolvePublicHost(CONNECTIVITY_HOST)) {
                        AdNetworkStatus.AD_BLOCKED
                    } else {
                        AdNetworkStatus.OFFLINE
                    }
                }
                privateDnsLooksAdBlock -> {
                    if (isValidated || canResolvePublicHost(CONNECTIVITY_HOST)) {
                        AdNetworkStatus.AD_BLOCKED
                    } else {
                        AdNetworkStatus.OFFLINE
                    }
                }
                else -> if (isValidated) AdNetworkStatus.OK else AdNetworkStatus.OFFLINE
            }
        }

        probeResult ?: if (isValidated) {
            if (privateDnsLooksAdBlock) AdNetworkStatus.AD_BLOCKED else AdNetworkStatus.OK
        } else {
            AdNetworkStatus.OFFLINE
        }
    }
}

/**
 * Daftar aksi berbayar token.
 * - 2 token: aksi kritis yang menghapus/menimpa seluruh drive atau tabel partisi.
 * - 1 token: aksi utilitas tambahan (non-destruktif terhadap seluruh disk).
 * Aksi dasar (scan, eject, checksum, baca/salin/hapus file) tetap gratis (0 token).
 */
enum class TokenAction(val cost: Int, val label: String) {
    FLASH(2, "Flash ISO / DD"),
    WINDOWS_ISO(2, "Buat USB Windows"),
    FORMAT(2, "Format / Wipe USB"),
    VENTOY_INSTALL(2, "Instal Ventoy"),
    VENTOY_CLEAN(2, "Bersihkan Ventoy"),

    VENTOY_UPDATE(1, "Perbarui Ventoy"),
    DOWNLOAD_TO_USB(1, "Unduh ISO ke USB"),
    CREATE_PERSISTENCE(1, "Buat Persistensi (.dat)"),
    INSTALL_THEME(1, "Pasang Tema GRUB2")
}

/**
 * Produk Google Play Billing (harga default 30% lebih murah dari acuan Rp 17.000 & Rp 85.000).
 * Saat Play Billing aktif, ganti tampilan harga dengan `formattedPrice` dari ProductDetails.
 */
enum class StoreProduct(
    val sku: String,
    val tokenAmount: Int,
    val isLifetimePro: Boolean,
    val fallbackPriceIdr: String
) {
    TOKEN_PACK_5("sektor_tokens_5", 5, false, "Rp 11.900"),
    PRO_LIFETIME("sektor_pro_lifetime", 0, true, "Rp 59.500")
}

sealed interface RewardResult {
    data class Earned(val amount: Int = 1) : RewardResult
    data object Dismissed : RewardResult
    data object Offline : RewardResult
    data object AdBlocked : RewardResult
    data class Unavailable(val message: String) : RewardResult
}

sealed interface PurchaseResult {
    data class Success(val product: StoreProduct) : PurchaseResult
    data object Cancelled : PurchaseResult
    data object Pending : PurchaseResult
    data class Unavailable(val message: String) : PurchaseResult
}

sealed interface RestoreResult {
    data object RestoredPro : RestoreResult
    data object NothingToRestore : RestoreResult
    data class Unavailable(val message: String) : RestoreResult
}

@Immutable
data class TokenState(
    val balance: Int = TokenStore.DEFAULT_STARTER_TOKENS,
    val isPro: Boolean = false,
    val isEnforced: Boolean = false
)

/**
 * Penyimpanan lokal saldo token & status Pro di SharedPreferences `sektor_prefs`.
 * Pemotongan token otomatis aktif hanya ketika `BuildConfig.MONETIZATION_ENABLED == true`.
 */
object TokenStore {
    const val DEFAULT_STARTER_TOKENS = 4
    private const val PREFS_NAME = "sektor_prefs"
    private const val KEY_BALANCE = "token_balance"
    private const val KEY_INITIALIZED = "token_initialized"
    private const val KEY_PRO = "pro_unlocked"

    private val lock = Any()
    private var prefs: SharedPreferences? = null

    private val _state = MutableStateFlow(TokenState(isEnforced = BuildConfig.MONETIZATION_ENABLED))
    val state: StateFlow<TokenState> = _state.asStateFlow()

    val isEnforced: Boolean
        get() = BuildConfig.MONETIZATION_ENABLED

    fun init(context: Context) {
        synchronized(lock) {
            val sp = prefs ?: context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .also { prefs = it }
            if (!sp.getBoolean(KEY_INITIALIZED, false)) {
                sp.edit()
                    .putBoolean(KEY_INITIALIZED, true)
                    .putInt(KEY_BALANCE, DEFAULT_STARTER_TOKENS)
                    .commit()
            }
            val balance = sp.getInt(KEY_BALANCE, DEFAULT_STARTER_TOKENS).coerceAtLeast(0)
            val isPro = sp.getBoolean(KEY_PRO, false)
            _state.value = TokenState(balance = balance, isPro = isPro, isEnforced = isEnforced)
        }
    }

    fun canAfford(action: TokenAction): Boolean {
        val current = _state.value
        return !current.isEnforced || current.isPro || current.balance >= action.cost
    }

    fun tryConsume(action: TokenAction): Boolean {
        synchronized(lock) {
            val current = _state.value
            if (!current.isEnforced || current.isPro) return true
            if (current.balance < action.cost) return false
            val next = (current.balance - action.cost).coerceAtLeast(0)
            prefs?.edit()?.putInt(KEY_BALANCE, next)?.commit()
            _state.value = current.copy(balance = next)
            return true
        }
    }

    fun addTokens(amount: Int) {
        if (amount <= 0) return
        synchronized(lock) {
            val current = _state.value
            val next = (current.balance + amount).coerceAtMost(9999)
            prefs?.edit()?.putInt(KEY_BALANCE, next)?.commit()
            _state.value = current.copy(balance = next)
        }
    }

    fun setPro(enabled: Boolean) {
        synchronized(lock) {
            val current = _state.value
            prefs?.edit()?.putBoolean(KEY_PRO, enabled)?.commit()
            _state.value = current.copy(isPro = enabled)
        }
    }
}

/**
 * Kontrak abstrak untuk modul monetisasi (iklan & Google Play Billing).
 * Implementasi default adalah [NoOpMonetizationProvider] tanpa SDK pihak ketiga.
 */
interface MonetizationProvider {
    val isEnabled: Boolean get() = false
    fun initialize(context: Context)
    fun onActivityCreated(activity: Activity) = Unit
    fun onActivityResumed(activity: Activity) = Unit
    fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit = {}) = onDismissed()
    fun refreshProductPrices() = Unit
    @Composable
    fun BannerSlot(placement: AdPlacement, modifier: Modifier = Modifier)
    suspend fun showRewardedAd(activity: Activity?): RewardResult
    suspend fun purchase(activity: Activity?, product: StoreProduct): PurchaseResult
    suspend fun restorePurchases(context: Context): RestoreResult
    fun onOperationCompleted(activity: Activity?)
}

object NoOpMonetizationProvider : MonetizationProvider {
    override fun initialize(context: Context) = Unit

    @Composable
    override fun BannerSlot(placement: AdPlacement, modifier: Modifier) = Unit

    override suspend fun showRewardedAd(activity: Activity?): RewardResult {
        delay(500L)
        val ctx = activity ?: MonetizationManager.appContext
        return RewardResult.Unavailable(ctx?.getString(R.string.mon_ad_unavailable) ?: "Ad service is not connected in this build.")
    }

    override suspend fun purchase(activity: Activity?, product: StoreProduct): PurchaseResult {
        delay(250L)
        val ctx = activity ?: MonetizationManager.appContext
        return PurchaseResult.Unavailable(ctx?.getString(R.string.mon_purchase_unavailable) ?: "Purchases will be available once Sektor launches on Google Play.")
    }

    override suspend fun restorePurchases(context: Context): RestoreResult {
        delay(250L)
        return RestoreResult.Unavailable(context.getString(R.string.mon_restore_unavailable))
    }

    override fun onOperationCompleted(activity: Activity?) = Unit
}

object MonetizationManager {
    @Volatile
    internal var appContext: Context? = null

    @Volatile
    var provider: MonetizationProvider = NoOpMonetizationProvider

    private val _networkStatus = MutableStateFlow(AdNetworkStatus.CHECKING)
    val networkStatus: StateFlow<AdNetworkStatus> = _networkStatus.asStateFlow()

    private val _productPrices = MutableStateFlow<Map<StoreProduct, String>>(emptyMap())
    val productPrices: StateFlow<Map<StoreProduct, String>> = _productPrices.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    internal fun updateProductPrices(prices: Map<StoreProduct, String>) {
        _productPrices.value = prices
    }

    internal fun updatePrivacyOptionsRequired(required: Boolean) {
        _privacyOptionsRequired.value = required
    }

    val isEnabled: Boolean
        get() = BuildConfig.MONETIZATION_ENABLED && provider.isEnabled

    fun shouldShowAds(isPro: Boolean): Boolean = isEnabled && !isPro

    fun shouldShowAdSlot(isPro: Boolean): Boolean =
        !isPro && (isEnabled || BuildConfig.AD_PREVIEW_PLACEHOLDERS)

    fun initialize(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        TokenStore.init(appCtx)
        _networkStatus.value = AdNetworkChecker.quickCheck(appCtx)
        if (isEnabled) {
            provider.initialize(appCtx)
        }
    }

    suspend fun refreshNetworkStatus(context: Context): AdNetworkStatus {
        val quick = AdNetworkChecker.quickCheck(context)
        if (quick == AdNetworkStatus.OFFLINE) {
            _networkStatus.value = AdNetworkStatus.OFFLINE
            return AdNetworkStatus.OFFLINE
        }
        val status = AdNetworkChecker.check(context)
        _networkStatus.value = status
        return status
    }

    suspend fun refreshNetworkStatusIfNeeded(context: Context): AdNetworkStatus {
        if (!shouldShowAdSlot(TokenStore.state.value.isPro)) return _networkStatus.value
        return refreshNetworkStatus(context)
    }

    @Composable
    fun BannerSlot(placement: AdPlacement, modifier: Modifier = Modifier) {
        if (isEnabled) {
            provider.BannerSlot(placement, modifier)
        }
    }

    suspend fun watchRewardedForToken(context: Context, activity: Activity?): RewardResult {
        val status = refreshNetworkStatus(context)
        if (status == AdNetworkStatus.OFFLINE) return RewardResult.Offline
        if (status == AdNetworkStatus.AD_BLOCKED) return RewardResult.AdBlocked
        val result = provider.showRewardedAd(activity)
        when (result) {
            is RewardResult.Earned -> TokenStore.addTokens(result.amount)
            RewardResult.Offline -> _networkStatus.value = AdNetworkStatus.OFFLINE
            RewardResult.AdBlocked -> _networkStatus.value = AdNetworkStatus.AD_BLOCKED
            else -> Unit
        }
        return result
    }

    suspend fun buyProduct(context: Context, activity: Activity?, product: StoreProduct): PurchaseResult {
        val quick = AdNetworkChecker.quickCheck(context)
        if (quick == AdNetworkStatus.OFFLINE) {
            _networkStatus.value = AdNetworkStatus.OFFLINE
            return PurchaseResult.Unavailable(context.getString(R.string.mon_no_internet_hint))
        }
        val result = provider.purchase(activity, product)
        if (result is PurchaseResult.Success) {
            if (product.isLifetimePro) {
                TokenStore.setPro(true)
            } else {
                TokenStore.addTokens(product.tokenAmount)
            }
        }
        return result
    }

    suspend fun restorePro(context: Context): RestoreResult {
        val quick = AdNetworkChecker.quickCheck(context)
        if (quick == AdNetworkStatus.OFFLINE) {
            _networkStatus.value = AdNetworkStatus.OFFLINE
            return RestoreResult.Unavailable(context.getString(R.string.mon_no_internet_hint))
        }
        val result = provider.restorePurchases(context.applicationContext)
        if (result is RestoreResult.RestoredPro) {
            TokenStore.setPro(true)
        }
        return result
    }

    fun onActivityCreated(activity: Activity) {
        if (isEnabled) {
            provider.onActivityCreated(activity)
        }
    }

    fun onActivityResumed(activity: Activity) {
        if (isEnabled) {
            provider.onActivityResumed(activity)
        }
    }

    fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit = {}) {
        if (isEnabled) {
            provider.showPrivacyOptionsForm(activity, onDismissed)
        } else {
            onDismissed()
        }
    }

    fun refreshProductPrices() {
        if (isEnabled) {
            provider.refreshProductPrices()
        }
    }

    fun onOperationCompleted(activity: Activity?) {
        if (isEnabled) {
            provider.onOperationCompleted(activity)
        }
    }
}

internal fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper && ctx !is Activity) {
        ctx = ctx.baseContext
    }
    return ctx as? Activity
}
