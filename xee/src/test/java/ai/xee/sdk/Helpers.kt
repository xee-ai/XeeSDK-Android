package ai.xee.sdk

import ai.xee.sdk.internal.billing.BillingGateway
import ai.xee.sdk.internal.billing.StoreOutcome
import ai.xee.sdk.internal.billing.StoreProduct
import ai.xee.sdk.internal.billing.StorePurchase
import ai.xee.sdk.internal.core.Core
import ai.xee.sdk.internal.store.KeyValue
import ai.xee.sdk.internal.wire.DeviceMeta
import android.app.Activity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

class MemoryKv : KeyValue {
    val map = HashMap<String, String>()
    override fun get(key: String) = map[key]
    override fun set(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
    override fun clear(prefix: String) {
        map.keys.filter { it.startsWith(prefix) }.forEach(map::remove)
    }
}

class FakeBilling : BillingGateway {
    var next: StoreOutcome = StoreOutcome.Cancelled
    var held = listOf<StorePurchase>()
    var failWith: XeeError? = null
    val consumed = mutableListOf<String>()
    var usedToken: String? = null
    var sold = listOf(store("premium_play", "monthly"))

    override suspend fun products(ids: List<String>) = sold.filter { it.productId in ids }

    override suspend fun purchase(activity: Activity?, product: StoreProduct, accountToken: String, replacement: XeeReplacement?): StoreOutcome {
        failWith?.let { throw it }
        usedToken = accountToken
        return next
    }

    override suspend fun activePurchases(): List<StorePurchase> {
        failWith?.let { throw it }
        return held
    }

    override suspend fun consume(token: String) {
        consumed += token
    }
}

fun store(id: String, plan: String?) = StoreProduct(id, plan, "offer", "Premium", "d", "$9.99", 9_990_000, "USD", plan != null, "P1M", null, null)

fun paid(token: String = "tok1", product: String = "premium_play") = StorePurchase(token, product, "GPA.1", true, true)

const val PROFILE_ID = "11111111-1111-4111-8111-111111111111"

fun profileJson(premium: Boolean, verified: Boolean? = null, id: String = PROFILE_ID, token: String? = null): String {
    val levels = if (premium) """"premium":{"id":"premium","is_active":true,"vendor_product_id":"logical","store":"play_store","will_renew":true}""" else ""
    val meta = verified?.let { ""","meta":{"verified":$it}""" } ?: ""
    val tok = token?.let { ""","store_account_token":"$it"""" } ?: ""
    return """{"data":{"attributes":{"profile_id":"$id"$tok,"paid_access_levels":{$levels},"subscriptions":{}}}$meta}"""
}

/** Answers by path, and keeps what was asked. */
class FakeServer {
    val server = MockWebServer()
    val requests = java.util.Collections.synchronizedList(mutableListOf<RecordedRequest>())
    val bodies = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile var answer: (RecordedRequest) -> MockResponse = { MockResponse().setBody("{}") }

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                bodies += request.body.clone().readUtf8()
                requests += request
                return answer(request)
            }
        }
        server.start()
    }

    val url: String get() = server.url("/").toString().trimEnd('/')

    fun stop() = server.shutdown()
}

internal val META = DeviceMeta("dev", "0.1", "1.0", "7", "Pixel", "en-US", "14", "UTC")

@OptIn(XeeForTesting::class)
internal fun core(url: String, billing: BillingGateway = FakeBilling(), kv: MemoryKv = MemoryKv()): Core = Core(
    config = XeeConfig.Builder("xee_test.key").serverUrl(url).build(),
    kv = kv,
    billing = billing,
    meta = { { META } },
    appVersion = "1.0",
    appBuild = "7",
    deviceLocale = { "en-US" },
    notify = {},
)
