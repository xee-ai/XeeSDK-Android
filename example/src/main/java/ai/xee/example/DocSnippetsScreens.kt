// More samples from the Android docs: screens, values, tests and languages. Checked by `scripts/check-doc-snippets.py`.
package ai.xee.example

import android.app.Activity
import ai.xee.sdk.Xee
import ai.xee.sdk.XeeError
import ai.xee.sdk.XeePaywallConfig
import ai.xee.sdk.XeePaywallVariant
import ai.xee.sdk.XeePaywallVariantProduct
import ai.xee.sdk.XeeView
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource

private fun showPaywall() = Unit
private fun PaywallContent(config: XeePaywallConfig, products: List<XeePaywallVariantProduct>) = Unit

private suspend fun paywallWithDefaults() {
    // snippet: android-get-paywall-basic
    val variant = try {
        Xee.getPaywallVariant("main")
    } catch (e: XeeError) {
        null // Show the paywall with the defaults in your code.
    }
    // end snippet
    variant?.let { readValues(it) }
}

private suspend fun paywallInFrench() {
    // snippet: android-get-paywall-options
    val variant = Xee.getPaywallVariant("main", locale = "fr", loadTimeoutMs = 3_000)
    // end snippet
    readValues(variant)
}

private fun readValues(variant: XeePaywallVariant) {
    // snippet: android-read-values
    val config = variant.config
    val headline = config.string("headline", "Unlock Unlimited Shorts")
    val showTrialToggle = config.bool("show_trial_toggle", true)
    val features = config.stringList("features", listOf("Unlimited shorts", "AI captions"))
    // end snippet
    println("$headline $showTrialToggle $features")
}

// snippet: android-product-rows
@Composable
fun ProductRows(products: List<XeePaywallVariantProduct>, onBuy: (XeePaywallVariantProduct) -> Unit) {
    Column {
        products.forEach { product ->
            Button(onClick = { onBuy(product) }) {
                val trial = product.freeTrialPeriod?.let { " · free trial" }.orEmpty()
                Text("${product.title ?: product.vendorProductId}: ${product.localizedPrice.orEmpty()}$trial")
            }
        }
    }
}
// end snippet

// snippet: android-log-view-compose
@Composable
fun PaywallScreen(variant: XeePaywallVariant, products: List<XeePaywallVariantProduct>) {
    LaunchedEffect(variant.variationId) {
        Xee.logShowPaywallVariant(variant)
    }
    PaywallContent(variant.config, products)
}
// end snippet

private suspend fun abTest() {
    // snippet: android-ab-test-read
    val variant = Xee.getPaywallVariant("main")
    // variant.abTestName is the test's name, or "default" when none is running.
    // variant.variationId is "main.v4.B" for arm B on version 4, "main.v4" with no test.
    val products = Xee.getPaywallVariantProducts(variant)
    Xee.logShowPaywallVariant(variant)
    // end snippet
    println(products.size)
}

private suspend fun hasPremiumCheck() {
    // snippet: android-has-premium
    suspend fun hasPremium(): Boolean = try {
        Xee.getProfile().accessLevels["premium"]?.isActive == true
    } catch (e: XeeError) {
        false
    }

    if (!hasPremium()) showPaywall()
    // end snippet
}

private fun promoCode(activity: Activity) {
    // snippet: android-promo-code
    Xee.presentCodeRedemption(activity)
    // end snippet
}

private fun optOut(declined: Boolean) {
    // snippet: android-track-opt-out
    if (declined) Xee.optOutTracking() else Xee.optInTracking()
    // end snippet
}

private fun screenOrder(view: XeeView) {
    // snippet: android-view-screen-order
    val order = view.config.stringList("screen_order", listOf("welcome", "goals", "notifications"))
    // end snippet
    println(order)
}

// snippet: android-view-onboarding
@Composable
fun OnboardingFlow() {
    var onboarding by remember { mutableStateOf<XeeView?>(null) }
    LaunchedEffect(Unit) { onboarding = Xee.getView("onboarding") }

    val view = onboarding
    if (view == null) {
        CircularProgressIndicator()
        return
    }
    LaunchedEffect(view) {
        Xee.logShowView(view)
        Xee.time("onboarding_finished")
        Xee.track("onboarding_started")
    }
    WelcomeScreen(view.config)
}

@Composable
fun WelcomeScreen(config: XeePaywallConfig) {
    Column {
        Text(config.string("welcome_title", stringResource(R.string.welcome_title)))
        if (config.bool("show_skip", true)) {
            TextButton(onClick = { Xee.track("onboarding_skipped") }) { Text("Skip") }
        }
    }
}
// end snippet

@Composable
private fun Headline(config: XeePaywallConfig) {
    // snippet: android-localized-default
    Text(config.string("headline", stringResource(R.string.unlock_everything)))
    // end snippet
}
