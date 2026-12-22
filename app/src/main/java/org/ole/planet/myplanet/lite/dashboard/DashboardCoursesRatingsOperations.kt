package org.ole.planet.myplanet.lite.dashboard

import com.squareup.moshi.JsonClass
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import java.io.IOException

@JsonClass(generateAdapter = true)
internal data class CourseRatingsFindRequest(
    val selector: CourseRatingsSelector,
    val fields: List<String>,
    val limit: Int,
)

@JsonClass(generateAdapter = true)
internal data class CourseRatingsSelector(
    val type: String,
    val item: CourseInSelector,
)

@JsonClass(generateAdapter = true)
internal data class CourseRatingsResponse(
    val docs: List<CourseRatingDocument> = emptyList(),
)

@JsonClass(generateAdapter = true)
internal data class CourseRatingDocument(
    val item: String? = null,
    val rate: Double? = null,
)

suspend fun DashboardCoursesRepository.fetchCourseRatingsImpl(
    baseUrl: String,
    credentials: StoredCredentials,
    courseIds: List<String>,
): Result<Map<String, Double>> {
    return withContext(dispatcher) {
        runCatching {
            val normalizedBase = baseUrl.trim().trimEnd('/')
            if (normalizedBase.isEmpty()) {
                throw IOException("Missing server base URL")
            }
            val sanitizedIds = courseIds.filter { it.isNotBlank() }.distinct()
            if (sanitizedIds.isEmpty()) return@runCatching emptyMap()

            val payload =
                moshi.adapter(CourseRatingsFindRequest::class.java).toJson(
                    CourseRatingsFindRequest(
                        selector =
                            CourseRatingsSelector(
                                type = "course",
                                item = CourseInSelector(included = sanitizedIds),
                            ),
                        fields = listOf("item", "rate"),
                        limit = 50000,
                    ),
                )
            val request =
                Request
                    .Builder()
                    .url("$normalizedBase/db/ratings/_find")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .addHeader("Authorization", Credentials.basic(credentials.username, credentials.password))
                    .build()

            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Unexpected response ${response.code}")
                }
                val parsed =
                    moshi.adapter(CourseRatingsResponse::class.java).fromJson(response.body.string())
                        ?: throw IOException("Invalid response body")
                parsed.docs
                    .filter { !it.item.isNullOrBlank() && it.rate != null }
                    .groupBy({ it.item!! }, { it.rate!! })
                    .mapValues { (_, rates) -> rates.average() }
            }
        }
    }
}
