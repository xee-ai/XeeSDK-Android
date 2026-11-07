package ai.xee.sdk

enum class XeeLogLevel { NONE, ERROR, WARN, INFO, VERBOSE }

fun interface XeeLogHandler {
    fun onLog(level: XeeLogLevel, message: String)
}
