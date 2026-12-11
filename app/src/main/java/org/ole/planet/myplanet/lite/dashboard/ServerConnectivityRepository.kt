package org.ole.planet.myplanet.lite.dashboard

import com.squareup.moshi.Moshi
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.ole.planet.myplanet.lite.model.ServerConnectivityResult
import org.ole.planet.myplanet.lite.util.ServerMetadataExtractor

class ServerConnectivityRepository(
    private val client: OkHttpClient,
    private val moshi: Moshi,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    fun checkServerConnectivity(baseUrl: String): ServerConnectivityResult {
        val requestUrl = buildConfigurationRequestUrl(baseUrl) ?: return ServerConnectivityResult(false)
        return runCatching {
            val request = Request.Builder()
                .url(requestUrl)
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code != 200) {
                    return@use ServerConnectivityResult(false)
                }
                val body = response.body.string()
                if (body.isBlank()) {
                    return@use ServerConnectivityResult(true)
                }
                val metadata = ServerMetadataExtractor.extract(body, moshi)
                ServerConnectivityResult(true, metadata?.first, metadata?.second)
            }
        }.getOrDefault(ServerConnectivityResult(false))
    }

    private fun buildConfigurationRequestUrl(baseUrl: String): String? {
        return baseUrl.toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegments("db/configurations/_all_docs")
            ?.addQueryParameter("include_docs", "true")
            ?.build()
            ?.toString()
    }

    /** Posts the login and returns the saved document's URL, so the logout time can be written later. */
    suspend fun recordLoginActivity(requestUrl: String, payload: JSONObject, sessionCookie: String?): String? {
        val id = postActivity(requestUrl, payload, sessionCookie, authHeader = null)?.optString("id")
        return id?.takeIf { it.isNotBlank() }?.let { requestUrl.trimEnd('/') + "/" + it }
    }

    /** Writes `logoutTime` on a login document, as myPlanet does when the user logs out. */
    suspend fun recordLogoutTime(documentUrl: String, sessionCookie: String?): Boolean =
        withContext(ioDispatcher) {
            runCatching {
                val getBuilder = Request.Builder().url(documentUrl).get()
                sessionCookie?.takeIf { it.isNotBlank() }?.let { getBuilder.addHeader("Cookie", it) }
                val document = client.newCall(getBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) return@runCatching response.code == 404
                    JSONObject(response.body.string())
                }
                document.put("logoutTime", System.currentTimeMillis())
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val putBuilder = Request.Builder().url(documentUrl).put(document.toString().toRequestBody(mediaType))
                sessionCookie?.takeIf { it.isNotBlank() }?.let { putBuilder.addHeader("Cookie", it) }
                client.newCall(putBuilder.build()).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }

    suspend fun recordResourceActivity(requestUrl: String, payload: JSONObject, authHeader: String?) {
        postActivity(requestUrl, payload, sessionCookie = null, authHeader = authHeader)
    }

    suspend fun recordCourseActivity(requestUrl: String, payload: JSONObject, sessionCookie: String?) {
        postActivity(requestUrl, payload, sessionCookie, authHeader = null)
    }

    private suspend fun postActivity(
        requestUrl: String,
        payload: JSONObject,
        sessionCookie: String?,
        authHeader: String?,
    ): JSONObject? =
        withContext(ioDispatcher) {
            runCatching {
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = payload.toString().toRequestBody(mediaType)
                val requestBuilder = Request.Builder()
                    .url(requestUrl)
                    .post(body)
                sessionCookie?.takeIf { it.isNotBlank() }?.let { cookie ->
                    requestBuilder.addHeader("Cookie", cookie)
                }
                authHeader?.takeIf { it.isNotBlank() }?.let { authorization ->
                    requestBuilder.addHeader("Authorization", authorization)
                }
                client.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    runCatching { JSONObject(response.body.string()) }.getOrNull()
                }
            }.getOrNull()
        }
}
