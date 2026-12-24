package org.ole.planet.myplanet.lite.dashboard

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DashboardResourceLibraryRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: DashboardResourceLibraryRepository
    private val credentials = StoredCredentials("ana", "secret")

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        repository = DashboardResourceLibraryRepository(OkHttpClient(), UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun setInShelf_keepsOtherShelfFields() = runTest {
        server.enqueue(MockResponse().setBody("""{"_id":"u","_rev":"1-a","courseIds":["c1"],"resourceIds":["r1"]}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true,"rev":"2-b"}"""))

        val ids = repository.setInShelf(baseUrl(), credentials, "r2", true).getOrThrow()

        assertEquals(setOf("r1", "r2"), ids)
        server.takeRequest()
        val request = server.takeRequest()
        val body = JSONObject(request.body.readUtf8())
        assertEquals("PUT", request.method)
        assertEquals("1-a", body.getString("_rev"))
        assertEquals("c1", body.getJSONArray("courseIds").getString(0))
        assertEquals(2, body.getJSONArray("resourceIds").length())
    }

    @Test
    fun setInShelf_retriesAfterConflict() = runTest {
        server.enqueue(MockResponse().setBody("""{"_id":"u","_rev":"1-a","resourceIds":["r1"]}"""))
        server.enqueue(MockResponse().setResponseCode(409))
        server.enqueue(MockResponse().setBody("""{"_id":"u","_rev":"2-b","resourceIds":["r1","r3"]}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))

        assertEquals(setOf("r3"), repository.setInShelf(baseUrl(), credentials, "r1", false).getOrThrow())
    }

    @Test
    fun fetchRatings_calculatesAverageAndOwnRating() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"docs":[{"item":"r1","rate":5,"comment":"Good","user":{"name":"ana"}},{"item":"r1","rate":2,"user":{"name":"leo"}}]}""",
            ),
        )

        val rating = repository.fetchRatings(baseUrl(), credentials, listOf("r1")).getOrThrow().getValue("r1")

        assertEquals(ResourceRating(3.5, 2, 5, "Good"), rating)
    }

    @Test
    fun saveRating_updatesTheExistingDocument() = runTest {
        server.enqueue(MockResponse().setBody("""{"docs":[{"_id":"x","_rev":"1-a","createdTime":10,"rate":2}]}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))

        val result =
            repository.saveRating(
                SaveResourceRatingRequest(
                    baseUrl(), credentials, "r1", "Book", 4, "Nice", JSONObject().put("name", "ana"), "planet", "parent",
                ),
            )

        assertTrue(result.isSuccess)
        server.takeRequest()
        val body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("x", body.getString("_id"))
        assertEquals(10, body.getInt("createdTime"))
        assertEquals(4, body.getInt("rate"))
        assertEquals("resource", body.getString("type"))
        assertEquals("ana", body.getJSONObject("user").getString("name"))
    }

    private fun baseUrl() = server.url("/").toString()
}
