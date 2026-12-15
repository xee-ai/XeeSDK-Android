// The samples in the docs page android-migrate-to-xee, compiled here. `scripts/check-doc-snippets.py` checks them.
package ai.xee.example

import android.app.Activity
import android.app.Application
import ai.xee.sdk.Xee
import ai.xee.sdk.XeeConfig
import ai.xee.sdk.XeeError
import ai.xee.sdk.XeePaywallVariant
import ai.xee.sdk.XeePaywallVariantProduct
import ai.xee.sdk.XeePurchaseResult
import com.android.billingclient.api.Purchase

private fun signedInUserId(): String? = null
private fun track(name: String, value: Boolean) = Unit
private fun unlockPaidFeatures() = Unit

class MigratingApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // snippet: android-migrate-activate
        // Next to Adapty.activate, which stays as it is. Xee never acknowledges or consumes a purchase it did not sell.
        val config = XeeConfig.Builder("xee_YOUR_SDK_KEY")
            .customerUserId(signedInUserId()) // null when nobody is signed in
            .build()
        Xee.activate(this, config)
        // end snippet
    }
}

private suspend fun migratePaywall() {
    // snippet: android-migrate-paywall
    // Adapty's placement ID is now the paywall ID you created in Xee.
    val variant = Xee.getPaywallVariant("onboarding")
    val products = Xee.getPaywallVariantProducts(variant)

    // The values you had in the remote config are the paywall's variables.
    val headline = variant.config.string("headline", "Go premium")

    // Once the paywall is on screen:
    Xee.logShowPaywallVariant(variant)
    // end snippet
}

private fun productHelpers(product: XeePaywallVariantProduct) {
    // snippet: android-migrate-product-helpers
    val price = product.localizedPrice.orEmpty()          // "$9.99"
    val micros = product.priceAmountMicros                // 9990000, for your own formatting
    val currency = product.currencyCode                   // "USD"
    val period = product.billingPeriod                    // ISO 8601, such as "P1M"
    val trial = product.freeTrialPeriod                   // such as "P7D", set when this offer starts with a free trial
    val google = product.productDetails                   // Google's ProductDetails, for anything else
    // end snippet
}

private suspend fun reportAdaptyPurchase(purchase: Purchase, variant: XeePaywallVariant) {
    // snippet: android-migrate-report
    // After Adapty's makePurchase succeeds. `purchase` is the Google Play purchase in Adapty's result.
    Xee.reportPurchase(
        purchaseToken = purchase.purchaseToken,
        productId = purchase.products.first(),
        isSubscription = true,
        orderId = purchase.orderId,
        variationId = variant.variationId, // so the purchase counts for the right arm of a test
    )
    // end snippet
}

// snippet: android-migrate-both-access
suspend fun xeePremium(): Boolean = try {
    Xee.getProfile().accessLevels["premium"]?.isActive == true
} catch (e: XeeError) {
    false
}

// Premium if either service says so. `adaptyPremium` is what your Adapty code reads today.
suspend fun isPro(adaptyPremium: Boolean): Boolean = xeePremium() || adaptyPremium
// end snippet

// snippet: android-migrate-restore-subscribers
suspend fun bringSubscriberIntoXee(adaptyPremium: Boolean) {
    // Only when Adapty knows a subscriber that Xee does not yet.
    if (!adaptyPremium || xeePremium()) return
    try {
        val profile = Xee.restorePurchases()
        // Record the outcome in your own analytics: these counts tell you when to stop using Adapty.
        track("xee_restore_found_premium", profile.accessLevels["premium"]?.isActive == true)
    } catch (e: XeeError) {
        // Offline, or Google Play could not be reached. Try again at the next launch.
    }
}
// end snippet

// snippet: android-migrate-buy
suspend fun buyWithXee(activity: Activity, product: XeePaywallVariantProduct) {
    try {
        when (val result = Xee.makePurchase(activity, product)) {
            XeePurchaseResult.UserCancelled, XeePurchaseResult.Pending -> return // Nothing was paid yet.
            is XeePurchaseResult.Success ->
                if (result.profile.accessLevels["premium"]?.isActive == true) unlockPaidFeatures()
        }
    } catch (e: XeeError) {
        // Show e.message and let the user try again.
    }
}
// end snippet

// snippet: android-migrate-trial-used
suspend fun usedTrialBefore(productIds: Set<String>): Boolean = try {
    // `subscriptions` is keyed by product ID and keeps expired ones.
    Xee.getProfile().subscriptions.keys.any { it in productIds }
} catch (e: XeeError) {
    false
}
// end snippet
