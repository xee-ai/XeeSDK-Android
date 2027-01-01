package ai.xee.sdk

import ai.xee.sdk.internal.billing.pickOffer
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

private const val ANONYMOUS = "22222222-2222-4222-8222-222222222222"
private const val CUSTOMER = "33333333-3333-4333-8333-333333333333"

/** Restoring, and a purchase report that overlaps `identify`. */
class RestoreTest {
    private val fake = FakeServer()
    private val billing = FakeBilling().apply { held = listOf(paid()) }
    private val c = core(fake.url, billing)

    @After fun stop() = fake.stop()

    /** The server knows two profiles, and is slow to answer the given kind of request. */
    private fun serve(slowReport: Long = 0, slowIdentify: Long = 0) {
        fake.answer = { r ->
            when {
                r.path!!.endsWith("token/validate/") -> {
                    val asked = r.body.clone().readUtf8()
                    val id = if (CUSTOMER in asked) CUSTOMER else ANONYMOUS
                    MockResponse().setBody(profileJson(false, verified = true, id = id)).setBodyDelay(slowReport, TimeUnit.MILLISECONDS)
                }
                "customer-1" in r.body.clone().readUtf8() ->
                    MockResponse().setBody(profileJson(true, id = CUSTOMER)).setBodyDelay(slowIdentify, TimeUnit.MILLISECONDS)
                else -> MockResponse().setBody(profileJson(false, id = ANONYMOUS))
            }
        }
    }

    private fun reports() = fake.requests.indices.filter { fake.requests[it].path!!.endsWith("token/validate/") }
        .map { JsonParser.parseString(fake.bodies[it]).asJsonObject["data"].asJsonObject["attributes"].asJsonObject }

    @Test fun a_report_that_answers_after_identify_does_not_move_the_device_back() = runBlocking {
        serve(slowReport = 800)
        c.profiles.sync()
        val retry = async(Dispatchers.IO) { c.purchases.retryUnverified() }
        delay(200)
        c.profiles.sync("customer-1")
        retry.await()
        assertEquals(CUSTOMER, c.profiles.profileId)
    }

    @Test fun a_report_waits_for_an_identify_in_flight() = runBlocking {
        serve(slowIdentify = 500)
        c.profiles.sync()
        val identify = async(Dispatchers.IO) { c.profiles.sync("customer-1") }
        delay(100)
        c.purchases.retryUnverified()
        identify.await()
        assertEquals(CUSTOMER, reports().single()["profile_id"].asString)
    }

    @Test fun only_a_restore_says_it_is_one() = runBlocking {
        serve()
        c.purchases.retryUnverified()
        c.purchases.restore()
        assertEquals(listOf(false, true), reports().map { it["is_restore"].asBoolean })
    }

    @Test fun a_free_trial_is_sold_before_the_plain_plan() {
        val plain = "plain" to false
        val trial = "trial" to true
        assertEquals(trial, pickOffer(listOf(plain, trial)) { it.second })
        assertEquals(plain, pickOffer(listOf(plain, "intro" to false)) { it.second })
    }
}
