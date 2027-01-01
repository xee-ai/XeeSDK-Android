package ai.xee.sdk

import com.android.billingclient.api.ProductDetails

/** What Google Play sells for a paywall's product, ready to show and to buy. */
class XeePaywallVariantProduct internal constructor(
    val vendorProductId: String,
    val basePlanId: String?,
    val paywallId: String,
    val variationId: String,
    val accessLevelId: String?,
    val productType: String?,
    /** Google's own product, for anything this class does not cover. */
    val productDetails: ProductDetails?,
    /** Which offer of the base plan is sold: a free trial when the person is eligible, else Google's first. */
    internal val offerToken: String?,
    val localizedPrice: String?,
    val priceAmountMicros: Long?,
    val currencyCode: String?,
    val title: String?,
    val description: String?,
    val isSubscription: Boolean,
    /** A billing period in ISO 8601, such as `P1M`. */
    val billingPeriod: String?,
    /** The free trial's length, when this offer starts with one. */
    val freeTrialPeriod: String?,
)

/** How a purchase of a subscription replaces the one the person has. */
data class XeeReplacement(val oldVendorProductId: String, val mode: Mode = Mode.CHARGE_PRORATED_PRICE) {
    enum class Mode { WITH_TIME_PRORATION, CHARGE_PRORATED_PRICE, CHARGE_FULL_PRICE, WITHOUT_PRORATION, DEFERRED }
}

sealed class XeePurchaseResult {
    /** Paid. Check [profile] for access: when [verified] is false, Xee could not check it yet and retries at each launch. */
    data class Success(val profile: XeeProfile, val verified: Boolean) : XeePurchaseResult()

    /** The person closed Google's sheet. */
    data object UserCancelled : XeePurchaseResult()

    /** Waiting on something outside the app, such as cash at a shop. Access comes when it is paid. */
    data object Pending : XeePurchaseResult()
}
