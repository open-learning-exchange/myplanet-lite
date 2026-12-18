package org.ole.planet.myplanet.lite.dashboard

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.ole.planet.myplanet.lite.profile.StoredCredentials

class ProfileImageReplicationTest {

    private lateinit var server: MockWebServer
    private lateinit var replication: ProfileImageReplication
    private val credentials = StoredCredentials("ana", "secret")
    private val userId = "org.couchdb.user:ana"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        replication = ProfileImageReplication(OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun userWithImage(digest: String) = """
        {"_id":"$userId","planetCode":"lite","parentCode":"earth",
         "_attachments":{"img":{"content_type":"image/jpeg","digest":"$digest","data":"AAEC"}}}
    """.trimIndent()

    @Test
    fun copiesImageWhenNotReplicatedYet() {
        server.enqueue(MockResponse().setBody(userWithImage("md5-new")))
        server.enqueue(MockResponse().setResponseCode(404).setBody("{\"error\":\"not_found\"}"))
        server.enqueue(MockResponse().setResponseCode(201).setBody("{\"ok\":true}"))

        assertTrue(replication.replicate(server.url("/").toString(), credentials, null, userId))

        assertEquals("/db/_users/$userId?attachments=true", server.takeRequest().path)
        assertEquals("/db/attachments/$userId@lite", server.takeRequest().path)
        val write = server.takeRequest()
        assertEquals("PUT", write.method)
        assertEquals("/db/attachments/$userId@lite", write.path)
        val body = JSONObject(write.body.readUtf8())
        assertEquals("$userId@lite", body.getString("_id"))
        assertEquals(userId, body.getString("userId"))
        assertEquals("lite", body.getString("planetCode"))
        assertEquals("earth", body.getString("parentCode"))
        assertFalse(body.has("_rev"))
        assertEquals("AAEC", body.getJSONObject("_attachments").getJSONObject("img").getString("data"))
    }

    @Test
    fun updatesReplicatedImageWhenDigestChanged() {
        server.enqueue(MockResponse().setBody(userWithImage("md5-new")))
        server.enqueue(MockResponse().setBody("""{"_id":"$userId@lite","_rev":"3-x","_attachments":{"img":{"digest":"md5-old","stub":true}}}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("{\"ok\":true}"))

        assertTrue(replication.replicate(server.url("/").toString(), credentials, null, userId))

        server.takeRequest()
        server.takeRequest()
        assertEquals("3-x", JSONObject(server.takeRequest().body.readUtf8()).getString("_rev"))
    }

    @Test
    fun skipsWhenImageAlreadyReplicated() {
        server.enqueue(MockResponse().setBody(userWithImage("md5-same")))
        server.enqueue(MockResponse().setBody("""{"_id":"$userId@lite","_rev":"1-x","_attachments":{"img":{"digest":"md5-same","stub":true}}}"""))

        assertFalse(replication.replicate(server.url("/").toString(), credentials, null, userId))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun skipsWhenUserHasNoImage() {
        server.enqueue(MockResponse().setBody("""{"_id":"$userId","planetCode":"lite"}"""))

        assertFalse(replication.replicate(server.url("/").toString(), credentials, null, userId))
        assertEquals(1, server.requestCount)
    }
}
