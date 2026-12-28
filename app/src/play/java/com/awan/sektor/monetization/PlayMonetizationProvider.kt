package com.awan.sektor.monetization

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.awan.sektor.BuildConfig
import com.awan.sektor.R
import com.awan.sektor.ui.LocalSektorGlass
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Implementasi [MonetizationProvider] khusus flavor `play` menggunakan:
 * - Google Mobile Ads (AdMob) 23.6.0
 * - Google User Messaging Platform (UMP) 3.1.0
 * - Google Play Billing 7.1.1
 *
 * Hanya dijalankan pada proses utama (`com.awan.sektor`), terpisah dari proses native `:usb`.
 */
object PlayMonetizationProvider : MonetizationProvider {

    private const val TEST_BANNER_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
    private const val TEST_REWARDED_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"

    private const val BILLING_PREFS_NAME = "sektor_billing_prefs"
    private const val KEY_CREDITED_TOKENS = "credited_purchase_tokens"
    private const val MAX_CREDITED_TOKENS = 50

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mobileAdsInitStarted = AtomicBoolean(false)
    private val billingConnectMutex = Mutex()
    private val rewardedLoadInFlight = AtomicBoolean(false)
    private val creditedLock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var billingPrefs: SharedPreferences? = null

    @Volatile
    private var cachedRewardedAd: RewardedAd? = null

    private val _canRequestAds = MutableStateFlow(false)
    private val _adsInitialized = MutableStateFlow(false)

    private val productDetailsMap = ConcurrentHashMap<StoreProduct, ProductDetails>()
    private val inFlightPurchaseTokens = ConcurrentHashMap.newKeySet<String>()

    private data class PendingPurchase(
        val product: StoreProduct,
        val deferred: CompletableDeferred<PurchaseResult>
    )

    private val pendingPurchaseLock = Any()
    @Volatile
    private var activePurchase: PendingPurchase? = null

    override val isEnabled: Boolean = true

    private fun bannerTopUnitId(): String =
        if (BuildConfig.DEBUG) TEST_BANNER_UNIT_ID else BuildConfig.ADMOB_BANNER_TOP_ID

    private fun bannerBottomUnitId(): String =
        if (BuildConfig.DEBUG) TEST_BANNER_UNIT_ID else BuildConfig.ADMOB_BANNER_BOTTOM_ID

    private fun rewardedUnitId(): String =
        if (BuildConfig.DEBUG) TEST_REWARDED_UNIT_ID else BuildConfig.ADMOB_REWARDED_ID

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val pending = synchronized(pendingPurchaseLock) { activePurchase }
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (purchases.isNullOrEmpty()) {
                    completePending(pending, PurchaseResult.Cancelled)
                } else {
                    scope.launch {
                        for (purchase in purchases) {
                            processPurchase(purchase)
                        }
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                completePending(pending, PurchaseResult.Cancelled)
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                scope.launch {
                    val hasPro = queryAndProcessPurchases()
                    if (pending != null) {
                        if (pending.product.isLifetimePro && hasPro) {
                            completePending(pending, PurchaseResult.Success(StoreProduct.PRO_LIFETIME))
                        } else {
                            completePending(pending, PurchaseResult.Cancelled)
                        }
                    }
                }
            }
            else -> {
                val ctx = appContext
                val msg = ctx?.getString(R.string.mon_purchase_failed_fmt, billingResult.responseCode)
                    ?: "Purchase failed (${billingResult.responseCode})."
                completePending(pending, PurchaseResult.Unavailable(msg))
            }
        }
    }

    override fun initialize(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        billingPrefs = ctx.getSharedPreferences(BILLING_PREFS_NAME, Context.MODE_PRIVATE)
        ensureBillingClient(ctx)

        runCatching {
            val ci = UserMessagingPlatform.getConsentInformation(ctx)
            updateConsentState(ci, ctx)
        }

        scope.launch {
            if (ensureBillingConnected()) {
                queryProductDetailsInternal()
                queryAndProcessPurchases()
            }
        }
    }

    override fun onActivityCreated(activity: Activity) {
        val ctx = activity.applicationContext
        appContext = ctx
        mainHandler.post {
            if (activity.isFinishing || activity.isDestroyed) return@post
            runCatching {
                val consentInfo = UserMessagingPlatform.getConsentInformation(ctx)
                val params = ConsentRequestParameters.Builder()
                    .setTagForUnderAgeOfConsent(false)
                    .build()
                consentInfo.requestConsentInfoUpdate(
                    activity,
                    params,
                    {
                        if (activity.isFinishing || activity.isDestroyed) return@requestConsentInfoUpdate
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                            updateConsentState(consentInfo, ctx)
                        }
                    },
                    {
                        updateConsentState(consentInfo, ctx)
                    }
                )
                updateConsentState(consentInfo, ctx)
            }
        }
    }

    override fun onActivityResumed(activity: Activity) {
        scope.launch {
            if (ensureBillingConnected()) {
                queryAndProcessPurchases()
                if (productDetailsMap.size < StoreProduct.entries.size) {
                    queryProductDetailsInternal()
                }
            }
        }
    }

    override fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit) {
        mainHandler.post {
            if (activity.isFinishing || activity.isDestroyed) {
                onDismissed()
                return@post
            }
            runCatching {
                UserMessagingPlatform.showPrivacyOptionsForm(activity) {
                    val ctx = activity.applicationContext
                    val ci = UserMessagingPlatform.getConsentInformation(ctx)
                    updateConsentState(ci, ctx)
                    onDismissed()
                }
            }.onFailure {
                onDismissed()
            }
        }
    }

    override fun refreshProductPrices() {
        scope.launch {
            if (ensureBillingConnected()) {
                queryProductDetailsInternal()
            }
        }
    }

    private fun updateConsentState(consentInfo: ConsentInformation, ctx: Context) {
        val privacyRequired =
            consentInfo.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        MonetizationManager.updatePrivacyOptionsRequired(privacyRequired)
        val canReq = consentInfo.canRequestAds()
        _canRequestAds.value = canReq
        if (canReq) {
            initializeMobileAds(ctx)
        }
    }

    private fun initializeMobileAds(ctx: Context) {
        if (!mobileAdsInitStarted.compareAndSet(false, true)) return
        scope.launch {
            runCatching {
                MobileAds.initialize(ctx) {
                    _adsInitialized.value = true
                    preloadRewardedAd(ctx)
                }
            }.onFailure {
                mobileAdsInitStarted.set(false)
            }
        }
    }

    private fun preloadRewardedAd(ctx: Context) {
        if (TokenStore.state.value.isPro) return
        if (!_canRequestAds.value || !_adsInitialized.value) return
        if (cachedRewardedAd != null) return
        if (!rewardedLoadInFlight.compareAndSet(false, true)) return
        val unitId = rewardedUnitId()
        mainHandler.post {
            runCatching {
                RewardedAd.load(
                    ctx,
                    unitId,
                    AdRequest.Builder().build(),
                    object : RewardedAdLoadCallback() {
                        override fun onAdLoaded(ad: RewardedAd) {
                            cachedRewardedAd = ad
                            rewardedLoadInFlight.set(false)
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            cachedRewardedAd = null
                            rewardedLoadInFlight.set(false)
                        }
                    }
                )
            }.onFailure {
                rewardedLoadInFlight.set(false)
            }
        }
    }

    @Composable
    override fun BannerSlot(placement: AdPlacement, modifier: Modifier) {
        if (placement == AdPlacement.POST_OPERATION) return
        val canReq by _canRequestAds.collectAsStateWithLifecycle()
        val initialized by _adsInitialized.collectAsStateWithLifecycle()
        if (!canReq || !initialized) return

        val context = LocalContext.current
        val isTop = placement == AdPlacement.HOME_TOP_LARGE_BANNER
        val adSize = if (isTop) AdSize.MEDIUM_RECTANGLE else AdSize.BANNER
        val adUnitId = remember(placement) { if (isTop) bannerTopUnitId() else bannerBottomUnitId() }
        var adLoaded by remember(adUnitId, adSize) { mutableStateOf(false) }

        val adView = remember(adUnitId, adSize) {
            AdView(context).apply {
                this.adUnitId = adUnitId
                setAdSize(adSize)
            }
        }

        DisposableEffect(adView) {
            adView.adListener = object : AdListener() {
                override fun onAdLoaded() {
                    adLoaded = true
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    adLoaded = false
                }
            }
            onDispose {
                runCatching { adView.destroy() }
            }
        }

        LaunchedEffect(adView) {
            runCatching { adView.loadAd(AdRequest.Builder().build()) }
        }

        if (!adLoaded) return

        val glass = LocalSektorGlass.current
        val colors = MaterialTheme.colorScheme
        val shape = remember(isTop) { RoundedCornerShape(if (isTop) 18.dp else 14.dp) }
        val minHeight = if (isTop) 250.dp else 52.dp

        Surface(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = minHeight),
            shape = shape,
            color = if (isTop) glass.cardSubtleTop else glass.cardElevatedTop,
            contentColor = colors.onSurface,
            shadowElevation = if (isTop) 0.dp else 4.dp,
            border = BorderStroke(1.dp, glass.divider)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .clip(shape),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = {
                        (adView.parent as? ViewGroup)?.removeView(adView)
                        adView
                    }
                )
            }
        }
    }

    override suspend fun showRewardedAd(activity: Activity?): RewardResult {
        val act = activity ?: return RewardResult.Unavailable(
            appContext?.getString(R.string.mon_ad_not_ready) ?: "Ad unavailable."
        )
        if (act.isFinishing || act.isDestroyed) {
            return RewardResult.Unavailable(act.getString(R.string.mon_ad_not_ready))
        }
        val ctx = act.applicationContext
        if (!_canRequestAds.value) {
            val canReq = runCatching {
                UserMessagingPlatform.getConsentInformation(ctx).canRequestAds()
            }.getOrDefault(false)
            _canRequestAds.value = canReq
            if (!canReq) {
                return RewardResult.Unavailable(act.getString(R.string.mon_ad_consent_required))
            }
        }
        if (!_adsInitialized.value) {
            initializeMobileAds(ctx)
            withTimeoutOrNull(4_000L) {
                while (!_adsInitialized.value) delay(100L)
            }
        }

        val adToShow = cachedRewardedAd?.also { cachedRewardedAd = null } ?: run {
            val loaded = withTimeoutOrNull(20_000L) { loadRewardedOnDemand(ctx) }
            when (loaded) {
                null -> return RewardResult.Unavailable(act.getString(R.string.mon_ad_not_ready))
                is RewardedLoadOutcome.Loaded -> loaded.ad
                is RewardedLoadOutcome.Failed -> {
                    return when (loaded.code) {
                        AdRequest.ERROR_CODE_NETWORK_ERROR -> RewardResult.Offline
                        else -> RewardResult.Unavailable(act.getString(R.string.mon_ad_not_ready))
                    }
                }
            }
        }

        val result = withContext(Dispatchers.Main) {
            if (act.isFinishing || act.isDestroyed) {
                RewardResult.Dismissed
            } else {
                suspendCancellableCoroutine<RewardResult> { cont ->
                    var earned = false
                    adToShow.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdDismissedFullScreenContent() {
                            if (cont.isActive) {
                                // Selalu beri 1 token sesuai ekonomi aplikasi (termasuk pada test ad Google yang mengembalikan 10).
                                cont.resume(if (earned) RewardResult.Earned(1) else RewardResult.Dismissed)
                            }
                            preloadRewardedAd(ctx)
                        }

                        override fun onAdFailedToShowFullScreenContent(error: AdError) {
                            if (cont.isActive) {
                                cont.resume(RewardResult.Unavailable(act.getString(R.string.mon_ad_not_ready)))
                            }
                            preloadRewardedAd(ctx)
                        }
                    }
                    runCatching {
                        adToShow.show(act) {
                            earned = true
                        }
                    }.onFailure {
                        if (cont.isActive) {
                            cont.resume(RewardResult.Unavailable(act.getString(R.string.mon_ad_not_ready)))
                        }
                    }
                }
            }
        }
        return result
    }

    private sealed interface RewardedLoadOutcome {
        data class Loaded(val ad: RewardedAd) : RewardedLoadOutcome
        data class Failed(val code: Int) : RewardedLoadOutcome
    }

    private suspend fun loadRewardedOnDemand(ctx: Context): RewardedLoadOutcome =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                RewardedAd.load(
                    ctx,
                    rewardedUnitId(),
                    AdRequest.Builder().build(),
                    object : RewardedAdLoadCallback() {
                        override fun onAdLoaded(ad: RewardedAd) {
                            if (cont.isActive) cont.resume(RewardedLoadOutcome.Loaded(ad))
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            if (cont.isActive) cont.resume(RewardedLoadOutcome.Failed(error.code))
                        }
                    }
                )
            }
        }

    // --- Google Play Billing ---

    private fun ensureBillingClient(ctx: Context): BillingClient {
        billingClient?.let { return it }
        val pendingParams = PendingPurchasesParams.newBuilder()
            .enableOneTimeProducts()
            .build()
        val client = BillingClient.newBuilder(ctx)
            .setListener(purchasesUpdatedListener)
            .enablePendingPurchases(pendingParams)
            .build()
        billingClient = client
        return client
    }

    private suspend fun ensureBillingConnected(): Boolean = billingConnectMutex.withLock {
        val ctx = appContext ?: return false
        val client = ensureBillingClient(ctx)
        if (client.isReady) return true
        val connected = withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                runCatching {
                    client.startConnection(object : BillingClientStateListener {
                        override fun onBillingSetupFinished(billingResult: BillingResult) {
                            if (cont.isActive) {
                                cont.resume(billingResult.responseCode == BillingClient.BillingResponseCode.OK)
                            }
                        }

                        override fun onBillingServiceDisconnected() {
                            if (cont.isActive) {
                                cont.resume(false)
                            }
                        }
                    })
                }.onFailure {
                    if (cont.isActive) cont.resume(false)
                }
            }
        }
        connected == true
    }

    private suspend fun queryProductDetailsInternal() {
        val client = billingClient ?: return
        if (!client.isReady) return
        val productList = StoreProduct.entries.map { sp ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(sp.sku)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()
        val details = withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<List<ProductDetails>> { cont ->
                client.queryProductDetailsAsync(params) { billingResult, list ->
                    if (cont.isActive) {
                        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                            cont.resume(list)
                        } else {
                            cont.resume(emptyList())
                        }
                    }
                }
            }
        }.orEmpty()

        if (details.isNotEmpty()) {
            val priceMap = LinkedHashMap<StoreProduct, String>()
            for (pd in details) {
                val sp = StoreProduct.entries.firstOrNull { it.sku == pd.productId } ?: continue
                productDetailsMap[sp] = pd
                val formatted = pd.oneTimePurchaseOfferDetails?.formattedPrice
                if (!formatted.isNullOrBlank()) {
                    priceMap[sp] = formatted
                }
            }
            if (priceMap.isNotEmpty()) {
                MonetizationManager.updateProductPrices(priceMap)
            }
        }
    }

    override suspend fun purchase(activity: Activity?, product: StoreProduct): PurchaseResult {
        val act = activity ?: return PurchaseResult.Unavailable(
            appContext?.getString(R.string.mon_billing_unavailable) ?: "Billing unavailable."
        )
        if (!ensureBillingConnected()) {
            return PurchaseResult.Unavailable(act.getString(R.string.mon_billing_unavailable))
        }
        var details = productDetailsMap[product]
        if (details == null) {
            queryProductDetailsInternal()
            details = productDetailsMap[product]
        }
        if (details == null) {
            return PurchaseResult.Unavailable(act.getString(R.string.mon_purchase_unavailable))
        }
        val client = billingClient ?: return PurchaseResult.Unavailable(act.getString(R.string.mon_billing_unavailable))

        val deferred = CompletableDeferred<PurchaseResult>()
        val nextPending = PendingPurchase(product, deferred)
        synchronized(pendingPurchaseLock) {
            activePurchase?.deferred?.complete(PurchaseResult.Cancelled)
            activePurchase = nextPending
        }

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .build()
                )
            )
            .build()

        val launchResult = withContext(Dispatchers.Main) {
            client.launchBillingFlow(act, flowParams)
        }
        if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
            val fallback = if (launchResult.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
                PurchaseResult.Cancelled
            } else {
                PurchaseResult.Unavailable(act.getString(R.string.mon_purchase_failed_fmt, launchResult.responseCode))
            }
            completePending(nextPending, fallback)
        }

        return deferred.await()
    }

    override suspend fun restorePurchases(context: Context): RestoreResult {
        appContext = context.applicationContext
        if (!ensureBillingConnected()) {
            return RestoreResult.Unavailable(context.getString(R.string.mon_billing_unavailable))
        }
        val hasPro = queryAndProcessPurchases()
        return if (hasPro) RestoreResult.RestoredPro else RestoreResult.NothingToRestore
    }

    private suspend fun queryAndProcessPurchases(): Boolean {
        val client = billingClient ?: return false
        if (!client.isReady) return false
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val purchases = withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<List<Purchase>> { cont ->
                client.queryPurchasesAsync(params) { billingResult, list ->
                    if (cont.isActive) {
                        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                            cont.resume(list)
                        } else {
                            cont.resume(emptyList())
                        }
                    }
                }
            }
        }.orEmpty()

        var hasPro = false
        for (purchase in purchases) {
            if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED &&
                StoreProduct.PRO_LIFETIME.sku in purchase.products
            ) {
                hasPro = true
            }
            processPurchase(purchase)
        }
        return hasPro
    }

    private suspend fun processPurchase(purchase: Purchase) {
        val client = billingClient ?: return
        val product = StoreProduct.entries.firstOrNull { it.sku in purchase.products } ?: return
        val pending = synchronized(pendingPurchaseLock) { activePurchase }

        if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
            if (pending?.product == product) {
                completePending(pending, PurchaseResult.Pending)
            }
            return
        }
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return

        val token = purchase.purchaseToken
        if (!inFlightPurchaseTokens.add(token)) return
        try {
            if (product.isLifetimePro) {
                val ackOk = if (purchase.isAcknowledged) {
                    true
                } else {
                    val ackParams = AcknowledgePurchaseParams.newBuilder()
                        .setPurchaseToken(token)
                        .build()
                    withTimeoutOrNull(10_000L) {
                        suspendCancellableCoroutine<Boolean> { cont ->
                            client.acknowledgePurchase(ackParams) { res ->
                                if (cont.isActive) cont.resume(res.responseCode == BillingClient.BillingResponseCode.OK)
                            }
                        }
                    } == true
                }
                if (ackOk) {
                    TokenStore.setPro(true)
                    cachedRewardedAd = null
                    if (pending?.product == StoreProduct.PRO_LIFETIME) {
                        completePending(pending, PurchaseResult.Success(StoreProduct.PRO_LIFETIME))
                    }
                } else if (pending?.product == StoreProduct.PRO_LIFETIME) {
                    val msg = appContext?.getString(R.string.mon_billing_unavailable) ?: "Billing unavailable."
                    completePending(pending, PurchaseResult.Unavailable(msg))
                }
            } else {
                // Consumable (Paket 5 Token) — lindungi dari double-consume / double-credit
                val consumeParams = ConsumeParams.newBuilder()
                    .setPurchaseToken(token)
                    .build()
                val consumeOk = withTimeoutOrNull(10_000L) {
                    suspendCancellableCoroutine<Boolean> { cont ->
                        client.consumeAsync(consumeParams) { res, _ ->
                            if (cont.isActive) cont.resume(res.responseCode == BillingClient.BillingResponseCode.OK)
                        }
                    }
                } == true
                if (consumeOk) {
                    val newlyCredited = markTokenCreditedIfNew(token)
                    if (pending?.product == product) {
                        if (newlyCredited) {
                            // MonetizationManager.buyProduct akan menambahkan token saat menerima Success
                            completePending(pending, PurchaseResult.Success(product))
                        } else {
                            completePending(pending, PurchaseResult.Cancelled)
                        }
                    } else if (newlyCredited) {
                        // Transaksi pending/unconsumed yang baru selesai di latar belakang
                        TokenStore.addTokens(product.tokenAmount)
                    }
                } else if (pending?.product == product) {
                    val msg = appContext?.getString(R.string.mon_billing_unavailable) ?: "Billing unavailable."
                    completePending(pending, PurchaseResult.Unavailable(msg))
                }
            }
        } finally {
            inFlightPurchaseTokens.remove(token)
        }
    }

    private fun markTokenCreditedIfNew(purchaseToken: String): Boolean {
        synchronized(creditedLock) {
            val sp = billingPrefs ?: return true
            val existing = sp.getString(KEY_CREDITED_TOKENS, "")
                .orEmpty()
                .split('\n')
                .filter { it.isNotEmpty() }
                .toMutableList()
            if (purchaseToken in existing) return false
            existing.add(purchaseToken)
            val trimmed = if (existing.size > MAX_CREDITED_TOKENS) {
                existing.takeLast(MAX_CREDITED_TOKENS)
            } else {
                existing
            }
            sp.edit().putString(KEY_CREDITED_TOKENS, trimmed.joinToString("\n")).commit()
            return true
        }
    }

    private fun completePending(pending: PendingPurchase?, result: PurchaseResult) {
        if (pending == null) return
        synchronized(pendingPurchaseLock) {
            if (activePurchase === pending) {
                activePurchase = null
            }
        }
        if (!pending.deferred.isCompleted) {
            pending.deferred.complete(result)
        }
    }

    override fun onOperationCompleted(activity: Activity?) = Unit
}
