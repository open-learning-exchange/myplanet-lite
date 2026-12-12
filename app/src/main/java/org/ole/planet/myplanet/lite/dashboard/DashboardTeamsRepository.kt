/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2025-12-12
 */

package org.ole.planet.myplanet.lite.dashboard

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.util.DateStringAdapter

class DashboardTeamsRepository(
    client: OkHttpClient,
    moshi: Moshi = Moshi.Builder()
        .add(DateStringAdapter())
        .addLast(KotlinJsonAdapterFactory())
        .build(),
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val dispatcher = overrideDispatcher ?: dispatcher
    private val operations = DashboardTeamsOperations(client, moshi, teamMemberDetailsCache)
    private val searchOperations = DashboardTeamsSearchOperations(client, moshi)
    private val createOperations = DashboardTeamsCreateOperations(client)
    private val manageOperations = DashboardTeamsManageOperations(client)
    private val profileImageReplication = ProfileImageReplication(client)

    suspend fun addTeamMember(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        request: AddTeamMemberRequest,
    ): Result<Unit> =
        runInDispatcher {
            operations.addTeamMember(baseUrl, credentials, sessionCookie, request)
        }

    suspend fun fetchMemberships(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        username: String,
    ): Result<List<MembershipDocument>> =
        runInDispatcher {
            operations.fetchMemberships(baseUrl, credentials, sessionCookie, username)
        }

    suspend fun fetchTeamMemberDetails(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
    ): Result<List<TeamMemberDetails>> =
        runInDispatcher {
            operations.fetchTeamMemberDetails(baseUrl, credentials, sessionCookie, teamId)
        }

    suspend fun fetchTeamMembers(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
    ): Result<List<MembershipDocument>> =
        runInDispatcher {
            operations.fetchTeamMembers(baseUrl, credentials, sessionCookie, teamId)
        }

    suspend fun removeTeamMember(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        membership: MembershipDocument,
    ): Result<Unit> =
        runInDispatcher {
            operations.removeTeamMember(baseUrl, credentials, sessionCookie, membership)
        }

    suspend fun fetchTeams(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamIds: List<String>,
    ): Result<List<TeamDocument>> =
        runInDispatcher {
            operations.fetchTeams(baseUrl, credentials, sessionCookie, teamIds)
        }

    suspend fun fetchAvailableTeams(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        excludedTeamIds: List<String>,
        skip: Int = 0,
        limit: Int = 25,
    ): Result<List<TeamDocument>> =
        runInDispatcher {
            operations.fetchAvailableTeams(baseUrl, credentials, sessionCookie, excludedTeamIds, skip, limit)
        }

    suspend fun searchTeams(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        name: String,
    ): Result<List<TeamDocument>> =
        runInDispatcher {
            searchOperations.searchTeams(baseUrl, credentials, sessionCookie, name)
        }

    suspend fun createTeam(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        request: CreateTeamRequest,
    ): Result<CreatedTeam> =
        runInDispatcher {
            createOperations.createTeam(baseUrl, credentials, sessionCookie, request)
        }

    suspend fun retryTeamLeaderMembership(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        request: CreateTeamRequest,
    ): Result<CreatedTeam> =
        runInDispatcher {
            createOperations.retryLeaderMembership(baseUrl, credentials, sessionCookie, teamId, request)
        }

    suspend fun updateTeam(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        update: TeamUpdate,
    ): Result<Unit> =
        runInDispatcher {
            manageOperations.updateTeam(baseUrl, credentials, sessionCookie, teamId, update)
        }

    suspend fun archiveTeam(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        communityId: String?,
    ): Result<Unit> =
        runInDispatcher {
            manageOperations.archiveTeam(baseUrl, credentials, sessionCookie, teamId, communityId)
        }

    suspend fun hasAdminRights(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        username: String,
    ): Result<Boolean> =
        runInDispatcher {
            manageOperations.hasAdminRights(baseUrl, credentials, sessionCookie, username)
        }

    suspend fun fetchJoinRequests(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        userId: String,
    ): Result<List<JoinRequestDocument>> =
        runInDispatcher {
            operations.fetchJoinRequests(baseUrl, credentials, sessionCookie, userId)
        }

    suspend fun fetchTeamJoinRequests(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        teamPlanetCode: String,
    ): Result<List<JoinRequestDocument>> =
        runInDispatcher {
            operations.fetchTeamJoinRequests(baseUrl, credentials, sessionCookie, teamId, teamPlanetCode)
        }

    suspend fun fetchTeamJoinRequestDetails(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        teamPlanetCode: String,
    ): Result<List<TeamJoinRequestDetails>> =
        runInDispatcher {
            operations.fetchTeamJoinRequestDetails(baseUrl, credentials, sessionCookie, teamId, teamPlanetCode)
        }

    suspend fun hasExistingJoinRequest(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamId: String,
        userId: String,
    ): Result<Boolean> =
        runInDispatcher {
            operations.hasExistingJoinRequest(baseUrl, credentials, sessionCookie, teamId, userId)
        }

    suspend fun fetchMemberCounts(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        teamIds: List<String>,
    ): Result<Map<String, Int>> =
        runInDispatcher {
            operations.fetchMemberCounts(baseUrl, credentials, sessionCookie, teamIds)
        }

    suspend fun requestTeamMembership(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        request: JoinTeamRequest,
    ): Result<Unit> =
        runInDispatcher {
            operations.requestTeamMembership(baseUrl, credentials, sessionCookie, request)
            if (request.teamType == "sync") {
                // Best effort, like Planet: the request is already saved even if the image copy fails.
                val _ = runCatching { profileImageReplication.replicate(baseUrl, credentials, sessionCookie, request.userId) }
            }
        }

    suspend fun fetchTeamMemberProfileDetails(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        username: String,
    ): Result<TeamMemberProfileDetails> =
        runInDispatcher {
            operations.fetchTeamMemberProfileDetails(baseUrl, credentials, sessionCookie, username)
        }

    suspend fun cancelJoinRequest(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        documentId: String,
        revision: String,
    ): Result<Unit> =
        runInDispatcher {
            operations.cancelJoinRequest(baseUrl, credentials, sessionCookie, documentId, revision)
        }

    suspend fun leaveTeam(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        membership: MembershipDocument,
    ): Result<Unit> =
        runInDispatcher {
            operations.leaveTeam(baseUrl, credentials, sessionCookie, membership)
        }

    suspend fun cancelMembership(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        documentId: String,
        revision: String,
    ): Result<Unit> =
        runInDispatcher {
            operations.cancelMembership(baseUrl, credentials, sessionCookie, documentId, revision)
        }

    suspend fun fetchUserProfiles(
        baseUrl: String,
        credentials: StoredCredentials?,
        sessionCookie: String?,
        userIds: List<String>,
    ): Result<List<UserDocument>> =
        runInDispatcher {
            operations.fetchUserProfiles(baseUrl, credentials, sessionCookie, userIds)
        }

    suspend fun fetchAllUsers(request: FetchUsersRequest): Result<List<UserDocument>> =
        runInDispatcher {
            operations.fetchAllUsers(request)
        }

    private suspend fun <T> runInDispatcher(block: () -> T): Result<T> =
        withContext(dispatcher) {
            runCatching(block)
        }

    companion object {
        private val teamMemberDetailsCache = java.util.concurrent.ConcurrentHashMap<String, List<TeamMemberDetails>>()

        @androidx.annotation.VisibleForTesting
        var overrideDispatcher: CoroutineDispatcher? = null

        @androidx.annotation.VisibleForTesting
        fun resetCacheForTesting() {
            teamMemberDetailsCache.clear()
            overrideDispatcher = null
        }
    }
}
