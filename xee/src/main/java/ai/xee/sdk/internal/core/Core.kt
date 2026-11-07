package ai.xee.sdk.internal.core

import android.content.Context
import ai.xee.sdk.XeeConfig
import ai.xee.sdk.XeeListener
import ai.xee.sdk.XeeProfile
import ai.xee.sdk.internal.billing.BillingGateway
import ai.xee.sdk.internal.billing.PlayBillingGateway
import ai.xee.sdk.internal.billing.PurchaseFlow
import ai.xee.sdk.internal.net.Api
import ai.xee.sdk.internal.net.Http
import ai.xee.sdk.internal.store.KeyValue
import ai.xee.sdk.internal.store.PrefsKeyValue
import ai.xee.sdk.internal.store.SdkStorage
import ai.xee.sdk.internal.wire.DeviceMeta
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.UUID

/** One activated SDK: its parts, wired once. Tests build it with their own store and billing. */
internal class Core(
    val config: XeeConfig,
    kv: KeyValue,
    billing: BillingGateway,
    meta: (SdkStorage) -> suspend () -> DeviceMeta,
    appVersion: String?,
    appBuild: String?,
    val deviceLocale: () -> String,
    notify: (XeeListener.() -> Unit) -> Unit,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val storage = SdkStorage(kv)
    private val session = UUID.randomUUID().toString()

    private val http = Http(config.serverUrl) {
        buildMap {
            put("Authorization", "Api-Key ${config.apiKey}")
            put("Accept", "application/json")
            put("xee-sdk-version", XEE_SDK_VERSION)
            put("xee-sdk-platform", "Android")
            put("xee-sdk-store", "play_store")
            put("xee-sdk-session", session)
            put("xee-sdk-device-id", storage.deviceId)
            appVersion?.let { put("xee-app-version", it) }
            appBuild?.let { put("xee-app-build", it) }
            if (!config.collectIp) put("xee-sdk-ip-collection-disabled", "true")
        }
    }
    val api = Api(http, config.keyPrefix)
    val profiles = ProfileManager(api, storage, meta(storage), notify)
    val paywalls = PaywallLoader(api, storage) { profiles.profileId }
    val events = EventQueue(api, storage, scope, { profiles.profileId }, session)
    val timers = EventTimers()
    val purchases = PurchaseFlow(api, billing, profiles, storage) { kind, result, product, variation, error ->
        events.add("xee_activity", JsonObject().apply {
            addProperty("activity_kind", kind)
            addProperty("activity_result", result)
            product?.let { addProperty("product_id", it) }
            variation?.let { addProperty("variation_id", it) }
            error?.let { addProperty("activity_error", it) }
        })
    }

    companion object {
        fun forApp(context: Context, config: XeeConfig, notify: (XeeListener.() -> Unit) -> Unit): Core {
            val app = context.applicationContext
            val kv = PrefsKeyValue(app)
            lateinit var info: DeviceInfo
            info = DeviceInfo(app, { SdkStorage(kv).deviceId }, config.collectAdvertisingId)
            return Core(
                config = config,
                kv = kv,
                billing = config.billing ?: PlayBillingGateway(app),
                meta = { { info.meta() } },
                appVersion = info.appVersion,
                appBuild = info.appBuild,
                deviceLocale = info::locale,
                notify = notify,
            )
        }
    }
}
