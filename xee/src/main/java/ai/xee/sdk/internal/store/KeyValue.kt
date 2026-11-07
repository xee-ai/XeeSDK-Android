package ai.xee.sdk.internal.store

import android.content.Context

/** Where the SDK keeps small values between launches. An interface, so tests need no device. */
internal interface KeyValue {
    fun get(key: String): String?
    fun set(key: String, value: String?)
    fun clear(prefix: String)
}

internal class PrefsKeyValue(context: Context) : KeyValue {
    private val prefs = context.applicationContext.getSharedPreferences("ai.xee.sdk", Context.MODE_PRIVATE)

    override fun get(key: String): String? = prefs.getString(key, null)

    override fun set(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }

    override fun clear(prefix: String) {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach(editor::remove)
        editor.apply()
    }
}
