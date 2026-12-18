package org.ole.planet.myplanet.lite.dashboard

import android.util.Log
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import okhttp3.Interceptor
import okhttp3.Response
import okio.Buffer

/** Logs actual survey requests, including outbox retries, without exposing session secrets. */
internal class SurveySubmissionLoggingInterceptor(
    private val write: (String) -> Unit = { Log.d(TAG, it); Unit },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val id = nextId.incrementAndGet()
        fun log(message: String) {
            // Diagnostics must never prevent a submission from being sent.
            val _ = runCatching { write("[$id] $message") }
        }
        val safeUrl = request.url.newBuilder().username("").password("").build()
        log("REQUEST ${request.method} $safeUrl")
        val authorization = request.header("Authorization")
        log("Authentication: " + when {
            authorization == null -> "Authorization=none"
            authorization.startsWith("Basic ", ignoreCase = true) -> "Authorization=Basic [REDACTED]"
            else -> "Authorization=present [REDACTED]"
        } + if (request.header("Cookie").isNullOrBlank()) "; Cookie=none" else "; Cookie=present [REDACTED]")
        log("Content-Type: ${request.body?.contentType()}")
        runCatching {
            val buffer = Buffer()
            request.body?.writeTo(buffer)
            val json = buffer.readUtf8()
            // Keep Unicode payloads below Logcat's per-entry limit.
            val chunks = buildList {
                var start = 0
                while (start < json.length) {
                    var end = (start + 800).coerceAtMost(json.length)
                    if (end < json.length && json[end - 1].isHighSurrogate()) end--
                    add(json.substring(start, end))
                    start = end
                }
            }
            chunks.forEachIndexed { index, chunk -> log("JSON ${index + 1}/${chunks.size}: $chunk") }
        }.onFailure { log("JSON unavailable (${it.javaClass.simpleName})") }
        return try {
            chain.proceed(request).also { log("RESPONSE HTTP ${it.code}") }
        } catch (error: IOException) {
            log("NETWORK ERROR ${error.javaClass.simpleName}")
            throw error
        }
    }

    companion object {
        const val TAG = "SurveySubmission"
        private val nextId = AtomicLong()
    }
}
