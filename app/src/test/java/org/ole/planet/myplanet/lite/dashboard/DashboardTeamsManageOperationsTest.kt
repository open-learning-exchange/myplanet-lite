package org.ole.planet.myplanet.lite.dashboard

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.ole.planet.myplanet.lite.TeamManagePermissions
import org.ole.planet.myplanet.lite.profile.StoredCredentials

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardTeamsManageOperationsTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: DashboardTeamsRepository
    private val credentials = StoredCredentials("admin", "pass")
    private val teamDoc = """{"_id":"team1","_rev":"1-a","name":"Old","type":"team","status":"active",
        |"description":"d","public":false,"limit":12,"coverFileName":"cover-1.jpg",
        |"_attachments":{"cover-1.jpg":{"stub":true},"other.pdf":{"stub":true}}}""".trimMargin()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        repository = DashboardTeamsRepository(OkHttpClient(), dispatcher = UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun updateTeam_keepsUnknownFieldsAndReplacesCover() = runTest {
        server.enqueue(MockResponse().setBody(teamDoc))
        server.enqueue(MockResponse().setBody("""{"docs":[]}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true,"id":"team1","rev":"2-b"}"""))

        val update = TeamUpdate("New", "desc", isPublic = true, cover = TeamCoverImage("cover-2.jpg", byteArrayOf(1)))
        val result = repository.updateTeam(server.url("/").toString(), credentials, "c", "team1", update)

        assertTrue(result.isSuccess)
        assertEquals("/db/teams/team1", server.takeRequest().path)
        val find = JSONObject(server.takeRequest().body.readUtf8()).getJSONObject("selector")
        assertEquals("team1", find.getJSONObject("_id").getString("\$ne"))
        val saved = server.takeRequest()
        assertEquals("/db/teams", saved.path)
        val doc = JSONObject(saved.body.readUtf8())
        assertEquals("1-a", doc.getString("_rev"))
        assertEquals("New", doc.getString("name"))
        assertTrue(doc.getBoolean("public"))
        assertEquals(12, doc.getInt("limit"))
        assertEquals("cover-2.jpg", doc.getString("coverFileName"))
        val attachments = doc.getJSONObject("_attachments")
        assertFalse(attachments.has("cover-1.jpg"))
        assertTrue(attachments.has("other.pdf"))
        assertTrue(attachments.getJSONObject("cover-2.jpg").has("data"))
    }

    @Test
    fun updateTeam_rejectsDuplicateName() = runTest {
        server.enqueue(MockResponse().setBody(teamDoc))
        server.enqueue(MockResponse().setBody("""{"docs":[{"_id":"team2"}]}"""))

        val result = repository.updateTeam(
            server.url("/").toString(), credentials, null, "team1", TeamUpdate("Taken", "", isPublic = false),
        )

        assertTrue(result.exceptionOrNull() is DuplicateTeamNameException)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun archiveTeam_removesTeamContentKeepsAdoptedSurveysAndArchives() = runTest {
        val served = mutableMapOf<String, Int>()
        val bodies = mutableListOf<Pair<String, String>>()
        fun firstThenEmpty(key: String, docs: String) =
            if ((served.merge(key, 1, Int::plus) ?: 1) == 1) """{"docs":$docs}""" else """{"docs":[]}"""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val body = request.body.readUtf8()
                bodies += path to body
                val json = when {
                    request.method == "GET" -> teamDoc
                    path.endsWith("_bulk_docs") -> """[{"ok":true}]"""
                    path == "/db/teams" -> """{"ok":true}"""
                    path == "/db/meetups/_find" -> firstThenEmpty(path, """[{"_id":"m1","_rev":"1"}]""")
                    path == "/db/exams/_find" -> firstThenEmpty(path, """[{"_id":"s1","_rev":"1"}]""")
                    path == "/db/submissions/_find" -> firstThenEmpty(path, """[{"_id":"r1","_rev":"1"}]""")
                    path == "/db/news/_find" -> firstThenEmpty(
                        path,
                        """[{"_id":"n1","_rev":"1","viewableBy":"teams","viewableId":"team1",
                        |"viewIn":[{"_id":"team1","section":"teams"},{"_id":"code@parent","section":"community"}]},
                        |{"_id":"n2","_rev":"1","viewIn":[{"_id":"team1","section":"teams"}]}]""".trimMargin(),
                    )
                    body.contains("\"route\"") -> """{"docs":[{"_id":"link1","_rev":"3-c"}]}"""
                    path == "/db/teams/_find" -> firstThenEmpty(path, """[{"_id":"mem1","_rev":"1"}]""")
                    else -> """{"docs":[]}"""
                }
                return MockResponse().setBody(json)
            }
        }

        val result = repository.archiveTeam(server.url("/").toString(), credentials, null, "team1", "code@parent")

        assertTrue(result.exceptionOrNull()?.toString(), result.isSuccess)
        fun bulk(db: String) = bodies.filter { it.first == "/db/$db/_bulk_docs" }
            .map { JSONObject(it.second).getJSONArray("docs") }
        assertTrue(bulk("meetups").single().getJSONObject(0).getBoolean("_deleted"))
        // Whole documents are read so the deletions keep their fields and replicate like Planet's
        assertFalse(JSONObject(bodies.first { it.first == "/db/meetups/_find" }.second).has("fields"))
        assertEquals("r1", bulk("submissions").single().getJSONObject(0).getString("_id"))
        assertEquals("s1", bulk("exams").single().getJSONObject(0).getString("_id"))
        val examSelector = JSONObject(bodies.first { it.first == "/db/exams/_find" }.second).getJSONObject("selector")
        assertFalse(examSelector.getJSONObject("sourceSurveyId").getBoolean("\$exists"))
        val news = bulk("news").single()
        val shared = news.getJSONObject(0)
        assertFalse(shared.has("_deleted"))
        assertFalse(shared.has("viewableId"))
        assertEquals("code@parent", shared.getJSONArray("viewIn").getJSONObject(0).getString("_id"))
        assertTrue(news.getJSONObject(1).getBoolean("_deleted"))
        val archived = bodies.single { it.first == "/db/teams" }.second
        assertEquals("archived", JSONObject(archived).getString("status"))
        val teamDeletes = bulk("teams").map { it.getJSONObject(0).getString("_id") }
        assertEquals(listOf("mem1", "link1"), teamDeletes)
        val order = bodies.map { it.first }
        assertTrue(order.indexOf("/db/teams") > order.indexOf("/db/news/_bulk_docs"))
    }

    @Test
    fun permissions_leaderEditsAndDeletes_superAdminDeletesAnyTeam() {
        assertEquals(TeamManagePermissions(canEdit = true, canDelete = true), TeamManagePermissions.resolve(true, false))
        assertEquals(TeamManagePermissions(canEdit = false, canDelete = true), TeamManagePermissions.resolve(false, true))
        assertFalse(TeamManagePermissions.resolve(false, false).hasActions)
    }

    @Test
    fun hasAdminRights_readsSessionRoles() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"userCtx":{"name":"admin","roles":["_admin"]}}"""))
        assertTrue(repository.hasAdminRights(server.url("/").toString(), credentials, null, "admin").getOrThrow())
        assertEquals("/db/_session", server.takeRequest().path)
    }

    @Test
    fun hasAdminRights_readsUserDocument() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"userCtx":{"name":"ana","roles":[]}}"""))
        server.enqueue(MockResponse().setBody("""{"_id":"org.couchdb.user:ana","isUserAdmin":true}"""))
        assertTrue(repository.hasAdminRights(server.url("/").toString(), credentials, null, "ana").getOrThrow())
    }

    @Test
    fun hasAdminRights_falseForLearner() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"userCtx":{"name":"ana","roles":[]}}"""))
        server.enqueue(MockResponse().setBody("""{"_id":"org.couchdb.user:ana","roles":["learner"]}"""))
        server.enqueue(MockResponse().setBody("""{"docs":[{"roles":["learner"]}]}"""))
        assertFalse(repository.hasAdminRights(server.url("/").toString(), credentials, null, "ana").getOrThrow())
    }
}
