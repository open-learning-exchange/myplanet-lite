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
import org.json.JSONObject
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.util.DeviceUtils
import org.ole.planet.myplanet.lite.util.putPlanetAppId
import java.io.IOException

/** The team or enterprise being visited and where the visit happens. */
data class TeamVisit(
    val teamId: String,
    val teamName: String?,
    val teamType: String?,
    val teamPlanetCode: String?,
    val planetCode: String?,
    val parentCode: String?,
)

/**
 * Logs team visits in `team_activities` with the fields of Planet's `teamActivity` (plus the device
 * fields myPlanet adds), so Planet's visit counts and "last visit" include visits from this app.
 */
class TeamActivityLogger(
    private val client: OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun recordVisit(
        baseUrl: String,
        credentials: StoredCredentials,
        sessionCookie: String?,
        visit: TeamVisit,
    ): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val normalizedBase = baseUrl.trim().trimEnd('/').ifEmpty { throw IOException("Missing server base URL") }
                val document = buildDocument(credentials.username, visit, System.currentTimeMillis(), DeviceUtils.getDeviceName())
                val request = Request.Builder()
                    .url("$normalizedBase/db/team_activities")
                    .post(document.toString().toRequestBody(JSON))
                    .addHeader("Authorization", Credentials.basic(credentials.username, credentials.password))
                sessionCookie?.takeIf { it.isNotBlank() }?.let { request.addHeader("Cookie", it.substringBefore(";")) }
                client.newCall(request.build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
                }
            }
        }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        internal fun buildDocument(username: String, visit: TeamVisit, now: Long, deviceName: String?): JSONObject =
            JSONObject()
                .put("teamId", visit.teamId)
                .putOpt("title", visit.teamName)
                .put("user", username)
                .put("type", "teamVisit")
                .putOpt("teamType", visit.teamType)
                .putOpt("teamPlanetCode", visit.teamPlanetCode)
                .put("time", now)
                .putOpt("createdOn", visit.planetCode)
                .putOpt("parentCode", visit.parentCode)
                .putOpt("deviceName", deviceName)
                .putPlanetAppId()
    }
}
