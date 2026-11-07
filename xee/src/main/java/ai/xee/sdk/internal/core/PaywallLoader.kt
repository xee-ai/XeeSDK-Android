package ai.xee.sdk.internal.core

import ai.xee.sdk.XeeError
import ai.xee.sdk.XeePaywallVariant
import ai.xee.sdk.internal.net.Api
import ai.xee.sdk.internal.store.SdkStorage
import ai.xee.sdk.internal.wire.PaywallAnswer
import ai.xee.sdk.internal.wire.chooseVariation
import ai.xee.sdk.internal.wire.decodePaywall
import ai.xee.sdk.internal.wire.obj
import ai.xee.sdk.internal.wire.parseObject
import ai.xee.sdk.internal.wire.paywallHash
import ai.xee.sdk.internal.wire.toVariant

/** A paywall from the server, else the last answer saved on this device, else the fallback file. */
internal class PaywallLoader(private val api: Api, private val storage: SdkStorage, private val profileId: () -> String) {
    suspend fun load(paywallId: String, locale: String, timeoutMs: Int?, onDrawn: (XeePaywallVariant) -> Unit = {}): XeePaywallVariant {
        val answer = try {
            val json = api.paywall(paywallId, paywallHash(locale), profileId(), locale, timeoutMs)
            val parsed = decodePaywall(paywallId, parseObject(json, "the paywall $paywallId"))
            storage.savePaywallJson(paywallId, locale, json)
            parsed
        } catch (e: XeeError) {
            Log.w("The paywall $paywallId comes from this device: ${e.message}")
            local(paywallId, locale) ?: throw e
        }
        val variant = toVariant(answer, chooseVariation(answer, profileId()))
        if (answer.variations.size > 1 && answer.assignedVariationId == null) onDrawn(variant)
        return variant
    }

    private fun local(paywallId: String, locale: String): PaywallAnswer? {
        storage.paywallJson(paywallId, locale)?.let { saved ->
            return runCatching { decodePaywall(paywallId, parseObject(saved, "the saved paywall")) }.getOrNull()
        }
        return fallback(paywallId)
    }

    /** The fallback file's copy, for a person with no connection on their first launch. */
    fun fallback(paywallId: String): PaywallAnswer? {
        val file = storage.fallbackJson ?: return null
        val entry = runCatching { parseObject(file, "the fallback file").obj("data")?.obj(paywallId) }.getOrNull() ?: return null
        return runCatching { decodePaywall(paywallId, entry) }.getOrNull()
    }
}
