/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2025-12-28
 */

package org.ole.planet.myplanet.lite.profile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import org.ole.planet.myplanet.lite.util.nullIfBlank
import java.io.IOException

class UserProfileSync(
    private val client: OkHttpClient,
    private val database: UserProfileDatabase,
) {
    enum class SessionStatus { VALID, INVALID, UNREACHABLE, UNKNOWN }

    suspend fun validateSession(serverBaseUrl: String, username: String, sessionCookie: String?): SessionStatus {
        val normalizedBase = serverBaseUrl.trim().trimEnd('/')
        val cookie = sessionCookie.nullIfBlank()
        if (normalizedBase.isEmpty() || cookie == null) {
            return SessionStatus.INVALID
        }
        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url("$normalizedBase/db/_session")
                    .get()
                    .addHeader("Cookie", cookie)
                    .build()
                client.newCall(request).execute().use { response ->
                    when {
                        response.code == 401 || response.code == 403 -> SessionStatus.INVALID
                        !response.isSuccessful -> SessionStatus.UNREACHABLE
                        else -> {
                            val name = JSONObject(response.body.string())
                                .optJSONObject("userCtx")
                                ?.optString("name")
                                .nullIfBlank()
                            if (name != null && name == username) SessionStatus.VALID else SessionStatus.INVALID
                        }
                    }
                }
            } catch (_: JSONException) {
                SessionStatus.UNKNOWN
            } catch (_: Exception) {
                SessionStatus.UNREACHABLE
            }
        }
    }

    suspend fun refreshProfile(
        serverBaseUrl: String,
        username: String,
        sessionCookie: String?,
    ): Boolean {
        val normalizedBase = serverBaseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) {
            return false
        }
        val profileUrl = "$normalizedBase/db/_users/org.couchdb.user:$username"
        return withContext(Dispatchers.IO) {
            try {
                val profileRequestBuilder =
                    Request
                        .Builder()
                        .url(profileUrl)
                        .get()
                sessionCookie.nullIfBlank()?.let { cookie ->
                    profileRequestBuilder.addHeader("Cookie", cookie)
                }

                client.newCall(profileRequestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext false
                    }

                    val body = response.body.string()
                    if (body.isBlank()) {
                        return@withContext false
                    }

                    val json = JSONObject(body)
                    val avatarDigest = avatarDigestOf(json)
                    val hasAvatar = json.optJSONObject("_attachments")?.optJSONObject("img") != null
                    val cachedAvatar = if (hasAvatar) cachedAvatarMatching(avatarDigest) else null
                    val avatarBytes =
                        when {
                            !hasAvatar -> null
                            cachedAvatar != null -> cachedAvatar
                            else -> fetchAvatarBytes("$profileUrl/img", sessionCookie)
                        }

                    val userProfile =
                        UserProfile(
                            username = json.optString("name").nullIfBlank() ?: username,
                            firstName = json.optString("firstName").nullIfBlank(),
                            middleName = json.optString("middleName").nullIfBlank(),
                            lastName = json.optString("lastName").nullIfBlank(),
                            email = json.optString("email").nullIfBlank(),
                            language = json.optString("language").nullIfBlank(),
                            phoneNumber = json.optString("phoneNumber").nullIfBlank(),
                            birthDate = json.optString("birthDate").nullIfBlank(),
                            gender = json.optString("gender").nullIfBlank(),
                            level = json.optString("level").nullIfBlank(),
                            avatarImage = avatarBytes,
                            revision = json.optString("_rev").nullIfBlank(),
                            derivedKey = json.optString("derived_key").nullIfBlank(),
                            rawDocument = json.toString(),
                            isUserAdmin = json.optBoolean("isUserAdmin", false),
                        )

                    database.saveProfile(userProfile)
                    true
                }
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun clearProfile() {
        withContext(Dispatchers.IO) {
            database.clearProfile()
        }
    }

    private fun avatarDigestOf(document: JSONObject?): String? = document
        ?.optJSONObject("_attachments")
        ?.optJSONObject("img")
        ?.optString("digest")
        .nullIfBlank()

    private fun cachedAvatarMatching(digest: String?): ByteArray? {
        if (digest == null) return null
        val cached = runCatching { database.getProfile() }.getOrNull() ?: return null
        val avatar = cached.avatarImage?.takeIf { it.isNotEmpty() } ?: return null
        val cachedDigest = cached.rawDocument
            ?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() }
            .let(::avatarDigestOf)
        return if (cachedDigest == digest) avatar else null
    }

    private fun fetchAvatarBytes(
        avatarUrl: String,
        sessionCookie: String?,
    ): ByteArray? {
        return try {
            val avatarRequestBuilder =
                Request
                    .Builder()
                    .url(avatarUrl)
                    .get()
            sessionCookie.nullIfBlank()?.let { cookie ->
                avatarRequestBuilder.addHeader("Cookie", cookie)
            }

            client.newCall(avatarRequestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return null
                }
                response.body.bytes()
            }
        } catch (error: IOException) {
            null
        }
    }
}
