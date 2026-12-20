/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2026-12-11
 */

package org.ole.planet.myplanet.lite.dashboard

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.util.putPlanetAppId
import java.io.IOException

/** What the user writes in the feedback dialog. [type] and [priority] use Planet's stored values. */
data class FeedbackInput(
    val type: String,
    val priority: String,
    val message: String,
    val screen: String,
    val planetCode: String?,
    val parentCode: String?,
)

/**
 * Saves feedback in the `feedback` database with the fields Planet's feedback directive writes, so
 * managers see and answer it in Planet like any other feedback.
 */
class FeedbackRepository(
    private val client: OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun submit(
        baseUrl: String,
        credentials: StoredCredentials,
        sessionCookie: String?,
        input: FeedbackInput,
    ): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val normalizedBase = baseUrl.trim().trimEnd('/').ifEmpty { throw IOException("Missing server base URL") }
                val request = Request.Builder()
                    .url("$normalizedBase/db/feedback")
                    .post(buildDocument(credentials.username, input, System.currentTimeMillis()).toString().toRequestBody(JSON))
                    .addHeader("Authorization", Credentials.basic(credentials.username, credentials.password))
                sessionCookie?.takeIf { it.isNotBlank() }?.let { request.addHeader("Cookie", it.substringBefore(";")) }
                client.newCall(request.build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
                }
            }
        }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        val TYPES = listOf("question", "bug", "suggestion")
        val PRIORITIES = listOf("yes", "no")

        internal fun buildDocument(username: String, input: FeedbackInput, now: Long): JSONObject {
            val type = input.type.takeIf { it in TYPES } ?: "question"
            val priority = input.priority.takeIf { it in PRIORITIES } ?: "no"
            val url = "/" + input.screen.trim('/')
            val typeLabel = type.replaceFirstChar { it.uppercase() }
            return JSONObject()
                .put("owner", username)
                .put("title", "$typeLabel regarding $url")
                .put("type", type)
                .put("priority", priority)
                .put("status", "open")
                .put("openTime", now)
                .put("url", url)
                .putOpt("source", input.planetCode)
                .putOpt("parentCode", input.parentCode)
                .put(
                    "messages",
                    JSONArray().put(JSONObject().put("message", input.message.trim()).put("time", now).put("user", username)),
                )
                .putPlanetAppId()
        }
    }
}
