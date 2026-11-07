package ai.xee.sdk

import ai.xee.sdk.internal.billing.StoreOutcome
import ai.xee.sdk.internal.core.Core
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val VALIDATE = "/api/v1/sdk/purchase/play-store/token/validate/"

/** The SDK against a local HTTP server: what it sends, and what it does with each answer. */
class FlowTest {
    private lateinit var fake: FakeServer
    private lateinit var billing: FakeBilling
    private lateinit var kv: MemoryKv
    private lateinit var c: Core

    private val product by lazy {
        XeePaywallVariantProduct("premium_play", "monthly", "main", "v1", "premium", "monthly", null, "offer", "$9.99", 1, "USD", "t", "d", true, "P1M", null)
    }

    private val paywallJson = """{"data":[{"attributes":{"variation_id":"v1","weight":100,"remote_config":{"lang":"en","data":"{\"title\":\"Hi\"}"},
        "products":[{"vendor_product_id":"premium_play","base_plan_id":"monthly"},{"vendor_product_id":"gone","base_plan_id":null}]}}],
        "meta":{"paywall":{"paywall_audience_version_id":"aud"}}}"""

    @Before fun start() {
        fake = FakeServer()
        billing = FakeBilling()
        kv = MemoryKv()
        c = core(fake.url, billing, kv)
        fake.answer = { MockResponse().setBody(profileJson(false)) }
    }

    @After fun stop() {
        Xee.useForTest(null)
        fake.stop()
    }

    private fun valid(verified: Boolean, premium: Boolean = verified) = { r: okhttp3.mockwebserver.RecordedRequest ->
        if (r.path == VALIDATE) MockResponse().setBody(profileJson(premium, verified = verified)) else MockResponse().setBody(profileJson(false))
    }

    @Test fun every_request_says_who_and_what() = runBlocking {
        val deviceChosenId = c.profiles.profileId
        c.profiles.sync()
        val r = fake.requests.single()
        assertEquals("Api-Key xee_test.key", r.getHeader("Authorization"))
        assertEquals("Android", r.getHeader("xee-sdk-platform"))
        assertEquals("play_store", r.getHeader("xee-sdk-store"))
        assertEquals("7", r.getHeader("xee-app-build"))
        assertEquals("/api/v1/sdk/analytics/profiles/$deviceChosenId/", r.path)
    }

    @Test fun identify_moves_the_device_to_the_profile_the_server_names_and_keeps_its_token() = runBlocking {
        val other = "22222222-2222-4222-8222-222222222222"
        fake.answer = { MockResponse().setBody(profileJson(false, id = other, token = "server-token")) }
        c.profiles.sync("customer-1")
        assertEquals(other, c.profiles.profileId)
        assertEquals("server-token", c.profiles.accountToken)
        assertEquals("customer-1", c.storage.customerUserId)
    }

    @Test fun logout_makes_a_new_person() = runBlocking {
        val before = c.profiles.profileId
        val token = c.profiles.accountToken
        fake.answer = { MockResponse().setBody(profileJson(false, id = "33333333-3333-4333-8333-333333333333")) }
        c.storage.customerUserId = "c"
        c.profiles.logout()
        assertNotEquals(before, c.profiles.profileId)
        assertNotEquals(token, c.profiles.accountToken)
        assertNull(c.storage.customerUserId)
    }

    @Test fun with_no_server_the_saved_profile_answers() = runBlocking {
        c.profiles.sync()
        fake.answer = { MockResponse().setResponseCode(503) }
        assertEquals(PROFILE_ID, c.profiles.read().profileId)
    }

    @Test fun with_no_server_and_nothing_saved_it_says_so() {
        fake.answer = { MockResponse().setResponseCode(503) }
        val e = assertThrows(XeeError::class.java) { runBlocking { c.profiles.read() } }
        assertEquals(XeeError.Code.SERVER, e.code)
    }

    @Test fun a_refused_key_says_where_to_get_it() {
        fake.answer = { MockResponse().setResponseCode(401) }
        val e = assertThrows(XeeError::class.java) { runBlocking { c.profiles.sync() } }
        assertTrue(e.message!!.contains("App settings"))
    }

    @Test fun paywalls_are_read_under_the_android_path_saved_and_offered_offline() = runBlocking {
        fake.answer = { MockResponse().setBody(paywallJson) }
        val v = c.paywalls.load("main", "en", null)
        assertEquals("Hi", v.config.string("title", ""))
        val r = fake.requests.single()
        assertTrue(r.path!!, r.path!!.startsWith("/api/v1/sdk/in-apps/xee_test/play/paywall/variations/main/"))
        assertEquals("en", r.getHeader("xee-paywall-locale"))
        fake.answer = { MockResponse().setResponseCode(500) }
        assertEquals("v1", c.paywalls.load("main", "en", null).variationId)
    }

    @Test fun the_fallback_file_serves_a_first_launch_with_no_connection() = runBlocking {
        fake.answer = { MockResponse().setResponseCode(500) }
        assertThrows(XeeError::class.java) { runBlocking { c.paywalls.load("main", "en", null) } }
        c.storage.fallbackJson = """{"data":{"main":{"data":[{"variation_id":"f1","weight":100,"remote_config":{"lang":"en","data":"{}"},"products":[]}],"meta":{"paywall":{"paywall_audience_version_id":"a"}}}}}"""
        assertEquals("f1", c.paywalls.load("main", "en", null).variationId)
    }

    @Test fun a_product_google_does_not_offer_is_left_out() = runBlocking {
        fake.answer = { MockResponse().setBody(paywallJson) }
        val v = c.paywalls.load("main", "en", null)
        val products = c.purchases.products(v)
        assertEquals(listOf("premium_play"), products.map { it.vendorProductId })
        assertEquals("$9.99", products[0].localizedPrice)
    }

    @Test fun a_purchase_carries_the_token_and_reports_to_the_server() = runBlocking {
        billing.next = StoreOutcome.Purchased(paid())
        fake.answer = valid(true)
        val result = c.purchases.purchase(null, product, null) as XeePurchaseResult.Success
        assertTrue(result.verified)
        assertTrue(result.profile.accessLevels.getValue("premium").isActive)
        assertEquals(c.profiles.accountToken, billing.usedToken)
        val i = fake.requests.indexOfFirst { it.path == VALIDATE }
        val attrs = JsonParser.parseString(fake.bodies[i]).asJsonObject.getAsJsonObject("data").getAsJsonObject("attributes")
        assertEquals("tok1", attrs["purchase_token"].asString)
        assertEquals("premium_play", attrs["product_id"].asString)
        assertEquals("v1", attrs["variation_id"].asString)
        assertEquals("GPA.1", attrs["order_id"].asString)
        assertNull(c.storage.pendingPurchasesJson)
    }

    @Test fun cancelled_and_pending_report_nothing() = runBlocking {
        billing.next = StoreOutcome.Cancelled
        assertEquals(XeePurchaseResult.UserCancelled, c.purchases.purchase(null, product, null))
        billing.next = StoreOutcome.Pending
        assertEquals(XeePurchaseResult.Pending, c.purchases.purchase(null, product, null))
        assertFalse(fake.requests.any { it.path == VALIDATE })
    }

    @Test fun an_unverified_purchase_is_kept_and_goes_at_the_next_launch() = runBlocking {
        billing.next = StoreOutcome.Purchased(paid())
        fake.answer = valid(false)
        val result = c.purchases.purchase(null, product, null) as XeePurchaseResult.Success
        assertFalse(result.verified)
        assertTrue(c.storage.pendingPurchasesJson!!.contains("tok1"))

        val again = core(fake.url, FakeBilling(), kv)
        fake.answer = valid(true)
        again.purchases.retryUnverified()
        assertNull(again.storage.pendingPurchasesJson)
        assertTrue(again.profiles.saved()!!.accessLevels.getValue("premium").isActive)
    }

    @Test fun a_server_failure_after_paying_keeps_the_purchase_too() {
        billing.next = StoreOutcome.Purchased(paid())
        fake.answer = { MockResponse().setResponseCode(503) }
        assertThrows(XeeError::class.java) { runBlocking { c.purchases.purchase(null, product, null) } }
        assertTrue(c.storage.pendingPurchasesJson!!.contains("tok1"))
    }

    @Test fun a_purchase_held_by_the_account_but_never_reported_is_found_at_launch() = runBlocking {
        billing.held = listOf(paid("old-token"))
        fake.answer = valid(true)
        c.purchases.retryUnverified()
        assertTrue(fake.bodies.any { it.contains("old-token") })
    }

    @Test fun a_waiting_purchase_is_not_reported() = runBlocking {
        billing.held = listOf(paid("waiting").copy(isPurchased = false))
        c.purchases.retryUnverified()
        assertFalse(fake.bodies.any { it.contains("waiting") })
    }

    @Test fun a_consumable_is_consumed_only_once_the_server_confirms() = runBlocking {
        val coins = XeePaywallVariantProduct("coins", null, "main", "v1", "premium", "consumable", null, null, "$1", 1, "USD", "t", "d", false, null, null)
        billing.next = StoreOutcome.Purchased(paid("c1", "coins"))
        fake.answer = valid(false)
        c.purchases.purchase(null, coins, null)
        assertTrue(billing.consumed.isEmpty())
        fake.answer = valid(true)
        c.purchases.purchase(null, coins, null)
        assertEquals(listOf("c1"), billing.consumed)
    }

    @Test fun restore_reports_every_paid_purchase_and_returns_the_profile() = runBlocking {
        billing.held = listOf(paid("a"), paid("b"), paid("w").copy(isPurchased = false))
        fake.answer = valid(true)
        assertTrue(c.purchases.restore().accessLevels.getValue("premium").isActive)
        assertEquals(2, fake.requests.count { it.path == VALIDATE })
    }

    @Test fun restore_with_nothing_held_reads_the_profile() = runBlocking {
        assertEquals(PROFILE_ID, c.purchases.restore().profileId)
    }

    @Test fun a_billing_failure_reaches_the_caller() {
        billing.failWith = XeeError(XeeError.Code.BILLING_UNAVAILABLE, "no store")
        val e = assertThrows(XeeError::class.java) { runBlocking { c.purchases.purchase(null, product, null) } }
        assertEquals(XeeError.Code.BILLING_UNAVAILABLE, e.code)
    }

    @Test fun events_stay_queued_until_the_server_takes_them() = runBlocking {
        fake.answer = { MockResponse().setResponseCode(503) }
        c.events.add("xee_track", JsonParser.parseString("""{"track_name":"a_b"}""").asJsonObject)
        waitFor { c.storage.eventsJson != null }
        c.events.flush()
        assertTrue(c.storage.eventsJson!!.contains("a_b"))

        fake.answer = { MockResponse().setBody("{}") }
        c.events.flush()
        assertEquals("[]", c.storage.eventsJson)
        val sent = JsonParser.parseString(fake.bodies.last()).asJsonObject.getAsJsonObject("data")
        assertEquals("sdk_background_event", sent["type"].asString)
        val event = sent.getAsJsonObject("attributes").getAsJsonArray("events")[0].asJsonObject
        assertEquals("xee_track", event["event_name"].asString)
        assertEquals(c.profiles.profileId, event["profile_id"].asString)
        assertEquals("Android", event["platform"].asString)
        assertTrue(event["created_at"].asString.endsWith("Z"))
    }

    @Test fun get_view_never_throws_and_gives_the_defaults() = runBlocking {
        Xee.useForTest(c)
        fake.answer = { MockResponse().setResponseCode(500) }
        val v = Xee.getView("onboarding")
        assertNull(v.variationId)
        assertEquals("Hi", v.config.string("title", "Hi"))
        fake.requests.clear()
        Xee.logShowView(v)
        Thread.sleep(100)
        assertNull(kv.map["events"])
    }

    @Test fun get_view_before_activate_gives_the_defaults() = runBlocking {
        Xee.useForTest(null)
        assertEquals("d", Xee.getView("x").config.string("k", "d"))
        assertThrows(XeeError::class.java) { runBlocking { Xee.getProfile() } }
        Xee.track("not_sent")
    }

    @Test fun opting_out_stops_tracking_and_drops_the_queue() = runBlocking {
        Xee.useForTest(c)
        Xee.track("first_event")
        waitFor { kv.map["events"]?.contains("first_event") == true }
        Xee.optOutTracking()
        waitFor { kv.map["events"]?.contains("first_event") == false }
        Xee.track("second_event")
        Thread.sleep(100)
        assertFalse(kv.map["events"].orEmpty().contains("second_event"))
        Xee.optInTracking()
        Xee.track("third_event")
        waitFor { kv.map["events"]?.contains("third_event") == true }
    }

    private fun waitFor(check: () -> Boolean) {
        repeat(100) {
            if (check()) return
            Thread.sleep(20)
        }
        throw AssertionError("it did not happen in time")
    }
}
