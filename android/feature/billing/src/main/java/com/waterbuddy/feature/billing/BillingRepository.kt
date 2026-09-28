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
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.network.AuthSession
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

class BillingUnavailableException(message: String) : Exception(message)

/**
 * Premium through Google Play. Prices always come from Play (never hard-coded), and every purchase
 * token goes to POST /v1/billing/verify: the server checks it with Google, acknowledges it and
 * decides who has Premium. The app only reads that answer back from /v1/config.
 */
@Singleton
class BillingRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val api: WaterBuddyApi,
    private val config: ConfigRepository,
    private val session: AuthSession,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectLock = Mutex()
    private val client = BillingClient.newBuilder(context)
        .setListener(PurchasesUpdatedListener(::onPurchasesUpdated))
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    private val _state = MutableStateFlow<PurchaseState>(PurchaseState.Idle)
    val state: StateFlow<PurchaseState> = _state

    /** The plan being bought, so its price goes to the server with the token. */
    @Volatile private var buying: Plan? = null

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

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> purchases.orEmpty().forEach { p -> scope.launch { handle(p) } }
            BillingResponseCode.USER_CANCELED -> _state.value = PurchaseState.Idle
            BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { restore() }
            else -> _state.value = PurchaseState.Failed(message(result))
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
        }
    }

    fun clearState() {
        _state.value = PurchaseState.Idle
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
                    PurchaseState.Failed("Paid, but switching Premium on failed. Try Restore purchase in a bit, or contact support with your Support ID.")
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
        BillingResponseCode.ITEM_UNAVAILABLE -> "Premium isn't available in your country yet."
        BillingResponseCode.DEVELOPER_ERROR -> "Premium isn't set up for this version of the app."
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
