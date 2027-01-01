package ai.xee.sdk.internal.billing

import android.app.Activity
import ai.xee.sdk.XeeError
import ai.xee.sdk.XeePaywallVariant
import ai.xee.sdk.XeePaywallVariantProduct
import ai.xee.sdk.XeeProfile
import ai.xee.sdk.XeePurchaseResult
import ai.xee.sdk.XeeReplacement
import ai.xee.sdk.internal.core.Log
import ai.xee.sdk.internal.core.ProfileManager
import ai.xee.sdk.internal.net.Api
import ai.xee.sdk.internal.net.PurchaseReport
import ai.xee.sdk.internal.store.SdkStorage
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Buying, restoring and reporting. A paid purchase is kept on disk until the server confirms it, and retried at each
 * launch. The SDK never acknowledges, so a purchase the server could not check is refunded by Google after three days
 * rather than kept with no access given.
 */
internal class PurchaseFlow(
    private val api: Api,
    private val billing: BillingGateway,
    private val profiles: ProfileManager,
    private val storage: SdkStorage,
    private val activity: (kind: String, result: String, productId: String?, variationId: String?, error: String?) -> Unit = { _, _, _, _, _ -> },
) {
    suspend fun products(variant: XeePaywallVariant): List<XeePaywallVariantProduct> {
        val refs = variant.products
        val sold = billing.products(refs.map { it.vendorProductId }.distinct())
        return refs.mapNotNull { ref ->
            val store = sold.firstOrNull { it.productId == ref.vendorProductId && (ref.basePlanId == null || it.basePlanId == ref.basePlanId) }
            if (store == null) {
                Log.w("Google Play does not offer ${ref.vendorProductId} ${ref.basePlanId.orEmpty()}. Check the IDs on the product's page and that the product is active.")
                return@mapNotNull null
            }
            XeePaywallVariantProduct(
                vendorProductId = store.productId,
                basePlanId = store.basePlanId,
                paywallId = variant.paywallId,
                variationId = variant.variationId,
                accessLevelId = ref.accessLevelId,
                productType = ref.productType,
                productDetails = store.details,
                offerToken = store.offerToken,
                localizedPrice = store.price,
                priceAmountMicros = store.priceMicros,
                currencyCode = store.currency,
                title = store.title,
                description = store.description,
                isSubscription = store.isSubscription,
                billingPeriod = store.billingPeriod,
                freeTrialPeriod = store.freeTrialPeriod,
            )
        }
    }

    suspend fun purchase(activityHost: Activity?, product: XeePaywallVariantProduct, replacement: XeeReplacement?): XeePurchaseResult {
        val store = StoreProduct(
            product.vendorProductId, product.basePlanId, product.offerToken, product.title, product.description, product.localizedPrice,
            product.priceAmountMicros, product.currencyCode, product.isSubscription, product.billingPeriod, product.freeTrialPeriod, product.productDetails,
        )
        val outcome = try {
            billing.purchase(activityHost, store, profiles.accountToken, replacement)
        } catch (e: XeeError) {
            activity("purchase", "failed", product.vendorProductId, product.variationId, e.message)
            throw e
        }
        return when (outcome) {
            StoreOutcome.Cancelled -> {
                activity("purchase", "cancelled", product.vendorProductId, product.variationId, null)
                XeePurchaseResult.UserCancelled
            }
            StoreOutcome.Pending -> {
                activity("purchase", "pending", product.vendorProductId, product.variationId, null)
                XeePurchaseResult.Pending
            }
            is StoreOutcome.Purchased -> {
                activity("purchase", "success", product.vendorProductId, product.variationId, null)
                val consumable = product.productType == CONSUMABLE
                val (profile, verified) = report(outcome.purchase, product.variationId, consumable)
                XeePurchaseResult.Success(profile, verified)
            }
        }
    }

    /** Reports every purchase on the Google account, so one made on another phone or before this install reaches this person. */
    suspend fun restore(): XeeProfile {
        val purchases = try {
            billing.activePurchases().filter { it.isPurchased }
        } catch (e: XeeError) {
            activity("restore", "failed", null, null, e.message)
            throw e
        }
        var last: XeeProfile? = null
        var failure: XeeError? = null
        for (p in purchases) {
            try {
                last = report(p, null, false, isRestore = true).first
            } catch (e: XeeError) {
                failure = e
            }
        }
        activity("restore", if (failure == null) "success" else "failed", null, null, failure?.message)
        failure?.let { throw it }
        return last ?: profiles.read()
    }

    /** For an app with its own purchase code: the app already bought it, and Xee checks it with Google. */
    suspend fun reportExternal(token: String, productId: String, isSubscription: Boolean, orderId: String?, variationId: String?): XeeProfile =
        report(StorePurchase(token, productId, orderId, true, isSubscription), variationId, false).first

    /** Sends what earlier launches could not, and picks up what the account holds that was never reported. Never throws. */
    suspend fun retryUnverified() {
        val saved = readPending()
        val held = runCatching { billing.activePurchases() }.getOrDefault(emptyList()).filter { it.isPurchased }
        for (p in (saved + held).distinctBy { it.token }) {
            runCatching { report(p, null, false) }.onFailure { Log.v("A purchase waits for the next launch: ${it.message}") }
        }
    }

    /** [isRestore]: the person asked for it, so the server may move the purchase here if the app allows that. */
    private suspend fun report(p: StorePurchase, variationId: String?, consumable: Boolean, isRestore: Boolean = false): Pair<XeeProfile, Boolean> {
        remember(p)
        val id = profiles.settledId()
        val json = api.validatePurchase(PurchaseReport(id, p.token, p.productId, p.isSubscription, p.orderId, variationId, isRestore))
        val answer = profiles.adoptReport(json, id)
        if (answer.verified) {
            forget(p.token)
            if (consumable) {
                runCatching { billing.consume(p.token) }.onFailure { Log.w("Finishing a consumable failed: ${it.message}") }
            }
        } else {
            Log.w("Xee could not check the purchase of ${p.productId} yet. It tries again at the next launch. Check the Google Play setup in App settings.")
        }
        return answer.profile to answer.verified
    }

    private fun remember(p: StorePurchase) {
        val all = readPending().filterNot { it.token == p.token } + p
        writePending(all)
    }

    private fun forget(token: String) = writePending(readPending().filterNot { it.token == token })

    private fun readPending(): List<StorePurchase> = storage.pendingPurchasesJson?.let { json ->
        runCatching {
            JsonParser.parseString(json).asJsonArray.map {
                val o = it.asJsonObject
                StorePurchase(o["token"].asString, o["product"].asString, o["order"]?.takeIf { e -> !e.isJsonNull }?.asString, true, o["subscription"].asBoolean)
            }
        }.getOrNull()
    }.orEmpty()

    private fun writePending(list: List<StorePurchase>) {
        val array = JsonArray()
        list.forEach {
            array.add(JsonObject().apply {
                addProperty("token", it.token)
                addProperty("product", it.productId)
                addProperty("order", it.orderId)
                addProperty("subscription", it.isSubscription)
            })
        }
        storage.pendingPurchasesJson = if (list.isEmpty()) null else array.toString()
    }

    private companion object {
        const val CONSUMABLE = "consumable"
    }
}
