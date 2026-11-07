package ai.xee.sdk.internal.core

import android.content.Context
import android.os.Build
import ai.xee.sdk.internal.wire.DeviceMeta
import java.util.Locale
import java.util.TimeZone

/** What the SDK says about the device. The two IDs are read only if the app ships Google's libraries for them. */
internal class DeviceInfo(private val context: Context, private val deviceId: () -> String, private val collectAdvertisingId: Boolean) {
    val appVersion: String? by lazy { packageInfo()?.versionName }

    val appBuild: String? by lazy {
        packageInfo()?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toString() else @Suppress("DEPRECATION") it.versionCode.toString() }
    }

    private fun packageInfo() = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()

    fun locale(): String = Locale.getDefault().toLanguageTag()

    suspend fun meta(): DeviceMeta = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        DeviceMeta(
            deviceId = deviceId(),
            sdkVersion = XEE_SDK_VERSION,
            appVersion = appVersion,
            appBuild = appBuild,
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            locale = locale(),
            os = Build.VERSION.RELEASE ?: "",
            timezone = TimeZone.getDefault().id,
            appSetId = appSetId(),
            advertisingId = if (collectAdvertisingId) advertisingId() else null,
        )
    }

    private fun appSetId(): String? = try {
        val task = com.google.android.gms.appset.AppSet.getClient(context).appSetIdInfo
        com.google.android.gms.tasks.Tasks.await(task, 2, java.util.concurrent.TimeUnit.SECONDS).id
    } catch (_: Throwable) {
        null
    }

    private fun advertisingId(): String? = try {
        val info = com.google.android.gms.ads.identifier.AdvertisingIdClient.getAdvertisingIdInfo(context)
        info.id?.takeUnless { info.isLimitAdTrackingEnabled || it == NO_AD_ID }
    } catch (_: Throwable) {
        null
    }

    private companion object {
        const val NO_AD_ID = "00000000-0000-0000-0000-000000000000"
    }
}

internal const val XEE_SDK_VERSION = "0.1.0-preview"

/** A language the person's app asked for, or the device's. */
internal fun requestLocale(asked: String?, device: String): String =
    asked?.trim()?.takeIf { it.isNotEmpty() }?.replace('_', '-') ?: device
