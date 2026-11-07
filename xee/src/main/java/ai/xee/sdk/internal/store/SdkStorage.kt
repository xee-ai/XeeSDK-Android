package ai.xee.sdk.internal.store

import java.util.UUID

/** Who this device's person is, between launches. A logout makes a new person. */
internal class SdkStorage(private val kv: KeyValue) {
    val deviceId: String
        get() = kv.get(DEVICE) ?: UUID.randomUUID().toString().also { kv.set(DEVICE, it) }

    var profileId: String
        get() = kv.get(PROFILE) ?: UUID.randomUUID().toString().also { kv.set(PROFILE, it) }
        set(value) = kv.set(PROFILE, value)

    /** The UUID every purchase carries as `obfuscatedAccountId`: how the server finds the purchase's owner. */
    var accountToken: String
        get() = kv.get(TOKEN) ?: UUID.randomUUID().toString().also { kv.set(TOKEN, it) }
        set(value) = kv.set(TOKEN, value)

    var customerUserId: String?
        get() = kv.get(CUSTOMER)
        set(value) = kv.set(CUSTOMER, value)

    var profileJson: String?
        get() = kv.get(PROFILE_JSON)
        set(value) = kv.set(PROFILE_JSON, value)

    fun paywallJson(id: String, locale: String): String? = kv.get("$PAYWALL$id|$locale")

    fun savePaywallJson(id: String, locale: String, json: String) = kv.set("$PAYWALL$id|$locale", json)

    var fallbackJson: String?
        get() = kv.get(FALLBACK)
        set(value) = kv.set(FALLBACK, value)

    var eventsJson: String?
        get() = kv.get(EVENTS)
        set(value) = kv.set(EVENTS, value)

    var pendingPurchasesJson: String?
        get() = kv.get(PENDING)
        set(value) = kv.set(PENDING, value)

    var trackingOptOut: Boolean
        get() = kv.get(OPT_OUT) == "1"
        set(value) = kv.set(OPT_OUT, if (value) "1" else null)

    /** A new person on this device: their purchases, tests and events are not the last one's. */
    fun startNewPerson() {
        kv.set(PROFILE, UUID.randomUUID().toString())
        kv.set(TOKEN, UUID.randomUUID().toString())
        kv.set(CUSTOMER, null)
        kv.set(PROFILE_JSON, null)
        kv.clear(PAYWALL)
    }

    private companion object {
        const val DEVICE = "device_id"
        const val PROFILE = "profile_id"
        const val TOKEN = "account_token"
        const val CUSTOMER = "customer_user_id"
        const val PROFILE_JSON = "profile_json"
        const val PAYWALL = "paywall|"
        const val FALLBACK = "fallback"
        const val EVENTS = "events"
        const val PENDING = "pending_purchases"
        const val OPT_OUT = "tracking_opt_out"
    }
}
