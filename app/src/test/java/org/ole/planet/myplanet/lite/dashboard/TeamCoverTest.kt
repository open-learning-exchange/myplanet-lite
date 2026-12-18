package org.ole.planet.myplanet.lite.dashboard

import java.util.Base64
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.ole.planet.myplanet.lite.profile.StoredCredentials

@OptIn(ExperimentalCoroutinesApi::class)
class TeamCoverTest {
    private lateinit var mockWebServer: MockWebServer
    private lateinit var repository: DashboardTeamsRepository

    @Before
    fun setUp() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        repository = DashboardTeamsRepository(
            client = OkHttpClient.Builder().build(),
            dispatcher = UnconfinedTestDispatcher(),
        )
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun createTeam_sendsCoverAsInlineAttachment() = runTest {
        enqueueSuccessfulCreation()
        val bytes = byteArrayOf(1, 2, 3, 4)

        val result = repository.createTeam(
            baseUrl = mockWebServer.url("/").toString(),
            credentials = StoredCredentials("juan", "pass"),
            sessionCookie = "AuthSession=test",
            request = createTeamRequest(TeamCoverImage("cover2026.jpg", bytes)),
        )

        assertTrue(result.isSuccess)
        mockWebServer.takeRequest()
        val teamPayload = JSONObject(mockWebServer.takeRequest().body.readUtf8())
        assertEquals("cover2026.jpg", teamPayload.getString("coverFileName"))
        val attachment = teamPayload.getJSONObject("_attachments").getJSONObject("cover2026.jpg")
        assertEquals("image/jpeg", attachment.getString("content_type"))
        assertEquals(Base64.getEncoder().encodeToString(bytes), attachment.getString("data"))
    }

    @Test
    fun createTeam_omitsCoverFieldsWithoutImage() = runTest {
        enqueueSuccessfulCreation()

        repository.createTeam(
            baseUrl = mockWebServer.url("/").toString(),
            credentials = StoredCredentials("juan", "pass"),
            sessionCookie = "AuthSession=test",
            request = createTeamRequest(null),
        )

        mockWebServer.takeRequest()
        val teamPayload = JSONObject(mockWebServer.takeRequest().body.readUtf8())
        assertFalse(teamPayload.has("coverFileName"))
        assertFalse(teamPayload.has("_attachments"))
    }

    @Test
    fun coverImagePath_encodesTeamAttachmentPath() {
        assertEquals("teams/team%201/my%20cover.jpg", teamDocument("team 1", "my cover.jpg").coverImagePath())
        assertNull(teamDocument("team-1", null).coverImagePath())
        assertNull(teamDocument("team-1", " ").coverImagePath())
        assertNull(teamDocument(null, "cover.jpg").coverImagePath())
    }

    private fun enqueueSuccessfulCreation() {
        mockWebServer.enqueue(MockResponse().setBody("{\"docs\":[]}"))
        mockWebServer.enqueue(MockResponse().setResponseCode(201).setBody("{\"ok\":true,\"id\":\"team-new\",\"rev\":\"1-team\"}"))
        mockWebServer.enqueue(MockResponse().setBody("{\"docs\":[]}"))
        mockWebServer.enqueue(MockResponse().setResponseCode(201).setBody("[{\"ok\":true,\"id\":\"m\",\"rev\":\"1-m\"}]"))
    }

    private fun createTeamRequest(cover: TeamCoverImage?) = CreateTeamRequest(
        name = "Equipo Android",
        description = "Plan del equipo",
        isPublic = false,
        planetCode = "planet-one",
        parentCode = "parent-one",
        userId = "org.couchdb.user:juan",
        cover = cover,
    )

    private fun teamDocument(id: String?, coverFileName: String?) = TeamDocument(
        id = id, revision = null, limit = null, status = null, type = null, teamType = null,
        name = null, teamName = null, planetCode = null, teamPlanetCode = null, description = null,
        services = null, rules = null, requests = null, createdDate = null, createdBy = null,
        parentCode = null, isPublic = null, memberCount = null, membersCount = null, members = null,
        coverFileName = coverFileName,
    )
}
