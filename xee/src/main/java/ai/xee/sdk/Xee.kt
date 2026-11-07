package ai.xee.sdk

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import ai.xee.sdk.internal.core.Core
import ai.xee.sdk.internal.core.Log
import ai.xee.sdk.internal.core.Tracking
import ai.xee.sdk.internal.core.requestLocale
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.launch

/**
 * The SDK. Call [activate] once at launch, in `Application.onCreate`. Each `suspend` function has a callback form for Java in
 * [XeeJava]. A function called before [activate] fails with [XeeError.Code.NOT_ACTIVATED], except [getView], which gives the
 * code's defaults, and [track], which is dropped with a log line.
 */
object Xee {
    @Volatile private var core: Core? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Hears about profile changes, on the main thread. */
    @Volatile var listener: XeeListener? = null

    val isActivated: Boolean get() = core != null

    var logLevel: XeeLogLevel
        get() = Log.level
        set(value) { Log.level = value }

    fun setLogHandler(handler: XeeLogHandler?) {
        Log.handler = handler
    }

    /** Starts the SDK. It returns at once; the first sync and any purchase left over run behind it. Later calls do nothing. */
    fun activate(context: Context, config: XeeConfig) {
        synchronized(this) {
            if (core != null) {
                Log.w("Xee.activate was called again; the first call stands.")
                return
            }
            val started = Core.forApp(context, config) { call -> listener?.let { l -> main.post { l.call() } } }
            core = started
            startUp(started)
        }
    }

    /** Short form of [activate]. */
    fun activate(context: Context, apiKey: String) = activate(context, XeeConfig.Builder(apiKey).build())

    private fun startUp(c: Core) {
        c.scope.launch {
            runCatching { c.profiles.sync(c.config.customerUserId ?: c.storage.customerUserId) }
                .onFailure { Log.w("The first sync waits: ${it.message}") }
            c.purchases.retryUnverified()
            c.events.flush()
        }
    }

    private fun active(): Core = core
        ?: throw XeeError(XeeError.Code.NOT_ACTIVATED, "Call Xee.activate in Application.onCreate before using the SDK.")

    /** Says who the person is. If the ID belongs to another profile, the device moves to it. */
    suspend fun identify(customerUserId: String): XeeProfile {
        if (customerUserId.isBlank() || customerUserId.length > 256) {
            throw XeeError(XeeError.Code.BAD_ARGUMENT, "A customer user ID is 1 to 256 characters.")
        }
        return active().profiles.sync(customerUserId)
    }

    /** The person left: this device starts a new anonymous person. */
    suspend fun logout(): XeeProfile = active().profiles.logout()

    /** The profile from the server, or the saved one when there is no connection. */
    suspend fun getProfile(): XeeProfile = active().profiles.read()

    suspend fun updateProfile(parameters: XeeProfileParameters): XeeProfile = active().let { it.profiles.sync(parameters = parameters) }

    /**
     * The variation of a paywall this person gets. With no connection it comes from the last answer saved on the device, then
     * from the fallback file.
     *
     * @param locale The language to show the text in, such as "fr". Leave it out for the device's language.
     * @param loadTimeoutMs How long to wait for the server.
     */
    suspend fun getPaywallVariant(paywallId: String, locale: String? = null, loadTimeoutMs: Int = 5_000): XeePaywallVariant {
        val c = active()
        return c.paywalls.load(paywallId, requestLocale(locale, c.deviceLocale()), loadTimeoutMs.coerceAtLeast(1_000)) { drawn ->
            c.events.add("paywall_variation_assigned", JsonObject().apply {
                addProperty("variation_id", drawn.variationId)
                addProperty("paywall_audience_version_id", drawn.audienceVersionId)
            })
        }
    }

    /** The paywall for a person the app has not identified yet: from the fallback file, with no request. */
    suspend fun getPaywallVariantForDefaultAudience(paywallId: String, locale: String? = null): XeePaywallVariant {
        val c = active()
        val answer = c.paywalls.fallback(paywallId) ?: return getPaywallVariant(paywallId, locale)
        return ai.xee.sdk.internal.wire.toVariant(answer, ai.xee.sdk.internal.wire.chooseVariation(answer, c.profiles.profileId))
    }

    /** Google's price and offers for a variant's products. A product Google does not offer is left out, with a log line. */
    suspend fun getPaywallVariantProducts(variant: XeePaywallVariant): List<XeePaywallVariantProduct> = active().purchases.products(variant)

    /** Tells Xee the paywall is on screen: tests count a person from here. */
    fun logShowPaywallVariant(variant: XeePaywallVariant) = logShown(variant.variationId)

    /** The view's values for this person. It never throws: if it cannot load, every getter gives the code's default. */
    suspend fun getView(id: String, locale: String? = null, loadTimeoutMs: Int = 2_000): XeeView = try {
        val variant = getPaywallVariant(id, locale, loadTimeoutMs)
        XeeView(id, variant.variationId, variant.config)
    } catch (e: XeeError) {
        Log.w("Xee.getView(\"$id\") could not load (${e.message}); the view uses the code's defaults.")
        XeeView(id, null, XeePaywallConfig.EMPTY)
    }

    /** Tells Xee the view is on screen. A view that could not load logs nothing. */
    fun logShowView(view: XeeView) {
        view.variationId?.let(::logShown)
    }

    private fun logShown(variationId: String) {
        val c = core ?: return Log.e("Xee.logShow needs Xee.activate first.")
        c.events.add("paywall_showed", JsonObject().apply { addProperty("variation_id", variationId) })
    }

    /** Tracks an event for funnels and tests. It never throws. Properties are text, numbers or switches. */
    fun track(name: String, properties: Map<String, Any?> = emptyMap()) {
        val c = core ?: return Log.e("Xee.track(\"$name\") is not sent: call Xee.activate first.")
        if (c.storage.trackingOptOut) return
        val parameters = Tracking.parameters(name, properties, c.timers.take(name)) ?: return
        c.events.add("xee_track", parameters)
    }

    /** Starts a timer. The next [track] of the same name carries `duration_ms`. */
    fun time(name: String) {
        core?.timers?.start(name)
    }

    /** Stops [track] for this person on this device, and drops what is still queued. */
    fun optOutTracking() {
        val c = core ?: return
        c.storage.trackingOptOut = true
        c.scope.launch { c.events.remove("xee_track") }
    }

    fun optInTracking() {
        core?.storage?.trackingOptOut = false
    }

    /** Shows Google's purchase sheet and checks the result with Xee. A replacement upgrades or downgrades a subscription. */
    suspend fun makePurchase(activity: Activity, product: XeePaywallVariantProduct, replacement: XeeReplacement? = null): XeePurchaseResult =
        active().purchases.purchase(activity, product, replacement)

    /** Reports what the Google account holds, and returns the profile. */
    suspend fun restorePurchases(): XeeProfile = active().purchases.restore()

    /** For an app with its own purchase code: Xee checks this purchase with Google and gives access. */
    suspend fun reportPurchase(purchaseToken: String, productId: String, isSubscription: Boolean, orderId: String? = null, variationId: String? = null): XeeProfile =
        active().purchases.reportExternal(purchaseToken, productId, isSubscription, orderId, variationId)

    /** Attribution from another service, such as AppsFlyer. */
    suspend fun updateAttributionData(attribution: Map<String, Any?>, source: String) {
        val c = active()
        val json = com.google.gson.Gson().toJsonTree(attribution).asJsonObject
        c.api.setAttribution(c.profiles.profileId, source, json)
    }

    /** Sets the fallback file: a copy of your paywalls for a person with no connection on first launch. */
    suspend fun setFallback(context: Context, file: XeeFallbackFile) {
        val c = active()
        val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            when (file) {
                is XeeFallbackFile.Asset -> context.assets.open(file.path).bufferedReader().use { it.readText() }
                is XeeFallbackFile.RawResource -> context.resources.openRawResource(file.id).bufferedReader().use { it.readText() }
                is XeeFallbackFile.File -> file.file.readText()
            }
        }
        val valid = runCatching { JsonParser.parseString(text).asJsonObject.has("data") }.getOrDefault(false)
        if (!valid) throw XeeError(XeeError.Code.DECODING, "This is not a Xee fallback file. Download it from Products, Fallbacks in the dashboard, for Google Play.")
        c.storage.fallbackJson = text
    }

    /** Opens Google's page to redeem a promo code. Google has no in-app sheet for it. */
    fun presentCodeRedemption(activity: Activity, code: String? = null) {
        val url = "https://play.google.com/redeem" + (code?.let { "?code=" + Uri.encode(it) } ?: "")
        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    /** Sends queued events now, for example before a test reads them. */
    suspend fun flushEvents() = active().events.flush()

    internal fun useForTest(c: Core?) {
        core = c
    }
}
