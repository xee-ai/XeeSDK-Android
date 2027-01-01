package ai.xee.sdk.internal.billing

import android.app.Activity
import android.content.Context
import ai.xee.sdk.XeeError
import ai.xee.sdk.XeeReplacement
import ai.xee.sdk.internal.core.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode as Code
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

/** Google Play's billing. The connection and retry rules come from the upstream SDK's `StoreManager` (see LICENSE). */
internal class PlayBillingGateway(context: Context) : BillingGateway, PurchasesUpdatedListener {
    private var waiting: CompletableDeferred<Pair<BillingResult, List<Purchase>>>? = null
    private val purchaseLock = Mutex()
    private val connectLock = Mutex()

    private val client = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().enablePrepaidPlans().build())
        .enableAutoServiceReconnection()
        .build()

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        waiting?.complete(result to purchases.orEmpty())
    }

    private suspend fun connect() = connectLock.withLock {
        if (client.isReady) return@withLock
        var attempt = 0
        while (true) {
            val result = suspendCancellableCoroutine<BillingResult> { c ->
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(r: BillingResult) {
                        if (c.isActive) c.resume(r)
                    }
                    override fun onBillingServiceDisconnected() {
                        Log.v("Google Play's billing service disconnected.")
                    }
                })
            }
            if (result.responseCode == Code.OK) return@withLock
            if (!isRetriable(result.responseCode) || ++attempt >= MAX_ATTEMPTS) throw errorOf(result, "connecting to Google Play")
            delay(RETRY_DELAY_MS)
        }
    }

    private suspend fun <T> retrying(what: String, call: suspend () -> Pair<BillingResult, T>): T {
        var attempt = 0
        while (true) {
            connect()
            val (result, value) = call()
            if (result.responseCode == Code.OK) return value
            if (!isRetriable(result.responseCode) || ++attempt >= MAX_ATTEMPTS) throw errorOf(result, what)
            delay(RETRY_DELAY_MS)
        }
    }

    override suspend fun products(ids: List<String>): List<StoreProduct> {
        if (ids.isEmpty()) return emptyList()
        return (queryDetails(ids, ProductType.SUBS) + queryDetails(ids, ProductType.INAPP)).flatMap(::toStoreProducts)
    }

    private suspend fun queryDetails(ids: List<String>, type: String): List<ProductDetails> = retrying("reading products") {
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            ids.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build() },
        ).build()
        suspendCancellableCoroutine { c ->
            client.queryProductDetailsAsync(params) { result, answer ->
                if (c.isActive) c.resume(result to answer.productDetailsList)
            }
        }
    }

    override suspend fun purchase(activity: Activity?, product: StoreProduct, accountToken: String, replacement: XeeReplacement?): StoreOutcome = purchaseLock.withLock {
        val host = activity ?: throw XeeError(XeeError.Code.BAD_ARGUMENT, "makePurchase needs the Activity on screen.")
        val details = product.details ?: throw XeeError(XeeError.Code.PRODUCT_NOT_AVAILABLE, "Google Play does not offer ${product.productId} to this person.")
        connect()
        val itemParams = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details)
        product.offerToken?.let(itemParams::setOfferToken)
        val flow = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(itemParams.build()))
            .setObfuscatedAccountId(accountToken)
        replacement?.let { flow.setSubscriptionUpdateParams(updateParams(it)) }
        val answer = CompletableDeferred<Pair<BillingResult, List<Purchase>>>()
        waiting = answer
        val launched = client.launchBillingFlow(host, flow.build())
        if (launched.responseCode != Code.OK) {
            waiting = null
            throw errorOf(launched, "opening Google's purchase sheet")
        }
        val (result, purchases) = answer.await()
        waiting = null
        when (result.responseCode) {
            Code.USER_CANCELED -> StoreOutcome.Cancelled
            Code.OK -> {
                val bought = purchases.firstOrNull { product.productId in it.products }
                    ?: throw XeeError(XeeError.Code.BILLING, "Google Play finished without the purchase of ${product.productId}. Try restoring purchases.")
                if (bought.purchaseState == Purchase.PurchaseState.PENDING) StoreOutcome.Pending
                else StoreOutcome.Purchased(toStorePurchase(bought, product.isSubscription))
            }
            else -> throw errorOf(result, "making the purchase")
        }
    }

    private suspend fun updateParams(replacement: XeeReplacement): BillingFlowParams.SubscriptionUpdateParams {
        val old = activePurchases().firstOrNull { it.isSubscription && it.productId == replacement.oldVendorProductId }
            ?: throw XeeError(XeeError.Code.BAD_ARGUMENT, "The person has no subscription to ${replacement.oldVendorProductId} to replace.")
        return BillingFlowParams.SubscriptionUpdateParams.newBuilder()
            .setOldPurchaseToken(old.token)
            .setSubscriptionReplacementMode(replacementMode(replacement.mode))
            .build()
    }

    override suspend fun activePurchases(): List<StorePurchase> =
        queryPurchases(ProductType.SUBS, true) + queryPurchases(ProductType.INAPP, false)

    private suspend fun queryPurchases(type: String, subscription: Boolean): List<StorePurchase> = retrying("reading purchases") {
        val params = QueryPurchasesParams.newBuilder().setProductType(type).build()
        suspendCancellableCoroutine { c ->
            client.queryPurchasesAsync(params) { result, list ->
                if (c.isActive) c.resume(result to list.map { toStorePurchase(it, subscription) })
            }
        }
    }

    override suspend fun consume(token: String) {
        retrying("finishing the purchase") {
            suspendCancellableCoroutine { c ->
                client.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(token).build()) { result, _ ->
                    if (c.isActive) c.resume(result to Unit)
                }
            }
        }
    }

    private fun toStorePurchase(p: Purchase, subscription: Boolean) = StorePurchase(
        token = p.purchaseToken,
        productId = p.products.firstOrNull().orEmpty(),
        orderId = p.orderId,
        isPurchased = p.purchaseState == Purchase.PurchaseState.PURCHASED,
        isSubscription = subscription,
    )

    private fun isRetriable(code: Int) = code in RETRIABLE

    private fun errorOf(result: BillingResult, what: String): XeeError {
        val code = when (result.responseCode) {
            Code.BILLING_UNAVAILABLE, Code.SERVICE_UNAVAILABLE, Code.SERVICE_DISCONNECTED -> XeeError.Code.BILLING_UNAVAILABLE
            Code.ITEM_UNAVAILABLE -> XeeError.Code.PRODUCT_NOT_AVAILABLE
            Code.ITEM_ALREADY_OWNED -> XeeError.Code.ALREADY_OWNED
            Code.NETWORK_ERROR -> XeeError.Code.NETWORK
            else -> XeeError.Code.BILLING
        }
        return XeeError(code, "Google Play refused $what (${result.responseCode}): ${result.debugMessage}")
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val RETRY_DELAY_MS = 2_000L
        val RETRIABLE = setOf(Code.SERVICE_DISCONNECTED, Code.SERVICE_UNAVAILABLE, Code.NETWORK_ERROR, Code.ERROR)
    }
}

internal fun replacementMode(mode: XeeReplacement.Mode): Int = when (mode) {
    XeeReplacement.Mode.WITH_TIME_PRORATION -> BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION
    XeeReplacement.Mode.CHARGE_PRORATED_PRICE -> BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_PRORATED_PRICE
    XeeReplacement.Mode.CHARGE_FULL_PRICE -> BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.CHARGE_FULL_PRICE
    XeeReplacement.Mode.WITHOUT_PRORATION -> BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITHOUT_PRORATION
    XeeReplacement.Mode.DEFERRED -> BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.DEFERRED
}

/** The offer to sell of a base plan's: one with a free trial when this person is eligible for one, else Google's first. */
internal fun <T> pickOffer(offers: List<T>, freeTrial: (T) -> Boolean): T = offers.firstOrNull(freeTrial) ?: offers.first()

/** One sellable thing per base plan, with the offer [pickOffer] chooses. Google lists only offers this person may take. */
internal fun toStoreProducts(d: ProductDetails): List<StoreProduct> {
    val offers = d.subscriptionOfferDetails
    if (offers != null) {
        return offers.groupBy { it.basePlanId }.map { (plan, list) ->
            val offer = pickOffer(list) { o -> o.pricingPhases.pricingPhaseList.any { it.priceAmountMicros == 0L } }
            val phases = offer.pricingPhases.pricingPhaseList
            val paid = phases.lastOrNull { it.priceAmountMicros > 0 } ?: phases.last()
            StoreProduct(
                productId = d.productId,
                basePlanId = plan,
                offerToken = offer.offerToken,
                title = d.title,
                description = d.description,
                price = paid.formattedPrice,
                priceMicros = paid.priceAmountMicros,
                currency = paid.priceCurrencyCode,
                isSubscription = true,
                billingPeriod = paid.billingPeriod,
                freeTrialPeriod = phases.firstOrNull { it.priceAmountMicros == 0L }?.billingPeriod,
                details = d,
            )
        }
    }
    val one = d.oneTimePurchaseOfferDetails
    return listOf(
        StoreProduct(d.productId, null, null, d.title, d.description, one?.formattedPrice, one?.priceAmountMicros, one?.priceCurrencyCode, false, null, null, d),
    )
}
