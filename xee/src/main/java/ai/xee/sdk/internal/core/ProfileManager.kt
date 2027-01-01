package ai.xee.sdk.internal.core

import ai.xee.sdk.XeeListener
import ai.xee.sdk.XeeProfile
import ai.xee.sdk.XeeProfileParameters
import ai.xee.sdk.internal.net.Api
import ai.xee.sdk.internal.store.SdkStorage
import ai.xee.sdk.internal.wire.DeviceMeta
import ai.xee.sdk.internal.wire.ProfileAnswer
import ai.xee.sdk.internal.wire.decodeProfile
import ai.xee.sdk.internal.wire.profileBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The person on this device. Every write goes through one lock, so a logout and an identify cannot cross. */
internal class ProfileManager(
    private val api: Api,
    private val storage: SdkStorage,
    private val meta: suspend () -> DeviceMeta,
    private val notify: (XeeListener.() -> Unit) -> Unit = {},
) {
    private val lock = Mutex()

    val profileId: String get() = storage.profileId
    val accountToken: String get() = storage.accountToken

    /** Who the device is on, once any `identify` or logout under way has finished. */
    suspend fun settledId(): String = lock.withLock { storage.profileId }

    /**
     * Takes in the answer to a purchase report made as [sentAs]. The device may have moved to another profile since: that
     * answer is about someone else, so it must not move the device back.
     */
    suspend fun adoptReport(json: String, sentAs: String): ProfileAnswer = lock.withLock {
        if (storage.profileId == sentAs) return@withLock adopt(json)
        val answer = decodeProfile(json)
        answer.copy(profile = saved() ?: answer.profile)
    }

    /** The saved profile, for when the server cannot be reached. */
    fun saved(): XeeProfile? = storage.profileJson?.let { runCatching { decodeProfile(it).profile }.getOrNull() }

    suspend fun sync(customerUserId: String? = null, parameters: XeeProfileParameters? = null): XeeProfile = lock.withLock {
        // Read under the lock: an `identify` that ran while this call waited must not be undone by the ID from before it.
        val customer = customerUserId ?: storage.customerUserId
        val body = profileBody(storage.profileId, customer, storage.accountToken, meta(), parameters)
        val json = api.saveProfile(storage.profileId, body)
        customer?.let { storage.customerUserId = it }
        adopt(json).profile
    }

    /** Reads the profile; with no connection, the saved one. It fails only when there is neither. */
    suspend fun read(): XeeProfile = lock.withLock {
        try {
            adopt(api.readProfile(storage.profileId)).profile
        } catch (e: ai.xee.sdk.XeeError) {
            if (e.code == ai.xee.sdk.XeeError.Code.NOT_FOUND) throw e
            saved()?.also { Log.w("Showing the saved profile: ${e.message}") } ?: throw e
        }
    }

    suspend fun logout(): XeeProfile {
        lock.withLock { storage.startNewPerson() }
        return sync(customerUserId = null)
    }

    /** Takes in what the server says. The customer ID may belong to another profile: the device moves to it. */
    fun adopt(json: String): ProfileAnswer {
        val answer = decodeProfile(json)
        val changed = saved() != answer.profile
        storage.profileId = answer.profile.profileId
        answer.accountToken?.let { storage.accountToken = it }
        storage.profileJson = json
        if (changed) notify { onProfileLoaded(answer.profile) }
        return answer
    }
}
