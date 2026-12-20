package org.ole.planet.myplanet.lite.dashboard

import com.squareup.moshi.Moshi
import java.io.IOException
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.util.nullIfBlank

internal class DashboardTeamsOperations(
    private val client: OkHttpClient,
    private val moshi: Moshi,
    private val teamMemberDetailsCache: java.util.concurrent.ConcurrentHashMap<String, List<TeamMemberDetails>>,
) {
    private val membershipRequestAdapter = moshi.adapter(MembershipFindRequest::class.java)
    private val membershipResponseAdapter = moshi.adapter(MembershipFindResponse::class.java)
    private val teamMembershipRequestAdapter = moshi.adapter(TeamMembershipFindRequest::class.java)
    private val multipleMemberCountRequestAdapter = moshi.adapter(MultipleMemberCountFindRequest::class.java)
    private val multipleMemberCountResponseAdapter = moshi.adapter(MultipleMemberCountFindResponse::class.java)
    private val teamsRequestAdapter = moshi.adapter(TeamsFindRequest::class.java)
    private val teamsResponseAdapter = moshi.adapter(TeamsFindResponse::class.java)
    private val availableTeamsRequestAdapter = moshi.adapter(NonMemberTeamsFindRequest::class.java)
    private val joinRequestFindAdapter = moshi.adapter(JoinRequestFindRequest::class.java)
    private val teamJoinRequestFindAdapter = moshi.adapter(TeamJoinRequestFindRequest::class.java)
    private val joinRequestFindResponseAdapter = moshi.adapter(JoinRequestFindResponse::class.java)
    private val joinTeamRequestAdapter = moshi.adapter(JoinTeamRequest::class.java)
    private val membershipBulkDeleteAdapter = moshi.adapter(BulkMembershipDeleteRequest::class.java)
    private val membershipBulkAddAdapter = moshi.adapter(BulkMembershipAddRequest::class.java)
    private val userOperations = DashboardTeamsUserOperations(client, moshi)

    fun addTeamMember(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        request: AddTeamMemberRequest,
    ) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (request.teamId.isBlank()) throw IOException("Missing team id")
        if (request.teamPlanetCode.isBlank()) throw IOException("Missing team planet code")
        if (request.userId.isBlank()) throw IOException("Missing user id")
        if (request.userPlanetCode.isBlank()) throw IOException("Missing user planet code")

        val payload = membershipBulkAddAdapter.toJson(
            BulkMembershipAddRequest(
                docs = listOf(
                    BulkMembershipAddDoc(
                        teamId = request.teamId,
                        teamPlanetCode = request.teamPlanetCode,
                        teamType = request.teamType.nullIfBlank() ?: "local",
                        userId = request.userId,
                        userPlanetCode = request.userPlanetCode,
                        docType = "membership",
                        isLeader = false,
                    ),
                ),
            ),
        )
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_bulk_docs")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            teamMemberDetailsCache.remove(request.teamId)
        }
    }

    fun fetchMemberships(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        username: String,
    ): List<MembershipDocument> {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (username.isBlank()) throw IOException("Missing username")

        val selector = MembershipSelector(
            userId = "org.couchdb.user:$username",
            docType = "membership",
            status = activeStatusClause(),
        )
        val payload = membershipRequestAdapter.toJson(MembershipFindRequest(selector))
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_find")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        return client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            membershipResponseAdapter.fromJson(response.body.string())?.docs ?: emptyList()
        }
    }

    fun fetchTeamMemberDetails(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
    ): List<TeamMemberDetails> {
        teamMemberDetailsCache[teamId]?.let { return it }

        val memberships = fetchTeamMembers(baseUrl, credentials, sessionCookie, teamId)
        val normalizedBase = baseUrl.trim().trimEnd('/')
        val validMemberships = memberships.filter { !it.userId.isNullOrBlank() }
        val userIds = validMemberships.mapNotNull { it.userId }

        val profiles = if (userIds.isNotEmpty()) {
            fetchUserProfiles(normalizedBase, credentials, sessionCookie, userIds)
        } else {
            emptyList()
        }

        val profileMap = profiles.associateBy { it._id }
        val details = validMemberships.mapNotNull { member ->
            val userId = member.userId ?: return@mapNotNull null
            val username = userId.substringAfter("org.couchdb.user:")
            if (username.isBlank()) return@mapNotNull null

            val profile = profileMap[userId]
            val fullName = listOfNotNull(profile?.firstName, profile?.middleName, profile?.lastName)
                .joinToString(" ")
                .ifBlank { username }

            TeamMemberDetails(
                username = username,
                fullName = fullName,
                isLeader = member.isLeader == true,
                hasAvatar = profile?.attachments?.image != null,
                membership = member,
            )
        }

        teamMemberDetailsCache[teamId] = details
        return details
    }

    fun fetchTeamMembers(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
    ): List<MembershipDocument> {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (teamId.isBlank()) throw IOException("Missing team id")

        val selector = TeamMembershipSelector(teamId = teamId, docType = "membership", status = activeStatusClause())
        val payload = teamMembershipRequestAdapter.toJson(TeamMembershipFindRequest(selector))
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_find")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        return client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            membershipResponseAdapter.fromJson(response.body.string())?.docs ?: emptyList()
        }
    }

    fun removeTeamMember(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        membership: MembershipDocument,
    ) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")

        val id = membership.id.nullIfBlank() ?: throw IOException("Missing membership id")
        val revision = membership.revision.nullIfBlank() ?: throw IOException("Missing membership revision")
        val teamId = membership.teamId.nullIfBlank() ?: throw IOException("Missing team id")
        val teamPlanetCode = membership.teamPlanetCode.nullIfBlank() ?: throw IOException("Missing team planet code")
        val userId = membership.userId.nullIfBlank() ?: throw IOException("Missing user id")
        val userPlanetCode = membership.userPlanetCode.nullIfBlank() ?: throw IOException("Missing user planet code")
        val teamType = membership.teamType.nullIfBlank() ?: "local"
        val docType = membership.docType.nullIfBlank() ?: "membership"

        val payload = membershipBulkDeleteAdapter.toJson(
            BulkMembershipDeleteRequest(
                docs = listOf(
                    BulkMembershipDeleteDoc(
                        id = id,
                        revision = revision,
                        teamId = teamId,
                        teamPlanetCode = teamPlanetCode,
                        teamType = teamType,
                        userId = userId,
                        userPlanetCode = userPlanetCode,
                        docType = docType,
                        isLeader = false,
                        deleted = true,
                    ),
                ),
            ),
        )
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_bulk_docs")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            teamMemberDetailsCache.remove(teamId)
        }
    }

    fun fetchTeams(baseUrl: String, credentials: StoredCredentials?, sessionCookie: String?, teamIds: List<String>): List<TeamDocument> {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (teamIds.isEmpty()) return emptyList()

        val selector = TeamsSelector(status = "active", type = "team", ids = IdsInClause(ids = teamIds))
        val payload = teamsRequestAdapter.toJson(TeamsFindRequest(selector))
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_find")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        return client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            teamsResponseAdapter.fromJson(response.body.string())?.docs ?: emptyList()
        }
    }

    fun fetchAvailableTeams(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        excludedTeamIds: List<String>,
        skip: Int = 0,
        limit: Int = 25,
    ): List<TeamDocument> {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")

        val selector = NonMemberTeamsSelector(
            ids = IdsNotInClause(ids = excludedTeamIds),
            status = "active",
            type = "team",
        )
        val payload = availableTeamsRequestAdapter.toJson(NonMemberTeamsFindRequest(selector = selector, limit = limit, skip = skip))
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_find")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        return client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            teamsResponseAdapter.fromJson(response.body.string())?.docs ?: emptyList()
        }
    }

    fun fetchJoinRequests(baseUrl: String, credentials: StoredCredentials?, sessionCookie: String?, userId: String): List<JoinRequestDocument> {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (userId.isBlank()) throw IOException("Missing user id")

        val selector = JoinRequestSelector(docType = "request", userId = userId)
        val payload = joinRequestFindAdapter.toJson(JoinRequestFindRequest(selector))
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_find")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        return client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            joinRequestFindResponseAdapter.fromJson(response.body.string())?.docs ?: emptyList()
        }
    }

    fun fetchTeamJoinRequestDetails(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        teamPlanetCode: String,
    ): List<TeamJoinRequestDetails> {
        val requests = fetchTeamJoinRequests(baseUrl, credentials, sessionCookie, teamId, teamPlanetCode)
        if (requests.isEmpty()) return emptyList()

        val normalizedBase = baseUrl.trim().trimEnd('/')
        val userIds = requests.mapNotNull { it.userId?.takeIf(String::isNotBlank) }.distinct()
        val profilesById = runCatching {
            fetchUserProfiles(normalizedBase, credentials, sessionCookie, userIds)
        }.getOrDefault(emptyList()).associateBy { it._id }

        return requests.map { request ->
            val userId = request.userId.orEmpty()
            val profile = profilesById[userId]
            val username = userId.substringAfter("org.couchdb.user:", userId)
            val fullName = listOfNotNull(
                profile?.firstName,
                profile?.middleName,
                profile?.lastName,
            ).filter { it.isNotBlank() }.joinToString(" ").ifBlank { username }

            TeamJoinRequestDetails(
                username = username,
                fullName = fullName,
                hasAvatar = profile?.attachments?.image != null,
                request = request,
            )
        }.sortedBy { it.fullName.lowercase() }
    }

    fun fetchTeamJoinRequests(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        teamPlanetCode: String,
    ): List<JoinRequestDocument> {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (teamId.isBlank()) throw IOException("Missing team id")
        if (teamPlanetCode.isBlank()) throw IOException("Missing team planet code")

        val selector = TeamJoinRequestSelector(
            teamId = teamId,
            teamPlanetCode = teamPlanetCode,
            docType = "request",
            status = activeStatusClause(),
        )
        val payload = teamJoinRequestFindAdapter.toJson(TeamJoinRequestFindRequest(selector))
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_find")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        return client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            joinRequestFindResponseAdapter.fromJson(response.body.string())?.docs ?: emptyList()
        }
    }

    fun hasExistingJoinRequest(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        userId: String,
    ): Boolean {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (teamId.isBlank()) throw IOException("Missing team id")
        if (userId.isBlank()) throw IOException("Missing user id")

        val selector = JoinRequestSelector(docType = "request", userId = userId, teamId = teamId)
        val payload = joinRequestFindAdapter.toJson(JoinRequestFindRequest(selector))
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_find")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        return client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            val docs = joinRequestFindResponseAdapter.fromJson(response.body.string())?.docs
            !docs.isNullOrEmpty()
        }
    }

    fun fetchMemberCounts(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamIds: List<String>,
    ): Map<String, Int> {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (teamIds.isEmpty()) return emptyMap()

        val selector = MultipleMemberCountSelector(teamId = IdsInClause(ids = teamIds), docType = "membership", status = activeStatusClause())
        val payload = multipleMemberCountRequestAdapter.toJson(
            MultipleMemberCountFindRequest(selector = selector, fields = listOf("_id", "teamId"), limit = 50000),
        )
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams/_find")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        val allDocs = client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            multipleMemberCountResponseAdapter.fromJson(response.body.string())?.docs ?: emptyList()
        }

        return allDocs.mapNotNull { it.teamId }.groupingBy { it }.eachCount()
    }

    fun requestTeamMembership(baseUrl: String, credentials: StoredCredentials?, sessionCookie: String?, request: JoinTeamRequest) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (request.teamId.isBlank()) throw IOException("Missing team id")
        if (request.userId.isBlank()) throw IOException("Missing user id")

        val payload = joinTeamRequestAdapter.toJson(request)
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            teamMemberDetailsCache.remove(request.teamId)
        }
    }

    fun fetchTeamMemberProfileDetails(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        username: String,
    ): TeamMemberProfileDetails = userOperations.fetchTeamMemberProfileDetails(baseUrl, credentials, sessionCookie, username)

    fun cancelJoinRequest(baseUrl: String, credentials: StoredCredentials?, sessionCookie: String?, documentId: String, revision: String) {
        cancelDocument(baseUrl, credentials, sessionCookie, documentId, revision)
    }

    fun cancelMembership(baseUrl: String, credentials: StoredCredentials?, sessionCookie: String?, documentId: String, revision: String) {
        cancelDocument(baseUrl, credentials, sessionCookie, documentId, revision)
    }

    fun fetchUserProfiles(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        userIds: List<String>,
    ): List<UserDocument> = userOperations.fetchUserProfiles(baseUrl, credentials, sessionCookie, userIds)

    fun fetchAllUsers(request: FetchUsersRequest): List<UserDocument> = userOperations.fetchAllUsers(request)

    /**
     * Leaves a team the way myPlanet and Planet do: a leaving leader hands leadership to another
     * member first (myPlanet), the membership is deleted with its fields kept, and a team left with
     * no members is archived (Planet's `toggleTeamMembership`).
     */
    fun leaveTeam(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        membership: MembershipDocument,
    ) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        val membershipId = membership.id.nullIfBlank() ?: throw IOException("Missing membership id")
        val revision = membership.revision.nullIfBlank() ?: throw IOException("Missing membership revision")
        val teamId = membership.teamId.nullIfBlank() ?: throw IOException("Missing team id")
        val others = fetchTeamMembers(normalizedBase, credentials, sessionCookie, teamId)
            .filter { it.id != membershipId && it.userId != membership.userId }
        if (membership.isLeader == true && others.isNotEmpty() && others.none { it.isLeader == true }) {
            val nextLeaderId = others.first().id.nullIfBlank() ?: throw IOException("Missing member id")
            val nextLeader = fetchTeamsDocument(normalizedBase, credentials, sessionCookie, nextLeaderId)
                ?: throw IOException("Next leader not found")
            postTeamsDocument(normalizedBase, credentials, sessionCookie, nextLeader.put("isLeader", true))
        }
        cancelDocument(normalizedBase, credentials, sessionCookie, membershipId, revision)
        if (others.isEmpty()) {
            val team = fetchTeamsDocument(normalizedBase, credentials, sessionCookie, teamId) ?: return
            if (team.optString("status") != "archived") {
                postTeamsDocument(normalizedBase, credentials, sessionCookie, team.put("status", "archived"))
            }
        }
        teamMemberDetailsCache.remove(teamId)
    }

    private fun fetchTeamsDocument(
        normalizedBase: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        documentId: String,
    ): org.json.JSONObject? {
        val url = "$normalizedBase/db/teams/" +
            java.net.URLEncoder.encode(documentId, Charsets.UTF_8.name()).replace("+", "%20")
        return client.newCall(Request.Builder().url(url).get().withAuth(credentials, sessionCookie).build())
            .execute().use { response ->
                if (response.code == 404) return null
                if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
                org.json.JSONObject(response.body.string())
            }
    }

    private fun postTeamsDocument(
        normalizedBase: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        document: org.json.JSONObject,
    ) {
        val request = Request.Builder()
            .url("$normalizedBase/db/teams")
            .post(document.toString().toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
        }
    }

    private fun cancelDocument(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        documentId: String,
        revision: String,
    ) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) throw IOException("Missing server base URL")
        if (documentId.isBlank()) throw IOException("Missing document id")
        if (revision.isBlank()) throw IOException("Missing document revision")

        // Planet keeps a deleted request's or membership's fields (teamId, docType, planet codes) so the
        // deletion still matches the teams replication selector and reaches the other planet.
        val document = fetchTeamsDocument(normalizedBase, credentials, sessionCookie, documentId) ?: return
        if (document.optString("_rev").isBlank()) document.put("_rev", revision)
        document.put("_deleted", true)
        val requestBuilder = Request.Builder()
            .url("$normalizedBase/db/teams")
            .post(document.toString().toRequestBody(JSON_MEDIA_TYPE))
            .withAuth(credentials, sessionCookie)

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Unexpected response ${response.code}")
            teamMemberDetailsCache.clear()
        }
    }

    @Suppress("unused")
    private fun fetchUserProfile(
        baseUrl: String,
        username: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
    ): TeamMemberProfileDetails? = userOperations.fetchUserProfile(baseUrl, username, credentials, sessionCookie)

    private fun activeStatusClause(): StatusClause {
        return StatusClause(or = listOf(StatusCondition(exists = false), StatusCondition(notEquals = "archived")))
    }

    private fun Request.Builder.withAuth(credentials: StoredCredentials?, sessionCookie: String?): Request.Builder {
        credentials?.let { addHeader("Authorization", Credentials.basic(it.username, it.password)) }
        sessionCookie.nullIfBlank()?.let { addHeader("Cookie", it) }
        return this
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
