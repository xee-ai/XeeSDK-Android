package ai.xee.sdk.internal.core

import ai.xee.sdk.XeeLogHandler
import ai.xee.sdk.XeeLogLevel

/** The SDK's one log. Never give it a purchase token or a key. */
internal object Log {
    @Volatile var level: XeeLogLevel = XeeLogLevel.INFO
    @Volatile var handler: XeeLogHandler? = null

    fun e(message: String) = write(XeeLogLevel.ERROR, message)
    fun w(message: String) = write(XeeLogLevel.WARN, message)
    fun i(message: String) = write(XeeLogLevel.INFO, message)
    fun v(message: String) = write(XeeLogLevel.VERBOSE, message)

    private fun write(at: XeeLogLevel, message: String) {
        if (at.ordinal > level.ordinal) return
        val custom = handler
        if (custom != null) {
            custom.onLog(at, message)
            return
        }
        when (at) {
            XeeLogLevel.ERROR -> android.util.Log.e(TAG, message)
            XeeLogLevel.WARN -> android.util.Log.w(TAG, message)
            XeeLogLevel.INFO -> android.util.Log.i(TAG, message)
            else -> android.util.Log.v(TAG, message)
        }
    }

    private const val TAG = "Xee"
}
