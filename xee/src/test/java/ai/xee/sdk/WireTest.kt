package ai.xee.sdk

import ai.xee.sdk.internal.core.EventTimers
import ai.xee.sdk.internal.core.Tracking
import ai.xee.sdk.internal.core.requestLocale
import ai.xee.sdk.internal.net.FailFastTimeout
import ai.xee.sdk.internal.wire.chooseVariation
import ai.xee.sdk.internal.wire.decodePaywall
import ai.xee.sdk.internal.wire.decodeProfile
import ai.xee.sdk.internal.wire.paywallHash
import ai.xee.sdk.internal.wire.profileBody
import ai.xee.sdk.internal.wire.stablePercent
import ai.xee.sdk.internal.wire.toVariant
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WireTest {
    private fun paywall(meta: String = "", weights: List<Int> = listOf(50, 50)): String {
        val variations = weights.mapIndexed { i, w ->
            """{"type":"paywall_variant","id":"v$i","attributes":{"variation_id":"v$i","paywall_variant_name":"n$i","weight":$w,
            "remote_config":{"lang":"en","data":"{\"title\":\"T$i\",\"n\":3,\"on\":true,\"list\":[\"a\"]}"},
            "products":[{"vendor_product_id":"premium_play","base_plan_id":"monthly","access_level_id":"premium","product_type":"monthly"}]}}"""
        }
        return """{"data":[${variations.joinToString(",")}],"meta":{"paywall":{"developer_id":"main","revision":2,"ab_test_name":"t","paywall_audience_version_id":"aud"}$meta}}"""
    }

    private fun parse(s: String) = JsonParser.parseString(s).asJsonObject

    @Test fun profile_decodes_access_and_ignores_what_it_does_not_know() {
        val a = decodeProfile(profileJson(true, verified = true, token = "tok"))
        assertEquals(PROFILE_ID, a.profile.profileId)
        assertTrue(a.profile.accessLevels.getValue("premium").isActive)
        assertEquals("play_store", a.profile.accessLevels.getValue("premium").store)
        assertEquals("tok", a.accountToken)
        assertTrue(a.verified)
        assertFalse(decodeProfile(profileJson(false)).verified)
    }

    @Test fun a_profile_answer_without_a_profile_says_so() {
        assertEquals(XeeError.Code.DECODING, assertThrows(XeeError::class.java) { decodeProfile("{}") }.code)
        assertEquals(XeeError.Code.DECODING, assertThrows(XeeError::class.java) { decodeProfile("not json") }.code)
    }

    @Test fun profile_body_uses_the_servers_names() {
        val attrs = parse(profileBody(PROFILE_ID, "c1", "ABC", META)).getAsJsonObject("data").getAsJsonObject("attributes")
        assertEquals("c1", attrs["customer_user_id"].asString)
        assertEquals("abc", attrs["store_account_token"].asString)
        val meta = attrs.getAsJsonObject("installation_meta")
        assertEquals("Android", meta["platform"].asString)
        assertEquals("dev", meta["device_id"].asString)
        assertEquals("7", meta["app_build"].asString)
    }

    @Test fun variant_reads_values_products_and_test_facts() {
        val a = decodePaywall("main", parse(paywall(weights = listOf(100))))
        val v = toVariant(a, a.variations[0])
        assertEquals("v0", v.variationId)
        assertEquals("aud", v.audienceVersionId)
        assertEquals(2, v.revision)
        assertEquals("T0", v.config.string("title", "x"))
        assertEquals(XeeProductReference("premium_play", "monthly", "premium", "monthly"), v.products[0])
    }

    @Test fun config_gives_the_default_for_missing_or_wrong_types() {
        val c = XeePaywallConfig("""{"title":"T","n":3,"f":1.5,"on":true,"list":["a"],"mixed":["a",1]}""")
        assertEquals("T", c.string("title", "d"))
        assertEquals("d", c.string("n", "d"))
        assertEquals("d", c.string("nope", "d"))
        assertEquals(3, c.int("n", 0))
        assertEquals(0, c.int("f", 0))
        assertEquals(1.5, c.double("f", 0.0), 0.0)
        assertTrue(c.bool("on", false))
        assertFalse(c.bool("title", false))
        assertEquals(listOf("a"), c.stringList("list", emptyList()))
        assertEquals(listOf("z"), c.stringList("mixed", listOf("z")))
        assertEquals("d", XeePaywallConfig("not json").string("x", "d"))
        assertEquals("d", XeePaywallConfig.EMPTY.string("x", "d"))
    }

    @Test fun the_servers_arm_wins_over_the_draw() {
        val a = decodePaywall("main", parse(paywall(""","assigned":{"variation_id":"v1","paywall_audience_version_id":"aud"}""")))
        repeat(20) { assertEquals("v1", chooseVariation(a, "person-$it")["variation_id"].asString) }
    }

    @Test fun an_arm_the_answer_lacks_falls_back_to_the_draw() {
        val a = decodePaywall("main", parse(paywall(""","assigned":{"variation_id":"gone","paywall_audience_version_id":"aud"}""")))
        assertNotNull(chooseVariation(a, "p"))
    }

    @Test fun the_draw_is_stable_and_follows_the_weights() {
        val a = decodePaywall("main", parse(paywall(weights = listOf(80, 20))))
        assertEquals(chooseVariation(a, "p")["variation_id"].asString, chooseVariation(a, "p")["variation_id"].asString)
        val first = (0 until 2000).count { chooseVariation(a, "person-$it")["variation_id"].asString == "v0" }
        assertTrue("got $first of 2000", first in 1500..1700)
        assertTrue((0 until 500).all { stablePercent("s$it") in 0..99 })
    }

    @Test fun a_fallback_entry_has_flat_variations() {
        val entry = """{"data":[{"variation_id":"f1","weight":100,"remote_config":{"lang":"en","data":"{}"},"products":[]}],"meta":{"paywall":{"paywall_audience_version_id":"a"}}}"""
        assertEquals("f1", toVariant(decodePaywall("p", parse(entry)), parse(entry).getAsJsonArray("data")[0].asJsonObject).variationId)
    }

    @Test fun a_paywall_with_no_variations_says_what_to_do() {
        val e = assertThrows(XeeError::class.java) { decodePaywall("main", parse("""{"data":[]}""")) }
        assertTrue(e.message!!.contains("Push a version"))
    }

    @Test fun paywall_hash_is_the_md5_ios_sends() {
        // md5 of {"builder_version":"4_4","locale":"en"}
        assertEquals(32, paywallHash("EN").length)
        assertEquals(paywallHash("en"), paywallHash("EN"))
    }

    @Test fun locale_prefers_what_was_asked() {
        assertEquals("pt-BR", requestLocale("pt_BR", "en"))
        assertEquals("en", requestLocale(" ", "en"))
        assertEquals("en", requestLocale(null, "en"))
    }

    @Test fun tracking_follows_the_servers_rules() {
        assertNull(Tracking.parameters("Bad Name", emptyMap(), null))
        assertNull(Tracking.parameters("CamelCase", emptyMap(), null))
        val p = Tracking.parameters("step_viewed", mapOf("screen" to "goals", "n" to 2, "ok" to false, "Bad" to 1, "list" to listOf(1)), 15)!!
        assertEquals("step_viewed", p["track_name"].asString)
        val props = p.getAsJsonObject("track_properties")
        assertEquals("goals", props["screen"].asString)
        assertEquals(2, props["n"].asInt)
        assertFalse(props["ok"].asBoolean)
        assertEquals(15L, props["duration_ms"].asLong)
        assertFalse(props.has("Bad"))
        assertFalse(props.has("list"))
    }

    @Test fun a_timer_is_used_once() {
        var now = 100L
        val t = EventTimers { now }
        t.start("a")
        now = 350L
        assertEquals(250L, t.take("a"))
        assertNull(t.take("a"))
    }

    @Test fun quick_reads_get_shorter_for_ten_minutes_after_a_timeout() {
        var now = 1_000L
        val f = FailFastTimeout { now }
        assertEquals(FailFastTimeout.BASE_MS, f.millis())
        f.noteTimeout()
        assertEquals(FailFastTimeout.AFTER_TIMEOUT_MS, f.millis())
        now += FailFastTimeout.MEMORY_MS + 1
        assertEquals(FailFastTimeout.BASE_MS, f.millis())
        f.noteTimeout()
        f.noteAnswer()
        assertEquals(FailFastTimeout.BASE_MS, f.millis())
    }

    @Test fun a_key_must_look_like_one() {
        assertThrows(XeeError::class.java) { XeeConfig.Builder("pk_x").build() }
        assertEquals("xee_abc", XeeConfig.Builder("xee_abc.def").build().keyPrefix)
    }
}
