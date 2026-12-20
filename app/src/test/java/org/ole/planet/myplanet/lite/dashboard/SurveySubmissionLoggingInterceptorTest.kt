package org.ole.planet.myplanet.lite.dashboard

import java.io.IOException
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test

class SurveySubmissionLoggingInterceptorTest {
    @Test fun `logs actual endpoint authentication payload and status without session secrets`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
            val lines = mutableListOf<String>()
            val client = OkHttpClient.Builder().addNetworkInterceptor(SurveySubmissionLoggingInterceptor(lines::add)).build()
            val payload = """{"answers":["${"Respuesta æ¼¢å­— ðŸŒŽ".repeat(500)}"]}"""
            val auth = Credentials.basic("ana", "secret-password")
            val request = Request.Builder().url(server.url("/db/submissions"))
                .header("Authorization", auth).header("Cookie", "AuthSession=secret-session")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            client.newCall(request).execute().use { assertEquals(201, it.code) }
            val sent = server.takeRequest()
            assertEquals(payload, sent.body.readUtf8())
            assertEquals(auth, sent.getHeader("Authorization"))
            assertEquals("AuthSession=secret-session", sent.getHeader("Cookie"))
            assertTrue(lines.any { it.contains("REQUEST POST ${server.url("/db/submissions")}") })
            assertTrue(lines.any { it.contains("Authorization=Basic [REDACTED]; Cookie=present [REDACTED]") })
            assertEquals(payload, lines.filter { it.contains("] JSON ") }.joinToString("") { it.substringAfter(": ") })
            assertTrue(lines.any { it.endsWith("RESPONSE HTTP 201") })
            val log = lines.joinToString("\n")
            for (secret in listOf(auth, "secret-password", "secret-session")) assertFalse(log.contains(secret))
            assertTrue(lines.all { it.toByteArray(Charsets.UTF_8).size < 4000 })
        }
    }

    @Test fun `public request logs absence of authentication and server rejection`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(403))
            val lines = mutableListOf<String>()
            val client = OkHttpClient.Builder().addNetworkInterceptor(SurveySubmissionLoggingInterceptor(lines::add)).build()
            val request = Request.Builder().url(server.url("/api/public/surveys/team/survey/submissions"))
                .post("{\"answers\":[]}".toRequestBody("application/json".toMediaType())).build()
            client.newCall(request).execute().use { assertEquals(403, it.code) }
            assertTrue(lines.any { it.contains("Authorization=none; Cookie=none") })
            assertTrue(lines.any { it.endsWith("RESPONSE HTTP 403") })
        }
    }

    @Test fun `network failures are logged without swallowing the submission error`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            val lines = mutableListOf<String>()
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false)
                .addNetworkInterceptor(SurveySubmissionLoggingInterceptor(lines::add)).build()
            val request = Request.Builder().url(server.url("/db/submissions"))
                .post("{}".toRequestBody("application/json".toMediaType())).build()
            val result = runCatching { client.newCall(request).execute().use { } }
            assertTrue(result.exceptionOrNull() is IOException)
            assertTrue(lines.any { it.contains("NETWORK ERROR") })
        }
    }

    @Test fun `logging failure cannot prevent survey submission`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(201))
            val client = OkHttpClient.Builder().addNetworkInterceptor(SurveySubmissionLoggingInterceptor { throw IOException("Log unavailable") }).build()
            val request = Request.Builder().url(server.url("/db/submissions"))
                .post("{}".toRequestBody("application/json".toMediaType())).build()
            client.newCall(request).execute().use { assertEquals(201, it.code) }
            assertEquals("{}", server.takeRequest().body.readUtf8())
        }
    }
}
