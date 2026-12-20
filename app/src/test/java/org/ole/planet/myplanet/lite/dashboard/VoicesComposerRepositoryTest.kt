package org.ole.planet.myplanet.lite.dashboard

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.ole.planet.myplanet.lite.profile.StoredCredentials

class VoicesComposerRepositoryTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var repository: VoicesComposerRepository

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        repository = VoicesComposerRepository(
            client = OkHttpClient.Builder().build(),
            moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        )
    }

    @After
    fun teardown() {
        mockWebServer.shutdown()
    }

    @Test
    fun `createVoice tags the news document as myplanet-lite`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(201).setBody("""{"ok":true,"id":"news_1","rev":"1-abc"}"""),
        )

        val result = repository.createVoice(
            VoicesComposerRepository.CreateVoiceParams(
                baseUrl = mockWebServer.url("/").toString(),
                credentials = StoredCredentials("testUser", "testPass"),
                sessionCookie = "AuthSession=test-cookie",
                message = "hello",
                createdOn = "planet",
                parentCode = "parent",
                replyTo = null,
                images = emptyList(),
                labels = emptyList(),
                userPayload = null,
            ),
        )

        assertTrue(result.isSuccess)
        val request = mockWebServer.takeRequest()
        assertEquals("/db/news", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals("myplanet-lite", body.getString("app"))
    }

    @Test
    fun `voice image upload retries the same document with its jpeg and team scope`() = runTest {
        val credentials = StoredCredentials("testUser", "testPass")
        val baseUrl = mockWebServer.url("/").toString()
        val context = VoiceImageResourceContext("testUser", "planet", "planet", "android", "device", "custom")
        val metadata = VoicesComposerRepository.ResourceMetadataRequest.fromContext(context, "image.jpg", "team-1")
        val bytes = byteArrayOf(4, 5, 6)
        mockWebServer.enqueue(MockResponse().setResponseCode(500))
        mockWebServer.enqueue(MockResponse().setResponseCode(409))
        try {
            repository.uploadVoiceImage(baseUrl, credentials, "image-id", metadata, bytes)
            org.junit.Assert.fail("Expected failure")
        } catch (expected: IOException) {
            assertEquals("Unexpected response 500", expected.message)
        }
        repository.uploadVoiceImage(baseUrl, credentials, "image-id", metadata, bytes)
        repeat(2) {
            val request = mockWebServer.takeRequest()
            assertEquals("PUT", request.method)
            assertEquals("/db/resources/image-id", request.path)
            val body = JSONObject(request.body.readUtf8())
            assertEquals("team-1", body.getJSONObject("privateFor").getString("teams"))
            val attachment = body.getJSONObject("_attachments").getJSONObject("image.jpg")
            assertEquals("image/jpeg", attachment.getString("content_type"))
            assertEquals("BAUG", attachment.getString("data"))
        }
    }

    @Test
    fun `voice image upload accepts creation and preserves community scope`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(201))
        val context = VoiceImageResourceContext("user", null, null, null, null, null)
        repository.uploadVoiceImage(
            mockWebServer.url("/").toString(), StoredCredentials("user", "pass"), "id",
            VoicesComposerRepository.ResourceMetadataRequest.fromContext(context, "image.jpg"), byteArrayOf(1),
        )
        assertEquals("community", JSONObject(mockWebServer.takeRequest().body.readUtf8()).getString("privateFor"))
    }

    @Test
    fun `createVoice returns successful response on valid input`() = runTest {
        val validJsonResponse = """
            {
                "ok": true,
                "id": "voice_123",
                "rev": "rev_abc"
            }
        """.trimIndent()
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(validJsonResponse))

        val credentials = StoredCredentials("testUser", "testPass")
        val baseUrl = mockWebServer.url("/").toString()
        val params = VoicesComposerRepository.CreateVoiceParams(
            baseUrl = baseUrl,
            credentials = credentials,
            sessionCookie = "cookie",
            message = "Test message",
            createdOn = "planet_code",
            parentCode = "parent_code",
            replyTo = null,
            images = emptyList(),
            labels = emptyList(),
            userPayload = null,
            teamId = "team_1",
            teamName = "Team 1"
        )

        val result = repository.createVoice(params)

        assertTrue(result.isSuccess)
        val response = result.getOrNull()
        assertNotNull(response)
        assertEquals(true, response?.ok)
        assertEquals("voice_123", response?.id)
        assertEquals("rev_abc", response?.revision)

        val request = mockWebServer.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/db/news", request.path)
        assertNotNull(request.getHeader("Authorization"))
        assertEquals("cookie", request.getHeader("Cookie"))
    }

    @Test
    fun `createVoice throws exception on missing base URL`() = runTest {
        val params = VoicesComposerRepository.CreateVoiceParams(
            baseUrl = "",
            credentials = null,
            sessionCookie = null,
            message = "Test message",
            createdOn = "planet_code",
            parentCode = "parent_code",
            replyTo = null,
            images = emptyList(),
            labels = emptyList(),
            userPayload = null,
            teamId = "team_1",
            teamName = "Team 1"
        )

        val result = repository.createVoice(params)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals("Missing server base URL", result.exceptionOrNull()?.message)
    }

}
