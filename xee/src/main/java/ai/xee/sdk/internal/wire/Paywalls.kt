package ai.xee.sdk.internal.wire

import ai.xee.sdk.XeeError
import ai.xee.sdk.XeePaywallConfig
import ai.xee.sdk.XeePaywallVariant
import ai.xee.sdk.XeeProductReference
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.security.MessageDigest

/** A paywall's answer: its variations, and the arm the server chose for this person, if it did. */
internal class PaywallAnswer(
    val paywallId: String,
    val audienceVersionId: String,
    val abTestName: String?,
    val revision: Int,
    val variations: List<JsonObject>,
    val assignedVariationId: String?,
)

/** Reads an answer or a fallback file's entry. A variation is `{attributes: {...}}` from the server, and flat in a fallback. */
internal fun decodePaywall(paywallId: String, root: JsonObject): PaywallAnswer {
    val variations = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull(::variationOf).orEmpty()
    if (variations.isEmpty()) throw XeeError(XeeError.Code.NOT_FOUND, "The paywall $paywallId has no variations. Push a version of it first.")
    val meta = root.obj("meta")
    val paywall = meta?.obj("paywall")
    return PaywallAnswer(
        paywallId = paywallId,
        audienceVersionId = paywall?.str("paywall_audience_version_id").orEmpty(),
        abTestName = paywall?.str("ab_test_name"),
        revision = paywall?.get("revision")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0,
        variations = variations,
        assignedVariationId = meta?.obj("assigned")?.str("variation_id"),
    )
}

private fun variationOf(e: JsonElement): JsonObject? {
    val o = e.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    return o.obj("attributes") ?: o
}

/**
 * The variation this person sees: the server's arm when it chose one, else a draw by weight that always gives one person
 * the same variation of one audience version.
 */
internal fun chooseVariation(answer: PaywallAnswer, profileId: String): JsonObject {
    answer.assignedVariationId?.let { id ->
        answer.variations.firstOrNull { it.str("variation_id") == id }?.let { return it }
    }
    val percent = stablePercent("${answer.audienceVersionId}-$profileId")
    var sum = 0
    for (v in answer.variations) {
        sum += v.get("weight")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
        if (percent < sum) return v
    }
    return answer.variations.last()
}

internal fun stablePercent(seed: String): Int {
    val hash = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
    var value = 0L
    for (i in 0 until 7) value = (value shl 8) or (hash[i].toLong() and 0xff)
    return (value % 100).toInt()
}

internal fun toVariant(answer: PaywallAnswer, v: JsonObject): XeePaywallVariant {
    val remote = v.obj("remote_config")
    val products = v.get("products")?.takeIf { it.isJsonArray }?.asJsonArray.orEmpty().mapNotNull { p ->
        p.takeIf { it.isJsonObject }?.asJsonObject?.let {
            val id = it.str("vendor_product_id") ?: return@let null
            XeeProductReference(id, it.str("base_plan_id"), it.str("access_level_id"), it.str("product_type"))
        }
    }
    return XeePaywallVariant(
        paywallId = answer.paywallId,
        variationId = v.str("variation_id").orEmpty(),
        name = v.str("paywall_variant_name"),
        locale = remote?.str("lang"),
        abTestName = answer.abTestName,
        revision = answer.revision,
        audienceVersionId = answer.audienceVersionId,
        config = XeePaywallConfig(remote?.str("data")),
        products = products,
    )
}

private fun com.google.gson.JsonArray?.orEmpty(): List<JsonElement> = this?.toList() ?: emptyList()

/** The hash in a paywall's path. The server ignores it; it keeps the path the iOS SDK uses. */
internal fun paywallHash(locale: String): String {
    val text = "{\"builder_version\":\"$BUILDER_VERSION\",\"locale\":\"${locale.lowercase()}\"}"
    return MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

private const val BUILDER_VERSION = "4_4"
