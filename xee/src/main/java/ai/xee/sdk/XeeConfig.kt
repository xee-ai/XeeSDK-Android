package ai.xee.sdk

import ai.xee.sdk.internal.billing.BillingGateway

/** How the SDK runs. `XeeConfig.Builder("xee_...").build()` is enough for most apps. */
class XeeConfig private constructor(
    val apiKey: String,
    val customerUserId: String?,
    val serverUrl: String,
    val collectAdvertisingId: Boolean,
    val collectIp: Boolean,
    internal val billing: BillingGateway?,
) {
    class Builder(private val apiKey: String) {
        private var customerUserId: String? = null
        private var serverUrl: String = DEFAULT_SERVER
        private var collectAdvertisingId = false
        private var collectIp = true
        private var billing: BillingGateway? = null

        /** The app's own ID for the person, when it is known at launch. */
        fun customerUserId(id: String?) = apply { customerUserId = id }

        /** Another server, for tests and self-hosting. */
        fun serverUrl(url: String) = apply { serverUrl = url }

        /**
         * Sends Google's Advertising ID. Off by default: it needs the `AD_ID` manifest permission and the
         * play-services-ads-identifier dependency in the app, and a matching answer in Google's Data Safety form.
         */
        fun collectAdvertisingId(on: Boolean) = apply { collectAdvertisingId = on }

        fun collectIp(on: Boolean) = apply { collectIp = on }

        /** Replaces Google Play's billing, for tests. Purchases then never reach Google. */
        @XeeForTesting
        fun billingGateway(gateway: BillingGateway) = apply { billing = gateway }

        fun build(): XeeConfig {
            if (!apiKey.startsWith("xee_")) throw XeeError(XeeError.Code.BAD_ARGUMENT, "The SDK key starts with xee_. Copy it from App settings in the dashboard.")
            return XeeConfig(apiKey, customerUserId, serverUrl.trimEnd('/'), collectAdvertisingId, collectIp, billing)
        }
    }

    internal val keyPrefix: String get() = apiKey.substringBefore('.')

    private companion object {
        const val DEFAULT_SERVER = "https://api.xee.ai"
    }
}

/** Only for tests and the example app: it replaces something a real app needs. */
@RequiresOptIn(message = "Only for tests: this replaces Google Play's billing.")
@Retention(AnnotationRetention.BINARY)
annotation class XeeForTesting
