package ai.xee.sdk.internal.billing

import android.app.Activity
import ai.xee.sdk.XeeReplacement
import com.android.billingclient.api.ProductDetails

/** A product as the store sells it. */
data class StoreProduct(
    val productId: String,
    val basePlanId: String?,
    val offerToken: String?,
    val title: String?,
    val description: String?,
    val price: String?,
    val priceMicros: Long?,
    val currency: String?,
    val isSubscription: Boolean,
    val billingPeriod: String?,
    val freeTrialPeriod: String?,
    val details: ProductDetails?,
)

/** A purchase on the person's Google account. `isPurchased` is false while it waits for payment. */
data class StorePurchase(
    val token: String,
    val productId: String,
    val orderId: String?,
    val isPurchased: Boolean,
    val isSubscription: Boolean,
)

sealed class StoreOutcome {
    data class Purchased(val purchase: StorePurchase) : StoreOutcome()
    data object Pending : StoreOutcome()
    data object Cancelled : StoreOutcome()
}

/** What the SDK asks of the store. Google Play in an app; a fake in tests. It never acknowledges: the server does (see the design). */
interface BillingGateway {
    suspend fun products(ids: List<String>): List<StoreProduct>

    suspend fun purchase(activity: Activity?, product: StoreProduct, accountToken: String, replacement: XeeReplacement?): StoreOutcome

    /** Every purchase the account holds now, paid or waiting. */
    suspend fun activePurchases(): List<StorePurchase>

    /** Finishes a consumable, once the server has confirmed it. */
    suspend fun consume(token: String)
}
