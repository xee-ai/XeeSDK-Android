package ai.xee.sdk.internal.core

import com.google.gson.JsonObject
import java.util.concurrent.ConcurrentHashMap

/** What `Xee.track` accepts: the rules the server's `tracked` module applies, said early with a log line. */
internal object Tracking {
    const val MAX_PROPERTIES = 25
    private val NAME = Regex("^[a-z][a-z0-9_]{0,63}$")
    private val KEY = Regex("^[a-z][a-z0-9_]{0,39}$")

    fun validName(name: String): Boolean = NAME.matches(name)

    /** `null` when the event should not be sent. Only text, numbers and switches go; anything else is dropped with a log. */
    fun parameters(name: String, properties: Map<String, Any?>, durationMs: Long?): JsonObject? {
        if (!validName(name)) {
            Log.e("Xee.track: \"$name\" is not sent. Use lowercase snake_case, up to 64 characters, such as onboarding_started.")
            return null
        }
        val clean = JsonObject()
        for ((key, value) in properties.entries.take(MAX_PROPERTIES)) {
            if (!KEY.matches(key)) {
                Log.w("Xee.track: \"$key\" of \"$name\" is left out. Use lowercase snake_case, up to 40 characters.")
                continue
            }
            when (value) {
                is String -> clean.addProperty(key, value)
                is Boolean -> clean.addProperty(key, value)
                is Number -> clean.addProperty(key, value)
                else -> Log.w("Xee.track: \"$key\" of \"$name\" is left out. A property is text, a number or a switch.")
            }
        }
        durationMs?.let { clean.addProperty("duration_ms", it) }
        return JsonObject().apply {
            addProperty("track_name", name)
            add("track_properties", clean)
        }
    }
}

/** `Xee.time`: the next `track` of a name carries how long since. */
internal class EventTimers(private val clock: () -> Long = System::currentTimeMillis) {
    private val started = ConcurrentHashMap<String, Long>()

    fun start(name: String) {
        started[name] = clock()
    }

    fun take(name: String): Long? = started.remove(name)?.let { clock() - it }
}
