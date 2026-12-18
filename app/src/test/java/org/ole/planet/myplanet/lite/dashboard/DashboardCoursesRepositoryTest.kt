package org.ole.planet.myplanet.lite.dashboard

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.ole.planet.myplanet.lite.profile.StoredCredentials

class DashboardCoursesRepositoryTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var repository: DashboardCoursesRepository

    @Before
    fun setUp() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        repository = DashboardCoursesRepository()
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun fetchUserCourseIds_success() = runTest {
        val jsonResponse = "{\"docs\": [{\"_id\": \"org.couchdb.user:testuser\", \"courseIds\": [\"course1\", \"course2\"]}]}"

        mockWebServer.enqueue(MockResponse().setBody(jsonResponse).setResponseCode(200))

        val baseUrl = mockWebServer.url("/").toString()
        val result = repository.fetchUserCourseIds(
            baseUrl = baseUrl,
            credentials = StoredCredentials("testuser", "pass")
        )

        assertTrue(result.isSuccess)
        val courses = result.getOrNull()
        assertEquals(2, courses?.size)
        assertEquals("course1", courses?.get(0))
        assertEquals("course2", courses?.get(1))

        val request = mockWebServer.takeRequest()
        assertEquals("/db/shelf/_find", request.path)
        assertEquals("POST", request.method)
        assertTrue(request.getHeader("Authorization")?.startsWith("Basic") == true)

        val expectedRequestBody = "{\"selector\":{\"_id\":\"org.couchdb.user:testuser\"}}"
        assertEquals(expectedRequestBody, request.body.readUtf8())
    }

    @Test
    fun fetchUserCourseIds_missingBaseUrl() = runTest {
        val result = repository.fetchUserCourseIds(
            baseUrl = "  ",
            credentials = StoredCredentials("testuser", "pass")
        )
        assertTrue(result.isFailure)
        assertEquals("Missing server base URL", result.exceptionOrNull()?.message)
    }

    @Test
    fun fetchUserCourseIds_httpError() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(500))

        val baseUrl = mockWebServer.url("/").toString()
        val result = repository.fetchUserCourseIds(
            baseUrl = baseUrl,
            credentials = StoredCredentials("testuser", "pass")
        )

        assertTrue(result.isFailure)
        assertEquals("Unexpected response 500", result.exceptionOrNull()?.message)
    }

    @Test
    fun fetchShelfDocument_success() = runTest {
        val jsonResponse = "{\"_id\": \"org.couchdb.user:testuser\", \"_rev\": \"1-abc\", \"courseIds\": [\"c1\"]}"

        mockWebServer.enqueue(MockResponse().setBody(jsonResponse).setResponseCode(200))

        val baseUrl = mockWebServer.url("/").toString()
        val result = repository.fetchShelfDocument(
            baseUrl = baseUrl,
            credentials = StoredCredentials("testuser", "pass")
        )

        assertTrue(result.isSuccess)
        val doc = result.getOrNull()
        assertEquals("org.couchdb.user:testuser", doc?.id)
        assertEquals("1-abc", doc?.rev)
        assertEquals(listOf("c1"), doc?.courseIds)

        val request = mockWebServer.takeRequest()
        assertEquals("/db/shelf/org.couchdb.user:testuser", request.path)
        assertEquals("GET", request.method)
    }

    @Test
    fun fetchShelfDocument_missingReason() = runTest {
        val jsonResponse = "{\"error\": \"not_found\", \"reason\": \"missing\"}"

        mockWebServer.enqueue(MockResponse().setBody(jsonResponse).setResponseCode(404))

        val baseUrl = mockWebServer.url("/").toString()
        val result = repository.fetchShelfDocument(
            baseUrl = baseUrl,
            credentials = StoredCredentials("testuser", "pass")
        )

        assertTrue(result.isSuccess)
        val doc = result.getOrNull()
        assertEquals("org.couchdb.user:testuser", doc?.id)
        assertEquals(null, doc?.rev)
    }

    @Test
    fun joinCourse_keepsOtherShelfFields() = runTest {
        // The shelf is always read again, so fields Planet keeps there survive the update
        val shelfJson = "{\"_id\": \"org.couchdb.user:testuser\", \"_rev\": \"1-abc\", \"courseIds\": [\"c1\"], " +
            "\"resourceIds\": [\"r1\"], \"meetupIds\": [\"m1\"], \"myTeamIds\": [\"t1\"]}"
        mockWebServer.enqueue(MockResponse().setBody(shelfJson).setResponseCode(200))
        val putResponse = "{\"ok\": true, \"id\": \"org.couchdb.user:testuser\", \"rev\": \"2-def\"}"
        mockWebServer.enqueue(MockResponse().setBody(putResponse).setResponseCode(200))

        val baseUrl = mockWebServer.url("/").toString()
        val result = repository.joinCourse(
            baseUrl = baseUrl,
            credentials = StoredCredentials("testuser", "pass"),
            courseId = "c2"
        )

        assertTrue(result.isSuccess)
        assertEquals("GET", mockWebServer.takeRequest().method)
        val request = mockWebServer.takeRequest()
        assertEquals("/db/shelf/org.couchdb.user:testuser", request.path)
        assertEquals("PUT", request.method)
        val requestBody = request.body.readUtf8()
        assertTrue(requestBody.contains("\"courseIds\":[\"c1\",\"c2\"]"))
        assertTrue(requestBody.contains("\"resourceIds\":[\"r1\"]"))
        assertTrue(requestBody.contains("\"meetupIds\":[\"m1\"]"))
        assertTrue(requestBody.contains("\"myTeamIds\":[\"t1\"]"))
        assertTrue(requestBody.contains("\"_rev\":\"1-abc\""))
    }

    @Test
    fun syncCourseStepProgress_writesOneDocumentPerStep() = runTest {
        val existing = "{\"docs\": [" +
            "{\"_id\": \"p1\", \"_rev\": \"1-a\", \"courseId\": \"c1\", \"stepNum\": 1, \"passed\": true}," +
            "{\"_id\": \"p2\", \"_rev\": \"1-b\", \"courseId\": \"c1\", \"stepNum\": 2, \"passed\": false}," +
            "{\"_id\": \"p2b\", \"_rev\": \"1-c\", \"courseId\": \"c1\", \"stepNum\": 2, \"passed\": false}]}"
        mockWebServer.enqueue(MockResponse().setBody(existing).setResponseCode(200))
        mockWebServer.enqueue(MockResponse().setBody("[{\"ok\":true},{\"ok\":true},{\"ok\":true}]").setResponseCode(201))

        val result = repository.syncCourseStepProgress(
            baseUrl = mockWebServer.url("/").toString(),
            credentials = StoredCredentials("testuser", "pass"),
            request = CourseStepProgressRequest(courseId = "c1", completedThrough = 2, openedStep = 3, openedStepPassed = false),
        )

        assertTrue(result.isSuccess)
        assertEquals("/db/courses_progress/_find", mockWebServer.takeRequest().path)
        val bulk = mockWebServer.takeRequest()
        assertEquals("/db/courses_progress/_bulk_docs", bulk.path)
        val docs = org.json.JSONObject(bulk.body.readUtf8()).getJSONArray("docs")
        // Step 1 already matches; step 2 is merged and passed, its duplicate deleted; step 3 is new
        assertEquals(3, docs.length())
        val merged = docs.getJSONObject(0)
        assertEquals("p2", merged.getString("_id"))
        assertEquals(true, merged.getBoolean("passed"))
        assertEquals(2, merged.getInt("stepNum"))
        val duplicate = docs.getJSONObject(1)
        assertEquals("p2b", duplicate.getString("_id"))
        assertEquals(true, duplicate.getBoolean("_deleted"))
        assertEquals("c1", duplicate.getString("courseId"))
        val opened = docs.getJSONObject(2)
        assertEquals(3, opened.getInt("stepNum"))
        assertEquals(false, opened.getBoolean("passed"))
        assertEquals("org.couchdb.user:testuser", opened.getString("userId"))
    }

    @Test
    fun joinCourse_success_noCache() = runTest {
        // Enqueue fetchShelfDocument response
        val shelfJson = "{\"_id\": \"org.couchdb.user:testuser\", \"_rev\": \"1-abc\", \"courseIds\": [\"c1\"]}"
        mockWebServer.enqueue(MockResponse().setBody(shelfJson).setResponseCode(200))

        // Enqueue the PUT response
        val putResponse = "{\"ok\": true, \"id\": \"org.couchdb.user:testuser\", \"rev\": \"2-def\"}"
        mockWebServer.enqueue(MockResponse().setBody(putResponse).setResponseCode(200))

        val baseUrl = mockWebServer.url("/").toString()
        val result = repository.joinCourse(
            baseUrl = baseUrl,
            credentials = StoredCredentials("testuser", "pass"),
            courseId = "c2"
        )

        assertTrue(result.isSuccess)

        val req1 = mockWebServer.takeRequest()
        assertEquals("/db/shelf/org.couchdb.user:testuser", req1.path)
        assertEquals("GET", req1.method)

        val req2 = mockWebServer.takeRequest()
        assertEquals("/db/shelf/org.couchdb.user:testuser", req2.path)
        assertEquals("PUT", req2.method)
        val requestBody = req2.body.readUtf8()
        assertTrue(requestBody.contains("\"courseIds\":[\"c1\",\"c2\"]"))
    }

    @Test
    fun estimateResourcesSize_success() = runTest {
        val mockResponse = MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Length", "1024")
        mockWebServer.enqueue(mockResponse)

        val baseUrl = mockWebServer.url("/").toString()
        val resources = listOf(DashboardCoursesRepository.DownloadResource("res1", "file1.pdf"))

        val result = repository.estimateResourcesSize(
            base = baseUrl,
            creds = StoredCredentials("testuser", "pass"),
            resources = resources
        )

        assertEquals(1024L, result)

        val request = mockWebServer.takeRequest()
        assertEquals("/db/resources/res1/file1.pdf", request.path)
        assertEquals("HEAD", request.method)
    }

    @Test
    fun estimateMarkdownImagesSize_success() = runTest {
        val mockResponse = MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Length", "512")
        mockWebServer.enqueue(mockResponse)

        val baseUrl = mockWebServer.url("/").toString()
        val sources = listOf("/db/images/img1.png")

        val result = repository.estimateMarkdownImagesSize(
            base = baseUrl,
            creds = StoredCredentials("testuser", "pass"),
            sources = sources
        )

        assertEquals(512L, result)

        val request = mockWebServer.takeRequest()
        assertEquals("/db/images/img1.png", request.path)
        assertEquals("HEAD", request.method)
    }

    @Test
    fun downloadCourseResources_success() = runTest {
        val resourceResponse = MockResponse()
            .setResponseCode(200)
            .setBody("resource content")
        val markdownResponse = MockResponse()
            .setResponseCode(200)
            .setBody("image content")

        mockWebServer.enqueue(resourceResponse)
        mockWebServer.enqueue(markdownResponse)

        val baseUrl = mockWebServer.url("/").toString()
        val resources = listOf(DashboardCoursesRepository.DownloadResource("res1", "file1.pdf"))
        val markdownSources = listOf("/db/images/img1.png")

        val tempDir = Files.createTempDirectory("dashboard_test").toFile()

        var progressCount = 0

        val result = repository.downloadCourseResources(
            base = baseUrl,
            creds = StoredCredentials("testuser", "pass"),
            resources = resources,
            markdownImageSources = markdownSources,
            getResourceTarget = { resId, filename -> File(tempDir, "$resId-$filename") },
            getMarkdownTarget = { source -> File(tempDir, source.substringAfterLast("/")) },
            onProgress = { (downloaded, total) ->
                progressCount++
            }
        )

        assertTrue(result)
        assertEquals(2, progressCount)

        val req1 = mockWebServer.takeRequest()
        val req2 = mockWebServer.takeRequest()

        // Assert we hit the right endpoints
        val paths = listOf(req1.path, req2.path)
        assertTrue(paths.contains("/db/resources/res1/file1.pdf"))
        assertTrue(paths.contains("/db/images/img1.png"))

        tempDir.deleteRecursively()
    }
}
