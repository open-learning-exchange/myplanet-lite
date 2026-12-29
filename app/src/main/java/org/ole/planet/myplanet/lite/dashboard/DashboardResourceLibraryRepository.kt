package org.ole.planet.myplanet.lite.dashboard

import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.util.putPlanetAppId

enum class RatingType(val value: String) {
    RESOURCE("resource"),
    COURSE("course"),
}

data class ResourceRating(
    val average: Double,
    val count: Int,
    val ownRate: Int,
    val ownComment: String,
)

data class SaveResourceRatingRequest(
    val baseUrl: String,
    val credentials: StoredCredentials,
    val itemId: String,
    val title: String,
    val rate: Int,
    val comment: String,
    val user: JSONObject,
    val planetCode: String?,
    val parentCode: String?,
    val type: RatingType = RatingType.RESOURCE,
)

class DashboardResourceLibraryRepository(
    private val client: OkHttpClient = AuthDependencies.client,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun fetchShelfResourceIds(baseUrl: String, credentials: StoredCredentials): Result<Set<String>> =
        withContext(ioDispatcher) {
            runCatching { fetchShelf(baseUrl, credentials).resourceIds() }
        }

    suspend fun setInShelf(
        baseUrl: String,
        credentials: StoredCredentials,
        resourceId: String,
        inShelf: Boolean,
    ): Result<Set<String>> =
        withContext(ioDispatcher) {
            runCatching {
                retryOnConflict {
                    val shelf = fetchShelf(baseUrl, credentials)
                    val current = shelf.resourceIds()
                    val updated = if (inShelf) current + resourceId else current - resourceId
                    if (updated == current) return@retryOnConflict current
                    shelf.put("resourceIds", JSONArray(updated.toList()))
                    execute(shelfUrl(baseUrl, credentials), credentials, "PUT", shelf)
                    updated
                }
            }
        }

    suspend fun fetchRatings(
        baseUrl: String,
        credentials: StoredCredentials,
        itemIds: List<String>,
        type: RatingType = RatingType.RESOURCE,
    ): Result<Map<String, ResourceRating>> =
        withContext(ioDispatcher) {
            runCatching {
                val ids = itemIds.filter { it.isNotBlank() }.distinct()
                if (ids.isEmpty()) return@runCatching emptyMap()
                val selector = JSONObject().put("type", type.value).put("item", JSONObject().put($$"$in", JSONArray(ids)))
                val query =
                    JSONObject()
                        .put("selector", selector)
                        .put("fields", JSONArray(listOf("item", "rate", "comment", "user.name")))
                        .put("limit", MAX_RATINGS)
                val docs = execute(databaseUrl(baseUrl, "ratings", "_find"), credentials, "POST", query).documents()
                docs.groupBy { it.optString("item") }.mapValues { (_, ratings) -> summarize(ratings, credentials.username) }
            }
        }

    suspend fun saveRating(request: SaveResourceRatingRequest): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                retryOnConflict {
                    val now = System.currentTimeMillis()
                    val document = fetchOwnRating(request) ?: JSONObject().put("createdTime", now)
                    if (!document.has("createdTime")) document.put("createdTime", now)
                    document
                        .put("type", request.type.value)
                        .put("item", request.itemId)
                        .put("title", request.title)
                        .put("rate", request.rate)
                        .put("comment", request.comment)
                        .put("time", now)
                        .put("user", request.user)
                        .put("createdOn", request.planetCode ?: JSONObject.NULL)
                        .put("parentCode", request.parentCode ?: JSONObject.NULL)
                        .putPlanetAppId()
                    execute(databaseUrl(request.baseUrl, "ratings"), request.credentials, "POST", document)
                    Unit
                }
            }
        }

    private fun summarize(ratings: List<JSONObject>, username: String): ResourceRating {
        val own = ratings.firstOrNull { it.optJSONObject("user")?.optString("name") == username }
        return ResourceRating(
            average = ratings.map { it.optDouble("rate", 0.0) }.average(),
            count = ratings.size,
            ownRate = own?.optInt("rate") ?: 0,
            ownComment = own?.optString("comment").orEmpty(),
        )
    }

    private fun fetchOwnRating(request: SaveResourceRatingRequest): JSONObject? {
        val selector =
            JSONObject()
                .put("type", request.type.value)
                .put("item", request.itemId)
                .put("user.name", request.credentials.username)
        val query = JSONObject().put("selector", selector).put("limit", 1)
        return execute(databaseUrl(request.baseUrl, "ratings", "_find"), request.credentials, "POST", query)
            .documents()
            .firstOrNull()
    }

    private fun fetchShelf(baseUrl: String, credentials: StoredCredentials): JSONObject =
        try {
            execute(shelfUrl(baseUrl, credentials), credentials, "GET", null)
        } catch (error: HttpStatusException) {
            if (error.code != 404) throw error
            JSONObject().put("_id", userId(credentials))
        }

    private fun <T> retryOnConflict(block: () -> T): T =
        try {
            block()
        } catch (error: HttpStatusException) {
            if (error.code != 409) throw error
            block()
        }

    private fun execute(url: HttpUrl, credentials: StoredCredentials, method: String, body: JSONObject?): JSONObject {
        val request =
            Request.Builder()
                .url(url)
                .header("Authorization", Credentials.basic(credentials.username, credentials.password))
                .method(method, body?.toString()?.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            JSONObject(response.body.string())
        }
    }

    private fun shelfUrl(baseUrl: String, credentials: StoredCredentials): HttpUrl =
        databaseUrl(baseUrl, "shelf", userId(credentials))

    private fun databaseUrl(baseUrl: String, vararg segments: String): HttpUrl {
        val builder =
            baseUrl.trim().trimEnd('/').toHttpUrlOrNull()?.newBuilder()?.addPathSegment("db")
                ?: throw IOException("Missing server base URL")
        segments.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private fun userId(credentials: StoredCredentials) = "org.couchdb.user:${credentials.username}"

    private fun JSONObject.resourceIds(): Set<String> {
        val ids = optJSONArray("resourceIds") ?: return emptySet()
        return (0 until ids.length()).map { ids.optString(it) }.filter { it.isNotBlank() }.toSet()
    }

    private fun JSONObject.documents(): List<JSONObject> {
        val docs = optJSONArray("docs") ?: return emptyList()
        return (0 until docs.length()).mapNotNull { docs.optJSONObject(it) }
    }

    private class HttpStatusException(val code: Int) : IOException("Unexpected response $code")

    private companion object {
        const val MAX_RATINGS = 50000
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
