package ai.xee.sdk.internal.core

import ai.xee.sdk.internal.net.Api
import ai.xee.sdk.internal.store.SdkStorage
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Events wait here and on disk until they are sent, so a tracked event outlives a closed app or a lost connection. A batch
 * leaves the queue only when the server took it. The oldest events go first when the queue is full.
 */
internal class EventQueue(
    private val api: Api,
    private val storage: SdkStorage,
    private val scope: CoroutineScope,
    private val profileId: () -> String,
    private val sessionId: String = UUID.randomUUID().toString(),
    private val flushDelayMs: Long = 5_000,
) {
    private val lock = Mutex()
    private var flushing: Job? = null
    private var counter = 0

    fun add(name: String, parameters: JsonObject) {
        scope.launch {
            lock.withLock {
                val all = read()
                all.add(packed(name, parameters))
                while (all.size() > MAX_QUEUED) all.remove(0)
                storage.eventsJson = all.toString()
            }
            scheduleFlush()
        }
    }

    /** Takes tracked events out, after a person opts out. */
    suspend fun remove(name: String) = lock.withLock {
        val kept = JsonArray()
        read().forEach { e -> if (e.asJsonObject.get("event_name")?.asString != name) kept.add(e) }
        storage.eventsJson = kept.toString()
    }

    private fun scheduleFlush() {
        if (flushing?.isActive == true) return
        flushing = scope.launch {
            delay(flushDelayMs)
            flush()
        }
    }

    /** Sends what is queued. A failure keeps it for the next try. */
    suspend fun flush() {
        lock.withLock {
            val all = read()
            if (all.isEmpty) return
            val batch = JsonArray()
            all.take(BATCH).forEach(batch::add)
            try {
                api.sendEvents(profileId(), batch)
            } catch (e: ai.xee.sdk.XeeError) {
                Log.v("Events wait for the next try: ${e.message}")
                return
            }
            val rest = JsonArray()
            all.drop(BATCH).forEach(rest::add)
            storage.eventsJson = rest.toString()
            if (!rest.isEmpty) scheduleFlush()
        }
    }

    private fun read(): JsonArray = storage.eventsJson
        ?.let { runCatching { JsonParser.parseString(it).asJsonArray }.getOrNull() }
        ?: JsonArray()

    private fun packed(name: String, parameters: JsonObject): JsonObject = JsonObject().apply {
        addProperty("event_id", UUID.randomUUID().toString())
        addProperty("event_name", name)
        addProperty("profile_id", profileId())
        addProperty("session_id", sessionId)
        addProperty("device_id", storage.deviceId)
        addProperty("platform", "Android")
        addProperty("counter", counter++)
        addProperty("created_at", now())
        parameters.entrySet().forEach { (k, v) -> add(k, v) }
    }

    private fun now(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

    private companion object {
        const val MAX_QUEUED = 500
        const val BATCH = 50
    }
}
