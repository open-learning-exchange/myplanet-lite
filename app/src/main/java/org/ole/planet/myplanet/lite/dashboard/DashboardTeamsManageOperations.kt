/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2026-12-11
 */

package org.ole.planet.myplanet.lite.dashboard

import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.ole.planet.myplanet.lite.profile.StoredCredentials

/** Fields a team leader can change from the edit dialog, as in Planet's team details form. */
data class TeamUpdate(
    val name: String,
    val description: String,
    val services: String? = null,
    val rules: String? = null,
    val isPublic: Boolean,
    val cover: TeamCoverImage? = null,
)

/**
 * Edits and deletes team documents. The latest document is read first so fields this app does not
 * know about survive. "Delete" works like Planet's `archiveTeam` (`status: archived`) plus
 * `deleteCommunityLink`, and also clears the team's content through [TeamDeletionCleanup].
 */
internal class DashboardTeamsManageOperations(private val client: OkHttpClient) {
    fun updateTeam(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        update: TeamUpdate,
    ) {
        val base = normalize(baseUrl)
        val name = update.name.trim()
        if (name.isEmpty()) throw IllegalArgumentException("Missing team name")
        val document = fetchTeam(base, credentials, sessionCookie, teamId)
        val type = document.optString("type").ifBlank { "team" }
        if (!name.equals(document.optString("name").trim(), ignoreCase = true) &&
            nameTakenByOtherTeam(base, credentials, sessionCookie, name, type, teamId)
        ) {
            throw DuplicateTeamNameException()
        }
        document.put("name", name).put("description", update.description.trim()).put("public", update.isPublic)
        update.services?.let { document.put("services", it.trim()) }
        update.rules?.let { document.put("rules", it.trim()) }
        update.cover?.let { document.replaceCover(it) }
        save(base, credentials, sessionCookie, document)
    }

    fun archiveTeam(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        communityId: String?,
    ) {
        val base = normalize(baseUrl)
        val document = fetchTeam(base, credentials, sessionCookie, teamId)
        val couch = couch(base, credentials, sessionCookie)
        val cleanup = TeamDeletionCleanup(couch)
        cleanup.removeContent(teamId)
        document.put("status", ARCHIVED_STATUS)
        save(base, credentials, sessionCookie, document)
        cleanup.removeTeamRecords(teamId)
        if (!communityId.isNullOrBlank()) {
            val route = "/${document.optString("type").ifBlank { "team" }}s/view/$teamId"
            // Best effort, like Planet: the team is already archived even if the link stays.
            val _ = runCatching { deleteCommunityLink(couch, communityId, route) }
        }
    }

    /**
     * Planet's super admin rule: `isUserAdmin` on the user document, or the `_admin` / `manager`
     * role on that document or on the CouchDB session (server admins only carry `_admin` there).
     * Each source is tried on its own because a server may refuse one of them.
     */
    fun hasAdminRights(baseUrl: String, credentials: StoredCredentials?, sessionCookie: String?, username: String): Boolean {
        val base = normalize(baseUrl)
        val userId = "org.couchdb.user:$username"
        val checks = listOf(
            { JSONObject(execute(Request.Builder().url("$base/db/_session").get(), credentials, sessionCookie))
                .optJSONObject("userCtx")?.optJSONArray("roles").hasAdminRole() },
            { JSONObject(execute(Request.Builder().url("$base/db/_users/${encode(userId)}").get(), credentials, sessionCookie))
                .isAdminUser() },
            { couch(base, credentials, sessionCookie).find("_users", JSONObject().put("_id", userId), null, 1)
                .optJSONObject(0)?.isAdminUser() == true },
        )
        var lastError: Throwable? = null
        var answered = false
        for (check in checks) {
            val result = runCatching(check)
            if (result.getOrNull() == true) return true
            result.exceptionOrNull()?.let { lastError = it } ?: run { answered = true }
        }
        if (!answered) throw lastError ?: IOException("Admin rights could not be checked")
        return false
    }

    private fun JSONObject.isAdminUser(): Boolean = optBoolean("isUserAdmin") || optJSONArray("roles").hasAdminRole()

    private fun JSONArray?.hasAdminRole(): Boolean =
        this != null && (0 until length()).any { optString(it) in ADMIN_ROLES }

    private fun fetchTeam(
        base: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
    ): JSONObject {
        if (teamId.isBlank()) throw IOException("Missing team id")
        val request = Request.Builder().url("$base/db/teams/${encode(teamId)}").get()
        return JSONObject(execute(request, credentials, sessionCookie))
    }

    private fun save(base: String, credentials: StoredCredentials?, sessionCookie: String?, document: JSONObject) {
        val request = Request.Builder().url("$base/db/teams").post(document.toString().toRequestBody(JSON_MEDIA_TYPE))
        val response = JSONObject(execute(request, credentials, sessionCookie))
        if (!response.optBoolean("ok", true)) throw IOException(response.optString("error", "Team update failed"))
    }

    private fun nameTakenByOtherTeam(
        base: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        name: String,
        type: String,
        teamId: String,
    ): Boolean {
        val selector = JSONObject()
            .put("name", JSONObject().put("\$regex", "(?i)^\\s*${escapeRegex(name)}\\s*$"))
            .put("_id", JSONObject().put("\$ne", teamId))
            .put("status", "active")
            .put("type", type)
        return couch(base, credentials, sessionCookie).find("teams", selector, JSONArray().put("_id"), 1).length() > 0
    }

    private fun deleteCommunityLink(couch: CouchRequests, communityId: String, route: String) {
        val selector = JSONObject().put("teamId", communityId).put("docType", "link").put("route", route)
        // Whole documents, so the deleted link keeps its fields and replicates like Planet's
        val links = couch.find("teams", selector, null, 100)
        if (links.length() == 0) return
        val docs = JSONArray()
        for (index in 0 until links.length()) docs.put(links.getJSONObject(index).put("_deleted", true))
        couch.bulk("teams", docs)
    }

    private fun couch(base: String, credentials: StoredCredentials?, sessionCookie: String?) = object : CouchRequests {
        override fun find(db: String, selector: JSONObject, fields: JSONArray?, limit: Int): JSONArray {
            val payload = JSONObject().put("selector", selector).put("limit", limit)
            fields?.let { payload.put("fields", it) }
            val request = Request.Builder().url("$base/db/$db/_find").post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            return JSONObject(execute(request, credentials, sessionCookie)).optJSONArray("docs") ?: JSONArray()
        }

        override fun bulk(db: String, docs: JSONArray) {
            val body = JSONObject().put("docs", docs).toString().toRequestBody(JSON_MEDIA_TYPE)
            val results = JSONArray(execute(Request.Builder().url("$base/db/$db/_bulk_docs").post(body), credentials, sessionCookie))
            for (index in 0 until results.length()) {
                val result = results.optJSONObject(index) ?: continue
                if (result.has("error")) throw IOException("Could not update $db: ${result.optString("error")}")
            }
        }
    }

    private fun JSONObject.replaceCover(cover: TeamCoverImage) {
        val attachments = optJSONObject("_attachments") ?: JSONObject()
        optString("coverFileName").takeIf(String::isNotBlank)?.let { attachments.remove(it) }
        attachments.put(
            cover.fileName,
            JSONObject().put("content_type", cover.contentType).put("data", Base64.getEncoder().encodeToString(cover.bytes)),
        )
        put("coverFileName", cover.fileName)
        put("_attachments", attachments)
    }

    private fun execute(builder: Request.Builder, credentials: StoredCredentials?, sessionCookie: String?): String {
        credentials?.let { builder.header("Authorization", Credentials.basic(it.username, it.password)) }
        sessionCookie?.takeIf(String::isNotBlank)?.let { builder.header("Cookie", it) }
        return client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            response.body.string()
        }
    }

    private fun normalize(baseUrl: String): String =
        baseUrl.trim().trimEnd('/').ifEmpty { throw IOException("Missing server base URL") }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun escapeRegex(value: String): String = buildString {
        value.forEach { character ->
            if (character in "\\.^\$|?*+()[]{}") append('\\')
            append(character)
        }
    }

    private companion object {
        const val ARCHIVED_STATUS = "archived"
        val ADMIN_ROLES = setOf("_admin", "manager")
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
