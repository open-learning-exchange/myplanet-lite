package org.ole.planet.myplanet.lite.dashboard

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.ole.planet.myplanet.lite.BuildConfig
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyQuestion
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.util.PlanetAppIdentity
import java.io.IOException

class DashboardSurveySubmissionsRepository(
    private val client: OkHttpClient = OkHttpClient.Builder().build(),
    private val moshi: Moshi =
        Moshi
            .Builder()
            .add(FlexibleSurveyJsonAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val submissionClient = if (BuildConfig.DEBUG) {
        client.newBuilder().addNetworkInterceptor(SurveySubmissionLoggingInterceptor()).build()
    } else client

    private val submissionAdapter = moshi.adapter(SurveySubmission::class.java)
    private val publicSubmissionAdapter = moshi.adapter(PublicSurveySubmissionRequest::class.java)
    private val lookupRequestAdapter = moshi.adapter(SubmissionLookupRequest::class.java)
    private val lookupResponseAdapter = moshi.adapter(SubmissionLookupResponse::class.java)
    private val submittedRequestAdapter = moshi.adapter(SubmittedParentsRequest::class.java)
    private val submittedResponseAdapter = moshi.adapter(SubmittedParentsResponse::class.java)

    suspend fun submitSurvey(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        submission: SurveySubmission,
    ): Result<Unit> =
        withContext(dispatcher) {
            runCatching {
                val normalizedBase = baseUrl.trim().trimEnd('/')
                if (normalizedBase.isEmpty()) {
                    throw IOException("Missing server base URL")
                }
                val endpoint = "$normalizedBase/db/submissions"
                val payload = submissionAdapter.toJson(submission)
                val requestBuilder =
                    Request
                        .Builder()
                        .url(endpoint)
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                credentials?.let { creds ->
                    requestBuilder.addHeader("Authorization", Credentials.basic(creds.username, creds.password))
                }
                sessionCookie?.takeIf { it.isNotBlank() }?.let { cookie ->
                    requestBuilder.addHeader("Cookie", cookie)
                }
                submissionClient.newCall(requestBuilder.build()).execute().use { response ->
                    val responseBody = response.body.string()
                    if (!response.isSuccessful) {
                        throw IOException("Unexpected response ${response.code}. body=$responseBody")
                    }
                    Unit
                }
            }
        }

    suspend fun submitPublicSurvey(
        baseUrl: String,
        teamId: String,
        surveyId: String,
        answers: List<Any?>,
    ): Result<Unit> =
        withContext(dispatcher) {
            runCatching {
                val normalizedBase = baseUrl.trim().trimEnd('/')
                if (normalizedBase.isEmpty()) {
                    throw IOException("Missing server base URL")
                }
                if (teamId.isBlank()) {
                    throw IOException("Missing team id")
                }
                if (surveyId.isBlank()) {
                    throw IOException("Missing survey id")
                }
                val base =
                    normalizedBase.toHttpUrlOrNull()
                        ?: throw IOException("Invalid server base URL")
                val endpoint =
                    base
                        .newBuilder()
                        .addPathSegment("api")
                        .addPathSegment("public")
                        .addPathSegment("surveys")
                        .addPathSegment(teamId)
                        .addPathSegment(surveyId)
                        .addPathSegment("submissions")
                        .build()
                val payload = publicSubmissionAdapter.toJson(PublicSurveySubmissionRequest(answers))
                val request =
                    Request
                        .Builder()
                        .url(endpoint)
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                submissionClient.newCall(request).execute().use { response ->
                    val responseBody = response.body.string()
                    if (!response.isSuccessful) {
                        throw IOException("Unexpected response ${response.code}. body=$responseBody")
                    }
                    Unit
                }
            }
        }

    suspend fun fetchExistingSubmission(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        parentId: String,
        userId: String?,
        userName: String?,
        parentRev: String?,
        type: String = "survey",
        status: String? = null,
    ): Result<SubmissionLookup?> =
        withContext(dispatcher) {
            runCatching {
                val normalizedBase = baseUrl.trim().trimEnd('/')
                if (normalizedBase.isEmpty()) {
                    throw IOException("Missing server base URL")
                }
                if (userId.isNullOrBlank() && userName.isNullOrBlank()) {
                    throw IOException("Missing user identifier")
                }
                val payload =
                    lookupRequestAdapter.toJson(
                        SubmissionLookupRequest(
                            selector =
                                SubmissionLookupSelector(
                                    type = type,
                                    parentId = parentId,
                                    userId = userId,
                                    userName = userName,
                                    parentRev = parentRev,
                                    status = status,
                                ),
                        ),
                    )
                val endpoint = "$normalizedBase/db/submissions/_find"
                val requestBuilder =
                    Request
                        .Builder()
                        .url(endpoint)
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                credentials?.let { creds ->
                    requestBuilder.addHeader("Authorization", Credentials.basic(creds.username, creds.password))
                }
                sessionCookie?.takeIf { it.isNotBlank() }?.let { cookie ->
                    requestBuilder.addHeader("Cookie", cookie)
                }
                submissionClient.newCall(requestBuilder.build()).execute().use { response ->
                    val body = response.body.string()
                    if (!response.isSuccessful) {
                        throw IOException("Unexpected response ${response.code}. body=$body")
                    }
                    if (body.isEmpty()) {
                        null
                    } else {
                        lookupResponseAdapter.fromJson(body)?.docs?.firstOrNull()
                    }
                }
            }
        }

    suspend fun fetchSubmittedParentIds(
        baseUrl: String,
        credentials: StoredCredentials,
        parentIds: Collection<String>,
    ): Result<Set<String>> =
        withContext(dispatcher) {
            runCatching {
                val normalizedBase = baseUrl.trim().trimEnd('/')
                if (normalizedBase.isEmpty()) {
                    throw IOException("Missing server base URL")
                }
                val included = parentIds.filter { it.isNotBlank() }
                if (included.isEmpty()) return@runCatching emptySet()
                val payload =
                    submittedRequestAdapter.toJson(
                        SubmittedParentsRequest(
                            SubmittedParentsSelector(
                                users =
                                    listOf(
                                        SubmittedUserSelector(id = "org.couchdb.user:${credentials.username}"),
                                        SubmittedUserSelector(name = credentials.username),
                                    ),
                                parentId = SubmissionParentIds(included),
                            ),
                        ),
                    )
                val request =
                    Request
                        .Builder()
                        .url("$normalizedBase/db/submissions/_find")
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                        .addHeader("Authorization", Credentials.basic(credentials.username, credentials.password))
                        .build()
                submissionClient.newCall(request).execute().use { response ->
                    val body = response.body.string()
                    if (!response.isSuccessful) {
                        throw IOException("Unexpected response ${response.code}. body=$body")
                    }
                    val parsed = submittedResponseAdapter.fromJson(body) ?: throw IOException("Invalid response body")
                    parsed.docs
                        .filter { it.status != "pending" }
                        .mapNotNullTo(mutableSetOf()) { it.parentId }
                }
            }
        }

    @JsonClass(generateAdapter = true)
    data class SubmittedParentsRequest(
        @param:Json(name = "selector") val selector: SubmittedParentsSelector,
        @param:Json(name = "fields") val fields: List<String> = listOf("parentId", "status"),
        @param:Json(name = "limit") val limit: Int = 50000,
    )

    @JsonClass(generateAdapter = true)
    data class SubmittedParentsSelector(
        @param:Json(name = "\$or") val users: List<SubmittedUserSelector>,
        @param:Json(name = "parentId") val parentId: SubmissionParentIds,
    )

    @JsonClass(generateAdapter = true)
    data class SubmittedUserSelector(
        @param:Json(name = "user._id") val id: String? = null,
        @param:Json(name = "user.name") val name: String? = null,
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionParentIds(
        @param:Json(name = "\$in") val included: List<String>,
    )

    @JsonClass(generateAdapter = true)
    data class SubmittedParentsResponse(
        @param:Json(name = "docs") val docs: List<SubmittedParent>,
    )

    @JsonClass(generateAdapter = true)
    data class SubmittedParent(
        @param:Json(name = "parentId") val parentId: String? = null,
        @param:Json(name = "status") val status: String? = null,
    )

    @JsonClass(generateAdapter = true)
    data class SurveySubmission(
        @param:Json(name = "_id") val id: String? = null,
        @param:Json(name = "_rev") val rev: String? = null,
        @param:Json(name = "type") val type: String = "survey",
        @param:Json(name = "parentId") val parentId: String?,
        @param:Json(name = "parent") val parent: SubmissionParent,
        @param:Json(name = "user") val user: SubmissionUser,
        @param:Json(name = "team") val team: SubmissionTeam?,
        @param:Json(name = "answers") val answers: List<SubmissionAnswer>,
        @param:Json(name = "grade") val grade: Int = 0,
        @param:Json(name = "status") val status: String,
        @param:Json(name = "startTime") val startTime: Long,
        @param:Json(name = "lastUpdateTime") val lastUpdateTime: Long,
        @param:Json(name = "source") val source: String?,
        @param:Json(name = "parentCode") val parentCode: String?,
        @param:Json(name = "deviceName") val deviceName: String? = null,
        @param:Json(name = "customDeviceName") val customDeviceName: String? = null,
        @param:Json(name = PlanetAppIdentity.FIELD_NAME) val app: String?,
        @param:Json(name = "sender") val sender: String? = null,
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionParent(
        @param:Json(name = "_id") val id: String?,
        @param:Json(name = "_rev") val rev: String?,
        @param:Json(name = "name") val name: String?,
        @param:Json(name = "type") val type: String? = null,
        @param:Json(name = "passingPercentage") val passingPercentage: Int? = null,
        @param:Json(name = "teamShareAllowed") val teamShareAllowed: Boolean? = null,
        @param:Json(name = "questions") val questions: List<SurveyQuestion>?,
        @param:Json(name = "description") val description: String?,
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionUser(
        @param:Json(name = "_id") val id: String?,
        @param:Json(name = "name") val name: String?,
        @param:Json(name = "planetCode") val planetCode: String?,
        @param:Json(name = "parentCode") val parentCode: String?,
        @param:Json(name = "firstName") val firstName: String? = null,
        @param:Json(name = "middleName") val middleName: String? = null,
        @param:Json(name = "lastName") val lastName: String? = null,
        @param:Json(name = "email") val email: String? = null,
        @param:Json(name = "language") val language: String? = null,
        @param:Json(name = "phoneNumber") val phoneNumber: String? = null,
        @param:Json(name = "birthDate") val birthDate: String? = null,
        @param:Json(name = "age") val age: Int? = null,
        @param:Json(name = "gender") val gender: String? = null,
        @param:Json(name = "level") val level: String? = null,
        @param:Json(name = "betaEnabled") val betaEnabled: Boolean = false,
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionTeam(
        @param:Json(name = "_id") val id: String?,
        @param:Json(name = "name") val name: String?,
        @param:Json(name = "type") val type: String?,
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionAnswer(
        @param:Json(name = "value") val value: Any?,
        @param:Json(name = "mistakes") val mistakes: Int = 0,
        @param:Json(name = "passed") val passed: Boolean = true,
        @param:Json(name = "grade") val grade: Int? = 0,
    )

    @JsonClass(generateAdapter = true)
    data class PublicSurveySubmissionRequest(
        @param:Json(name = "answers") val answers: List<Any?>,
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionLookupRequest(
        @param:Json(name = "selector") val selector: SubmissionLookupSelector,
        @param:Json(name = "limit") val limit: Int = 1,
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionLookupSelector(
        @param:Json(name = "type") val type: String = "survey",
        @param:Json(name = "parentId") val parentId: String,
        @param:Json(name = "user._id") val userId: String? = null,
        @param:Json(name = "user.name") val userName: String? = null,
        @param:Json(name = "parent._rev") val parentRev: String? = null,
        @param:Json(name = "status") val status: String? = null,
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionLookupResponse(
        @param:Json(name = "docs") val docs: List<SubmissionLookup> = emptyList(),
    )

    @JsonClass(generateAdapter = true)
    data class SubmissionLookup(
        @param:Json(name = "team") val team: SubmissionTeam? = null,
        @param:Json(name = "_id") val id: String? = null,
        @param:Json(name = "_rev") val rev: String? = null,
        @param:Json(name = PlanetAppIdentity.FIELD_NAME) val app: String? = null,
        @param:Json(name = "sender") val sender: String? = null,
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
