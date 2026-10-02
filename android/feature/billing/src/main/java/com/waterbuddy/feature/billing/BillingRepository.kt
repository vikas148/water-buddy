package com.waterbuddy.feature.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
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
import com.android.billingclient.api.consumePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.social.CollectionRepository
import com.waterbuddy.core.network.AuthSession
import com.waterbuddy.core.network.ProductGrantDto
import com.waterbuddy.core.network.VerifyPurchaseDto
import com.waterbuddy.core.network.WaterBuddyApi
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Where a purchase is, for the paywall to show. */
sealed interface PurchaseState {
    data object Idle : PurchaseState
    /** Paid with a slow method (cash, some UPI flows); Premium starts once Google Play confirms it. */
    data object Pending : PurchaseState
    data object Verifying : PurchaseState
    data object Done : PurchaseState
    data class Failed(val message: String) : PurchaseState
}

/** Where a Droplet pack purchase is, for the Shop to show. */
sealed interface PackState {
    data object Idle : PackState
    data object Pending : PackState
    data object Verifying : PackState
    /** [droplets] were just added (0 if this purchase was already added before); [balance] is the new total. */
    data class Added(val droplets: Int, val balance: Int) : PackState
    data class Failed(val message: String) : PackState
}

class BillingUnavailableException(message: String) : Exception(message)

/**
 * Premium and Droplet packs through Google Play. Prices always come from Play (never hard-coded), and
 * every purchase token goes to the server (POST /v1/billing/verify, or /verify-product for packs): it
 * checks it with Google, acknowledges or consumes it, and decides who has Premium and how many
 * Droplets. The app only reads those answers back.
 */
@Singleton
class BillingRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val api: WaterBuddyApi,
    private val config: ConfigRepository,
    private val session: AuthSession,
    private val collection: CollectionRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectLock = Mutex()
    private val client = BillingClient.newBuilder(context)
        .setListener(PurchasesUpdatedListener(::onPurchasesUpdated))
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    private val _state = MutableStateFlow<PurchaseState>(PurchaseState.Idle)
    val state: StateFlow<PurchaseState> = _state

    private val _packState = MutableStateFlow<PackState>(PackState.Idle)
    val packState: StateFlow<PackState> = _packState

    /** The plan being bought, so its price goes to the server with the token. */
    @Volatile private var buying: Plan? = null

    /** The same for a Droplet pack. Only one of the two is set at a time. */
    @Volatile private var buyingPack: Pack? = null

    /** Premium's base plans, each with the offer this user should see. Throws [BillingUnavailableException]. */
    suspend fun plans(): List<Plan> {
        connect()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT_ID).setProductType(ProductType.SUBS).build()))
            .build()
        val result = client.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingResponseCode.OK) throw unavailable(result.billingResult)
        val details = result.productDetailsList.orEmpty().firstOrNull() ?: return emptyList()
        val offers = details.subscriptionOfferDetails.orEmpty().map { o ->
            val phases = o.pricingPhases.pricingPhaseList.map { Phase(it.priceAmountMicros, it.formattedPrice, it.priceCurrencyCode, it.billingPeriod, it.billingCycleCount) }
            Offer(o.basePlanId, o.offerId, o.offerToken, o.offerTags, phases)
        }
        // Which free trial this user is offered is an experiment (admin panel → Experiments).
        return choosePlans(offers, trialTag = config.config.value.experiments[TRIAL_EXPERIMENT]).map { it.copy(details = details) }
    }

    /** Opens Google Play's purchase sheet; the result arrives in [onPurchasesUpdated]. */
    suspend fun buy(activity: Activity, plan: Plan) {
        val details = plan.details as? ProductDetails ?: return
        try {
            connect()
        } catch (e: BillingUnavailableException) {
            _state.value = PurchaseState.Failed(e.message ?: "Google Play isn't available right now.")
            return
        }
        buying = plan
        buyingPack = null
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(plan.offerToken).build()),
            )
            // Lets Play spot one account buying for many; never the raw user ID.
            .apply { session.uid?.let { setObfuscatedAccountId(sha256(it)) } }
            .build()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingResponseCode.OK) _state.value = PurchaseState.Failed(message(result))
    }

    /** Droplet packs with Play's prices, smallest first. Throws [BillingUnavailableException]. */
    suspend fun packs(): List<Pack> {
        connect()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(PACK_DROPLETS.keys.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(ProductType.INAPP).build() })
            .build()
        val result = client.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingResponseCode.OK) throw unavailable(result.billingResult)
        return result.productDetailsList.orEmpty().mapNotNull { d ->
            val offer = d.oneTimePurchaseOfferDetails ?: return@mapNotNull null
            val droplets = PACK_DROPLETS[d.productId] ?: return@mapNotNull null
            Pack(d.productId, droplets, offer.formattedPrice, offer.priceAmountMicros, offer.priceCurrencyCode, d)
        }.sortedBy { it.droplets }
    }

    /** Opens Google Play's purchase sheet for a Droplet pack; the result arrives in [onPurchasesUpdated]. */
    suspend fun buyPack(activity: Activity, pack: Pack) {
        val details = pack.details as? ProductDetails ?: return
        try {
            connect()
        } catch (e: BillingUnavailableException) {
            _packState.value = PackState.Failed(e.message ?: "Google Play isn't available right now.")
            return
        }
        buyingPack = pack
        buying = null
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).build()))
            .apply { session.uid?.let { setObfuscatedAccountId(sha256(it)) } }
            .build()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingResponseCode.OK) _packState.value = PackState.Failed(message(result))
    }

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        val pack = buyingPack != null
        when (result.responseCode) {
            BillingResponseCode.OK -> purchases.orEmpty().forEach { p -> scope.launch { if (isPack(p)) handlePack(p) else handle(p) } }
            BillingResponseCode.USER_CANCELED -> if (pack) _packState.value = PackState.Idle else _state.value = PurchaseState.Idle
            // For a pack: an earlier one of the same kind was paid but never added. Add it now.
            BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { if (pack) syncPacks(announce = true) else restore() }
            else -> if (pack) _packState.value = PackState.Failed(message(result)) else _state.value = PurchaseState.Failed(message(result))
        }
    }

    /** "Restore purchase": sends every Premium purchase on this Google account to the server. */
    suspend fun restore() {
        _state.value = PurchaseState.Verifying
        val purchases = try {
            subscriptions()
        } catch (e: BillingUnavailableException) {
            _state.value = PurchaseState.Failed(e.message ?: "Google Play isn't available right now.")
            return
        }
        val bought = purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (bought.isEmpty()) {
            _state.value = PurchaseState.Failed(
                if (purchases.any { it.purchaseState == Purchase.PurchaseState.PENDING }) "Your payment is still pending with Google Play."
                else "No Premium subscription found on this Google account.",
            )
            return
        }
        bought.forEach { handle(it) }
    }

    /**
     * At app start: finishes purchases that were paid but never confirmed (the app closed, or the
     * phone was offline), and restores Premium after a reinstall, when the app signs in as a new user.
     */
    fun syncPurchases() {
        scope.launch {
            try {
                val premium = config.config.value.premium.active
                subscriptions()
                    .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && (!it.isAcknowledged || !premium) }
                    .forEach { verify(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i(TAG, "Purchase sync skipped: ${e.message}")
            }
            syncPacks(announce = false)
        }
    }

    /**
     * Adds Droplet packs that were paid but never added (the app closed, the phone was offline, or a
     * slow payment went through later). Safe to repeat: the server adds each purchase only once.
     * With [announce], the Shop shows what was added.
     */
    suspend fun syncPacks(announce: Boolean) {
        try {
            connect()
            val result = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(ProductType.INAPP).build())
            if (result.billingResult.responseCode != BillingResponseCode.OK) return
            result.purchasesList.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && isPack(it) }.forEach { p ->
                val grant = verifyPack(p)
                if (announce && grant.granted > 0) _packState.value = PackState.Added(grant.granted, grant.droplets)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "Pack sync skipped: ${e.message}")
        }
    }

    fun clearState() {
        _state.value = PurchaseState.Idle
    }

    fun clearPackState() {
        _packState.value = PackState.Idle
    }

    private fun isPack(purchase: Purchase) = purchase.products.any { it in PACK_DROPLETS }

    private suspend fun handlePack(purchase: Purchase) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PENDING -> _packState.value = PackState.Pending
            Purchase.PurchaseState.PURCHASED -> {
                _packState.value = PackState.Verifying
                _packState.value = try {
                    val grant = verifyPack(purchase)
                    if (grant.pending) PackState.Pending else PackState.Added(grant.granted, grant.droplets)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    PackState.Failed("Paid, but we couldn't reach Water Buddy to add your Droplets. They'll be added next time you open the app.")
                } catch (e: Exception) {
                    Log.w(TAG, "Pack verify failed", e)
                    PackState.Failed("Paid, but adding your Droplets failed. They'll be added next time you open the Shop. If not, contact support from the email on your account.")
                }
            }
            else -> Unit
        }
    }

    /** The server checks the pack with Google, adds its Droplets once and consumes it. */
    private suspend fun verifyPack(purchase: Purchase): ProductGrantDto {
        val productId = purchase.products.first { it in PACK_DROPLETS }
        val pack = buyingPack?.takeIf { it.productId == productId }
        val grant = api.verifyProduct(VerifyPurchaseDto(productId, purchase.purchaseToken, pack?.priceMicros, pack?.currency))
        if (pack != null) buyingPack = null
        if (!grant.pending) {
            // The server consumed it already; this tells Play on the phone straight away, so it can be bought again.
            runCatching { client.consumePurchase(ConsumeParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()) }
            runCatching { collection.refresh() }
        }
        return grant
    }

    private suspend fun handle(purchase: Purchase) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PENDING -> _state.value = PurchaseState.Pending
            Purchase.PurchaseState.PURCHASED -> {
                _state.value = PurchaseState.Verifying
                _state.value = try {
                    if (verify(purchase)) PurchaseState.Done else PurchaseState.Failed("Google Play says this subscription isn't active.")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    PurchaseState.Failed("Paid, but we couldn't reach Water Buddy to switch Premium on. It will switch on next time you open the app.")
                } catch (e: Exception) {
                    Log.w(TAG, "Verify failed", e)
                    PurchaseState.Failed("Paid, but switching Premium on failed. Try Restore purchase in a bit, or contact support from the email on your account.")
                }
            }
            else -> Unit
        }
    }

    /** The server checks the token with Google and acknowledges it; true if Premium is now on. */
    private suspend fun verify(purchase: Purchase): Boolean {
        val plan = buying?.takeIf { purchase.products.contains(PRODUCT_ID) }
        val productId = purchase.products.firstOrNull() ?: PRODUCT_ID
        val premium = api.verifyPurchase(VerifyPurchaseDto(productId, purchase.purchaseToken, plan?.priceMicros, plan?.currency))
        buying = null
        // Pull the new entitlement into config, which every screen reads.
        runCatching { config.refresh() }
        return premium.premium
    }

    private suspend fun subscriptions(): List<Purchase> {
        connect()
        val result = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(ProductType.SUBS).build())
        if (result.billingResult.responseCode != BillingResponseCode.OK) throw unavailable(result.billingResult)
        return result.purchasesList.filter { PRODUCT_ID in it.products }
    }

    private suspend fun connect() = connectLock.withLock {
        if (client.isReady) return@withLock
        // Connects on first use and again after Play drops the connection; a failed attempt can simply be retried.
        val result = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
            suspendCancellableCoroutine<BillingResult> { cont ->
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (cont.isActive) cont.resume(result)
                    }

                    override fun onBillingServiceDisconnected() = Unit // the next call connects again
                })
            }
        } ?: throw BillingUnavailableException("Couldn't reach Google Play. Check your internet connection and try again.")
        if (result.responseCode != BillingResponseCode.OK) throw unavailable(result)
    }

    private fun unavailable(result: BillingResult) = BillingUnavailableException(message(result))

    private fun message(result: BillingResult): String = when (result.responseCode) {
        BillingResponseCode.BILLING_UNAVAILABLE -> "Google Play Billing isn't available on this phone or account."
        BillingResponseCode.SERVICE_UNAVAILABLE, BillingResponseCode.SERVICE_DISCONNECTED, BillingResponseCode.NETWORK_ERROR -> "Couldn't reach Google Play. Check your internet connection and try again."
        BillingResponseCode.ITEM_UNAVAILABLE -> "That isn't available in your country yet."
        BillingResponseCode.DEVELOPER_ERROR -> "That isn't set up for this version of the app yet."
        else -> "Google Play couldn't finish that (code ${result.responseCode}). Please try again."
    }

    companion object {
        /** The subscription's product ID in Play Console (infra/README.md, section 6). */
        const val PRODUCT_ID = "premium"
        const val TRIAL_EXPERIMENT = "trial_length"
        const val PLAN_EXPERIMENT = "paywall_plan"
        private const val TAG = "Billing"
        private const val CONNECT_TIMEOUT_MS = 15_000L

        fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
