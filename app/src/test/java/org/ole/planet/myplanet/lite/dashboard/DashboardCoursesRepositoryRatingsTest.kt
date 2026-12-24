package org.ole.planet.myplanet.lite.dashboard

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class DashboardCoursesRepositoryRatingsTest {
    private lateinit var server: MockWebServer
    private val repository = DashboardCoursesRepository()
    private val credentials = StoredCredentials("testuser", "pass")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `averages the ratings of each course`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"docs":[{"item":"c1","rate":5},{"item":"c1","rate":4},{"item":"c1","rate":4},""" +
                    """{"item":"c2","rate":3},{"item":"c2"}]}""",
            ),
        )

        val ratings = repository.fetchCourseRatings(server.url("/").toString(), credentials, listOf("c1", "c2", "c3")).getOrThrow()

        assertEquals(setOf("c1", "c2"), ratings.keys)
        assertEquals(13 / 3.0, ratings.getValue("c1"), 0.0001)
        assertEquals(3.0, ratings.getValue("c2"), 0.0)

        val request = server.takeRequest()
        assertEquals("/db/ratings/_find", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals("course", body.getJSONObject("selector").getString("type"))
        assertEquals(3, body.getJSONObject("selector").getJSONObject("item").getJSONArray("\$in").length())
        assertTrue(body.getInt("limit") > 25)
    }

    @Test
    fun `reports a server error instead of an empty result`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))

        assertTrue(repository.fetchCourseRatings(server.url("/").toString(), credentials, listOf("c1")).isFailure)
    }
}
