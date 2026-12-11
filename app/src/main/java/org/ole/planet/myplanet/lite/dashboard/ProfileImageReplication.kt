/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2026-12-11
 */

package org.ole.planet.myplanet.lite.dashboard

import java.io.IOException
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.ole.planet.myplanet.lite.profile.StoredCredentials

/**
 * Copies the user's profile image into the `attachments` database, as Planet's
 * `UserService.addImageForReplication` does, so a sync team's leaders on another
 * planet can see who is asking to join.
 */
internal class ProfileImageReplication(private val client: OkHttpClient) {

    /** Returns true when the attachments doc was written, false when nothing needed replicating. */
    fun replicate(baseUrl: String, credentials: StoredCredentials?, sessionCookie: String?, userId: String): Boolean {
        val base = baseUrl.trim().trimEnd('/').also { if (it.isEmpty()) throw IOException("Missing server base URL") }
        if (userId.isBlank()) throw IOException("Missing user id")

        val user = get(dbUrl(base, "_users", userId).newBuilder().addQueryParameter("attachments", "true").build(),
            credentials, sessionCookie) ?: return false
        val attachments = user.optJSONObject("_attachments") ?: return false
        val image = attachments.optJSONObject("img") ?: return false
        val planetCode = user.optString("planetCode").takeIf(String::isNotBlank) ?: return false

        val attachmentId = "$userId@$planetCode"
        val existing = get(dbUrl(base, "attachments", attachmentId), credentials, sessionCookie)
        val replicatedDigest = existing?.optJSONObject("_attachments")?.optJSONObject("img")?.optString("digest")
        if (existing != null && replicatedDigest == image.optString("digest")) return false

        val doc = JSONObject()
            .put("_id", attachmentId)
            .put("userId", userId)
            .put("planetCode", planetCode)
            .put("_attachments", attachments)
        user.optString("parentCode").takeIf(String::isNotBlank)?.let { doc.put("parentCode", it) }
        existing?.optString("_rev")?.takeIf(String::isNotBlank)?.let { doc.put("_rev", it) }

        val request = Request.Builder()
            .url(dbUrl(base, "attachments", attachmentId))
            .put(doc.toString().toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
        }
        return true
    }

    private fun get(url: HttpUrl, credentials: StoredCredentials?, sessionCookie: String?): JSONObject? {
        val request = Request.Builder().url(url).get()
            .header("Accept", "application/json")
            .withAuth(credentials, sessionCookie)
            .build()
        return client.newCall(request).execute().use { response ->
            if (response.code == 404) return@use null
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            JSONObject(response.body.string())
        }
    }

    private fun dbUrl(base: String, db: String, docId: String): HttpUrl =
        base.toHttpUrl().newBuilder().addPathSegment("db").addPathSegment(db).addPathSegment(docId).build()

    private fun Request.Builder.withAuth(credentials: StoredCredentials?, sessionCookie: String?): Request.Builder = apply {
        credentials?.let { header("Authorization", Credentials.basic(it.username, it.password)) }
        sessionCookie?.takeIf(String::isNotBlank)?.let { header("Cookie", it) }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
