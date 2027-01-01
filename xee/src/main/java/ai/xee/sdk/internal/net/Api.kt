package ai.xee.sdk.internal.net

import ai.xee.sdk.XeeError
import ai.xee.sdk.internal.wire.envelope
import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** Every request the SDK makes. Paths match `server/src/http/billing.rs`. */
internal class Api(private val http: Http, private val keyPrefix: String) {
    suspend fun saveProfile(profileId: String, body: String): String =
        checked(http.post("/sdk/analytics/profiles/$profileId/", body, profileHeader(profileId)), "the profile")

    suspend fun readProfile(profileId: String): String =
        checked(http.get("/sdk/analytics/profiles/$profileId/", profileHeader(profileId), quickRead = true), "the profile")

    suspend fun paywall(paywallId: String, hash: String, profileId: String, locale: String, timeoutMs: Int?): String {
        val headers = profileHeader(profileId) + ("xee-paywall-locale" to locale)
        return checked(http.get("/sdk/in-apps/$keyPrefix/play/paywall/variations/$paywallId/$hash/", headers, timeoutMs = timeoutMs), "the paywall $paywallId")
    }

    suspend fun validatePurchase(report: PurchaseReport): String {
        val attrs = JsonObject().apply {
            addProperty("profile_id", report.profileId)
            addProperty("purchase_token", report.token)
            addProperty("product_id", report.productId)
            addProperty("is_subscription", report.isSubscription)
            addProperty("is_restore", report.isRestore)
            report.orderId?.let { addProperty("order_id", it) }
            report.variationId?.let { addProperty("variation_id", it) }
        }
        val body = envelope("play_purchase_validation", null, attrs)
        return checked(http.post("/sdk/purchase/play-store/token/validate/", body, profileHeader(report.profileId)), "the purchase")
    }

    suspend fun sendEvents(profileId: String, events: JsonArray) {
        val attrs = JsonObject().apply { add("events", events) }
        checked(http.post("/sdk/events/", envelope("sdk_background_event", null, attrs), profileHeader(profileId)), "the events")
    }

    suspend fun setAttribution(profileId: String, source: String, attribution: JsonObject) {
        val body = JsonObject().apply {
            addProperty("source", source)
            add("attribution_json", attribution)
            addProperty("profile_id", profileId)
        }
        checked(http.post("/sdk/attribution/profile/set/data/", body.toString(), profileHeader(profileId)), "the attribution")
    }

    suspend fun registerInstall(profileId: String, info: JsonObject) {
        checked(http.post("/attribution/install", info.toString(), profileHeader(profileId)), "the install")
    }

    private fun profileHeader(profileId: String) = mapOf("xee-sdk-profile-id" to profileId)

    private fun checked(answer: HttpAnswer, what: String): String = when (answer.status) {
        in 200..299 -> answer.body
        401 -> throw XeeError(XeeError.Code.SERVER, "The Xee server refused the SDK key. Copy it again from App settings in the dashboard.")
        404 -> throw XeeError(XeeError.Code.NOT_FOUND, "The Xee server does not know $what.")
        else -> throw XeeError(XeeError.Code.SERVER, "The Xee server could not answer about $what (${answer.status}). Try again.")
    }
}

internal data class PurchaseReport(
    val profileId: String,
    val token: String,
    val productId: String,
    val isSubscription: Boolean,
    val orderId: String?,
    val variationId: String?,
    val isRestore: Boolean = false,
)
