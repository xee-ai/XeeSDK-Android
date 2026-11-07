// The samples in the Android docs, compiled here. `scripts/check-doc-snippets.py` fails when a doc and this file differ.
package ai.xee.example

import android.app.Activity
import android.app.Application
import ai.xee.sdk.Xee
import ai.xee.sdk.XeeConfig
import ai.xee.sdk.XeeError
import ai.xee.sdk.XeeFallbackFile
import ai.xee.sdk.XeeListener
import ai.xee.sdk.XeePaywallVariant
import ai.xee.sdk.XeePaywallVariantProduct
import ai.xee.sdk.XeeProfile
import ai.xee.sdk.XeeProfileParameters
import ai.xee.sdk.XeePurchaseResult
import ai.xee.sdk.XeeReplacement
import android.content.Context

private fun unlockPremium() = Unit
private fun showError(error: XeeError) = Unit
private fun show(variant: XeePaywallVariant, products: List<XeePaywallVariantProduct>) = Unit
private fun render(title: String) = Unit

// snippet: android-activate
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Xee.activate(this, "YOUR_SDK_KEY")
    }
}
// end snippet

private fun activateWithConfig(context: Context) {
    // snippet: android-activate-config
    val config = XeeConfig.Builder("YOUR_SDK_KEY")
        .customerUserId("customer-1")
        .build()
    Xee.activate(context, config)
    // end snippet
}

private suspend fun identifyUser() {
    // snippet: android-identify
    Xee.identify("customer-1")
    // ... and when the person signs out:
    Xee.logout()
    // end snippet
}

private suspend fun updateFacts() {
    // snippet: android-update-profile
    Xee.updateProfile(XeeProfileParameters(email = "a@example.com"))
    // end snippet
}

private suspend fun loadPaywall() {
    // snippet: android-get-paywall
    try {
        val variant = Xee.getPaywallVariant("main")
        val title = variant.config.string("title", "Go premium")
        val products = Xee.getPaywallVariantProducts(variant)
        show(variant, products)
        render(title)
        Xee.logShowPaywallVariant(variant)
    } catch (e: XeeError) {
        showError(e)
    }
    // end snippet
}

private suspend fun fallback(context: Context) {
    // snippet: android-fallback
    Xee.setFallback(context, XeeFallbackFile.Asset("xee_fallback.json"))
    // end snippet
}

private suspend fun onboarding() {
    // snippet: android-view
    val view = Xee.getView("onboarding")
    render(view.config.string("title", "Welcome"))
    Xee.logShowView(view)
    // end snippet
}

private suspend fun buy(activity: Activity, product: XeePaywallVariantProduct) {
    // snippet: android-make-purchase
    try {
        when (val result = Xee.makePurchase(activity, product)) {
            is XeePurchaseResult.Success -> {
                if (result.profile.accessLevels["premium"]?.isActive == true) unlockPremium()
            }
            XeePurchaseResult.Pending -> Unit // Waiting on payment outside the app. Access comes when it is paid.
            XeePurchaseResult.UserCancelled -> Unit // The person closed Google's sheet. Leave the paywall open.
        }
    } catch (e: XeeError) {
        showError(e)
    }
    // end snippet
}

private suspend fun upgrade(activity: Activity, yearly: XeePaywallVariantProduct) {
    // snippet: android-replace
    Xee.makePurchase(activity, yearly, XeeReplacement("premium_monthly", XeeReplacement.Mode.CHARGE_PRORATED_PRICE))
    // end snippet
}

private suspend fun restore() {
    // snippet: android-restore
    val profile = Xee.restorePurchases()
    if (profile.accessLevels["premium"]?.isActive == true) unlockPremium()
    // end snippet
}

private suspend fun status() {
    // snippet: android-status
    val profile: XeeProfile = Xee.getProfile()
    val premium = profile.accessLevels["premium"]?.isActive == true
    // end snippet
    if (premium) unlockPremium()
}

private fun listen() {
    // snippet: android-listener
    Xee.listener = XeeListener { profile ->
        if (profile.accessLevels["premium"]?.isActive == true) unlockPremium()
    }
    // end snippet
}

private suspend fun ownCode(token: String) {
    // snippet: android-report-purchase
    Xee.reportPurchase(purchaseToken = token, productId = "premium_play", isSubscription = true)
    // end snippet
}

private fun tracking() {
    // snippet: android-track
    Xee.track("onboarding_started")
    Xee.track("onboarding_step_viewed", mapOf("screen" to "goals", "step" to 2))
    // end snippet
    // snippet: android-track-time
    Xee.time("onboarding_finished")
    // ... the person goes through the screens ...
    Xee.track("onboarding_finished")
    // end snippet
}
