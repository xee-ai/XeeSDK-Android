package ai.xee.sdk.internal.wire

import ai.xee.sdk.XeeError
import ai.xee.sdk.XeeProfile
import ai.xee.sdk.XeeProfileParameters
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal fun JsonObject.str(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString
internal fun JsonObject.bool(key: String): Boolean = get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
internal fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject

internal fun parseObject(json: String, what: String): JsonObject = try {
    JsonParser.parseString(json).asJsonObject
} catch (e: RuntimeException) {
    throw XeeError(XeeError.Code.DECODING, "The Xee server's answer about $what could not be read. Update the SDK if this keeps happening.", e)
}

/** What the server says about a profile: `data.attributes`, and the token it keeps for the profile. */
internal data class ProfileAnswer(val profile: XeeProfile, val accountToken: String?, val verified: Boolean)

internal fun decodeProfile(json: String): ProfileAnswer {
    val root = parseObject(json, "the profile")
    val attrs = root.obj("data")?.obj("attributes")
        ?: throw XeeError(XeeError.Code.DECODING, "The Xee server's answer has no profile in it.")
    val profileId = attrs.str("profile_id")
        ?: throw XeeError(XeeError.Code.DECODING, "The Xee server's answer has no profile ID in it.")
    val levels = attrs.obj("paid_access_levels")?.entrySet().orEmpty().mapNotNull { (key, value) ->
        value.takeIf { it.isJsonObject }?.asJsonObject?.let { key to accessLevel(key, it) }
    }.toMap()
    val subscriptions = attrs.obj("subscriptions")?.entrySet().orEmpty().mapNotNull { (key, value) ->
        value.takeIf { it.isJsonObject }?.asJsonObject?.let { key to subscription(it) }
    }.toMap()
    return ProfileAnswer(
        XeeProfile(profileId, attrs.str("customer_user_id"), levels, subscriptions),
        attrs.str("store_account_token"),
        root.obj("meta")?.bool("verified") ?: false,
    )
}

private fun accessLevel(key: String, o: JsonObject) = XeeProfile.AccessLevel(
    id = o.str("id") ?: key,
    isActive = o.bool("is_active"),
    vendorProductId = o.str("vendor_product_id").orEmpty(),
    store = o.str("store").orEmpty(),
    isLifetime = o.bool("is_lifetime"),
    willRenew = o.bool("will_renew"),
    isInGracePeriod = o.bool("is_in_grace_period"),
    isRefund = o.bool("is_refund"),
    expiresAt = o.str("expires_at"),
    billingIssueDetectedAt = o.str("billing_issue_detected_at"),
)

private fun subscription(o: JsonObject) = XeeProfile.Subscription(
    store = o.str("store").orEmpty(),
    vendorProductId = o.str("vendor_product_id").orEmpty(),
    isActive = o.bool("is_active"),
    isLifetime = o.bool("is_lifetime"),
    willRenew = o.bool("will_renew"),
    isInGracePeriod = o.bool("is_in_grace_period"),
    isSandbox = o.bool("is_sandbox"),
    isRefund = o.bool("is_refund"),
    expiresAt = o.str("expires_at"),
)

/** The device's facts, under the names the server keeps (`device_facts`). */
internal data class DeviceMeta(
    val deviceId: String,
    val sdkVersion: String,
    val appVersion: String?,
    val appBuild: String?,
    val device: String,
    val locale: String,
    val os: String,
    val timezone: String,
    val appSetId: String? = null,
    val advertisingId: String? = null,
) {
    fun toJson() = JsonObject().apply {
        addProperty("device_id", deviceId)
        addProperty("sdk_version", sdkVersion)
        addProperty("app_version", appVersion)
        addProperty("app_build", appBuild)
        addProperty("device", device)
        addProperty("locale", locale)
        addProperty("os", os)
        addProperty("platform", "Android")
        addProperty("timezone", timezone)
        appSetId?.let { addProperty("app_set_id", it) }
        advertisingId?.let { addProperty("advertising_id", it) }
    }
}

internal fun profileBody(
    profileId: String,
    customerUserId: String?,
    accountToken: String?,
    meta: DeviceMeta?,
    parameters: XeeProfileParameters? = null,
): String {
    val attrs = JsonObject()
    customerUserId?.let { attrs.addProperty("customer_user_id", it) }
    accountToken?.let { attrs.addProperty("store_account_token", it.lowercase()) }
    meta?.let { attrs.add("installation_meta", it.toJson()) }
    parameters?.let {
        it.email?.let { v -> attrs.addProperty("email", v) }
        it.phoneNumber?.let { v -> attrs.addProperty("phone_number", v) }
        it.firstName?.let { v -> attrs.addProperty("first_name", v) }
        it.lastName?.let { v -> attrs.addProperty("last_name", v) }
        it.gender?.let { v -> attrs.addProperty("gender", v) }
        it.birthday?.let { v -> attrs.addProperty("birthday", v) }
    }
    return envelope("analytics_profile", profileId, attrs)
}

internal fun envelope(type: String, id: String?, attributes: JsonObject): String {
    val data = JsonObject()
    data.addProperty("type", type)
    if (id != null) data.addProperty("id", id) else data.add("id", JsonNull.INSTANCE)
    data.add("attributes", attributes)
    return JsonObject().apply { add("data", data) }.toString()
}
