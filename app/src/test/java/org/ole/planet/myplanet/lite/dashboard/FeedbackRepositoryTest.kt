package org.ole.planet.myplanet.lite.dashboard

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ole.planet.myplanet.lite.profile.StoredCredentials

class FeedbackRepositoryTest {
    private val input = FeedbackInput("bug", "yes", " It crashes ", "teams", "planet-a", "earth")

    @Test
    fun buildDocument_matchesPlanetFeedbackFields() {
        val doc = FeedbackRepository.buildDocument("ana", input, 1000L)
        assertEquals("ana", doc.getString("owner"))
        assertEquals("Bug regarding /teams", doc.getString("title"))
        assertEquals("bug", doc.getString("type"))
        assertEquals("yes", doc.getString("priority"))
        assertEquals("open", doc.getString("status"))
        assertEquals(1000L, doc.getLong("openTime"))
        assertEquals("/teams", doc.getString("url"))
        assertEquals("planet-a", doc.getString("source"))
        assertEquals("earth", doc.getString("parentCode"))
        val message = doc.getJSONArray("messages").getJSONObject(0)
        assertEquals("It crashes", message.getString("message"))
        assertEquals("ana", message.getString("user"))
        assertEquals("myplanet-lite", doc.getString("app"))
    }

    @Test
    fun buildDocument_unknownValuesFallBackLikePlanet() {
        val doc = FeedbackRepository.buildDocument("ana", input.copy(type = "other", priority = "maybe"), 1L)
        assertEquals("question", doc.getString("type"))
        assertEquals("no", doc.getString("priority"))
    }

    @Test
    fun submit_postsToFeedbackDatabase() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(201).setBody("{\"ok\":true}"))
            val result = FeedbackRepository(OkHttpClient()).submit(
                server.url("/").toString(), StoredCredentials("ana", "pass"), null, input,
            )
            assertTrue(result.isSuccess)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/db/feedback", request.path)
            assertEquals("ana", JSONObject(request.body.readUtf8()).getString("owner"))
        }
    }
}
