package ai.xee.sdk.internal.net

import ai.xee.sdk.XeeError
import ai.xee.sdk.internal.core.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

/**
 * How long a quick read waits: short, and shorter for ten minutes after a read timed out, so a slow network does not
 * hold the app up on every launch. The tiers follow the iOS SDK's `FailFastTimeout`. Other requests keep the full time.
 */
internal class FailFastTimeout(private val clock: () -> Long = System::currentTimeMillis) {
    private val lastTimeout = AtomicLong(0)

    fun millis(): Int =
        if (lastTimeout.get() != 0L && clock() - lastTimeout.get() < MEMORY_MS) AFTER_TIMEOUT_MS else BASE_MS

    fun noteTimeout() = lastTimeout.set(clock())

    fun noteAnswer() = lastTimeout.set(0)

    companion object {
        const val BASE_MS = 5_000
        const val AFTER_TIMEOUT_MS = 2_000
        const val MEMORY_MS = 600_000L
    }
}

internal data class HttpAnswer(val status: Int, val body: String)

internal class Http(private val baseUrl: String, private val headers: () -> Map<String, String>) {
    private val quick = FailFastTimeout()

    suspend fun get(path: String, extra: Map<String, String> = emptyMap(), quickRead: Boolean = false, timeoutMs: Int? = null): HttpAnswer =
        send("GET", path, null, extra, quickRead, timeoutMs)

    suspend fun post(path: String, body: String, extra: Map<String, String> = emptyMap()): HttpAnswer =
        send("POST", path, body, extra, false, null)

    private suspend fun send(method: String, path: String, body: String?, extra: Map<String, String>, quickRead: Boolean, timeoutMs: Int?): HttpAnswer =
        withContext(Dispatchers.IO) {
            val timeout = timeoutMs ?: if (quickRead) quick.millis() else FULL_MS
            val connection = URL("$baseUrl/api/v1$path").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = timeout
                connection.readTimeout = timeout
                (headers() + extra).forEach { (k, v) -> connection.setRequestProperty(k, v) }
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/vnd.api+json")
                    connection.outputStream.use { it.write(body.toByteArray()) }
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (quickRead) quick.noteAnswer()
                HttpAnswer(status, text)
            } catch (e: java.net.SocketTimeoutException) {
                if (quickRead) quick.noteTimeout()
                throw XeeError(XeeError.Code.NETWORK, "The Xee server did not answer in time. Check the connection and try again.", e)
            } catch (e: IOException) {
                Log.v("$method $path failed: ${e.javaClass.simpleName}")
                throw XeeError(XeeError.Code.NETWORK, "Could not reach the Xee server. Check the connection and try again.", e)
            } finally {
                connection.disconnect()
            }
        }

    private companion object {
        const val FULL_MS = 30_000
    }
}
