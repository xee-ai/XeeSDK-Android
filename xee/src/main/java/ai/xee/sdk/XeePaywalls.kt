package ai.xee.sdk

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** A paywall's or view's values, read with the default your code already has. A missing key or one of another type gives the default. */
class XeePaywallConfig internal constructor(private val values: JsonObject?) {
    internal constructor(json: String?) : this(parse(json))

    fun string(key: String, default: String): String =
        primitive(key)?.takeIf { it.isString }?.asString ?: default

    fun int(key: String, default: Int): Int =
        primitive(key)?.takeIf { it.isNumber }?.asDouble?.takeIf { it == Math.floor(it) && !it.isInfinite() }?.toInt() ?: default

    fun double(key: String, default: Double): Double =
        primitive(key)?.takeIf { it.isNumber }?.asDouble ?: default

    fun bool(key: String, default: Boolean): Boolean =
        primitive(key)?.takeIf { it.isBoolean }?.asBoolean ?: default

    fun stringList(key: String, default: List<String>): List<String> {
        val list = values?.get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: return default
        val strings = list.map { e -> e.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString ?: return default }
        return strings
    }

    private fun primitive(key: String) = values?.get(key)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive

    internal companion object {
        val EMPTY = XeePaywallConfig(null as JsonObject?)

        private fun parse(json: String?): JsonObject? = try {
            json?.let { JsonParser.parseString(it).takeIf { e -> e.isJsonObject }?.asJsonObject }
        } catch (_: RuntimeException) {
            null
        }
    }
}

/** A product as the paywall names it. Its price and offers come from [Xee.getPaywallVariantProducts]. */
data class XeeProductReference(
    val vendorProductId: String,
    val basePlanId: String?,
    val accessLevelId: String?,
    val productType: String?,
)

/** The variation of a paywall this person gets. */
class XeePaywallVariant internal constructor(
    val paywallId: String,
    val variationId: String,
    val name: String?,
    val locale: String?,
    val abTestName: String?,
    val revision: Int,
    val audienceVersionId: String,
    val config: XeePaywallConfig,
    val products: List<XeeProductReference>,
)

/** A view (a screen or flow without products, such as onboarding): its values for this person. */
class XeeView internal constructor(
    val id: String,
    /** `null` when the view could not load: [config] then gives your code's defaults, and the person is not counted in a test. */
    val variationId: String?,
    val config: XeePaywallConfig,
)

/** Where a fallback file is. */
sealed class XeeFallbackFile {
    /** A file in the app's `assets` folder. */
    data class Asset(val path: String) : XeeFallbackFile()

    /** A file in `res/raw`. */
    data class RawResource(val id: Int) : XeeFallbackFile()

    data class File(val file: java.io.File) : XeeFallbackFile()
}
