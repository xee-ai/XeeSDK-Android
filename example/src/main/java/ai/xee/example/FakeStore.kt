package ai.xee.example

import android.app.Activity
import ai.xee.sdk.XeeReplacement
import ai.xee.sdk.internal.billing.BillingGateway
import ai.xee.sdk.internal.billing.StoreOutcome
import ai.xee.sdk.internal.billing.StoreProduct
import ai.xee.sdk.internal.billing.StorePurchase

/** Stands in for Google Play on an emulator: every product exists and every purchase succeeds. No money moves. */
class FakeStore : BillingGateway {
    private val bought = mutableListOf<StorePurchase>()

    override suspend fun products(ids: List<String>) = ids.map {
        StoreProduct(it, "monthly", "fake-offer", "Premium", "Fake product", "$9.99", 9_990_000, "USD", true, "P1M", null, null)
    }

    override suspend fun purchase(activity: Activity?, product: StoreProduct, accountToken: String, replacement: XeeReplacement?): StoreOutcome {
        val purchase = StorePurchase("fake-token-$accountToken", product.productId, "GPA.fake-1", true, true)
        bought += purchase
        return StoreOutcome.Purchased(purchase)
    }

    override suspend fun activePurchases() = bought.toList()

    override suspend fun consume(token: String) = Unit
}
