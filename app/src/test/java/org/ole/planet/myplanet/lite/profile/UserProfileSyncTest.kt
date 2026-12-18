package org.ole.planet.myplanet.lite.profile

import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class UserProfileSyncTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var mockDatabase: UserProfileDatabase
    private lateinit var userProfileSync: UserProfileSync

    @Before
    fun setUp() {
        mockWebServer = MockWebServer()
        mockWebServer.start()
        okHttpClient = OkHttpClient()
        mockDatabase = mock()
        userProfileSync = UserProfileSync(okHttpClient, mockDatabase)
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun `refreshProfile with empty server base URL returns false`() = runTest {
        val result = userProfileSync.refreshProfile("   ", "testuser", null)
        assertFalse(result)
    }

    @Test
    fun `refreshProfile with failing network request returns false`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        val baseUrl = mockWebServer.url("/").toString()

        val result = userProfileSync.refreshProfile(baseUrl, "testuser", "my_cookie")

        assertFalse(result)
        val request = mockWebServer.takeRequest()
        assertEquals("/db/_users/org.couchdb.user:testuser", request.path)
        assertEquals("my_cookie", request.getHeader("Cookie"))
    }

    @Test
    fun `refreshProfile with empty body returns false`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val baseUrl = mockWebServer.url("/").toString()

        val result = userProfileSync.refreshProfile(baseUrl, "testuser", null)

        assertFalse(result)
    }

    @Test
    fun `refreshProfile with valid profile and no avatar saves to database and returns true`() = runTest {
        val jsonResponse = """
            {
                "name": "testuser",
                "firstName": "Test",
                "lastName": "User",
                "email": "test@example.com",
                "isUserAdmin": true,
                "_rev": "1-abc"
            }
        """.trimIndent()

        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(jsonResponse))
        val baseUrl = mockWebServer.url("/").toString()

        val result = userProfileSync.refreshProfile(baseUrl, "testuser", "my_cookie")

        assertTrue(result)

        val captor = argumentCaptor<UserProfile>()
        verify(mockDatabase).saveProfile(captor.capture())

        val savedProfile = captor.firstValue
        assertEquals("testuser", savedProfile.username)
        assertEquals("Test", savedProfile.firstName)
        assertEquals("User", savedProfile.lastName)
        assertEquals("test@example.com", savedProfile.email)
        assertTrue(savedProfile.isUserAdmin)
        assertEquals("1-abc", savedProfile.revision)
        assertNull(savedProfile.avatarImage)
    }

    @Test
    fun `refreshProfile with valid profile and avatar fetches avatar and saves to database`() = runTest {
        val jsonResponse = """
            {
                "name": "avataruser",
                "_attachments": {
                    "img": {
                        "content_type": "image/jpeg",
                        "length": 100
                    }
                }
            }
        """.trimIndent()

        val avatarBytes = byteArrayOf(1, 2, 3, 4, 5)

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/db/_users/org.couchdb.user:avataruser" -> {
                        MockResponse().setResponseCode(200).setBody(jsonResponse)
                    }
                    "/db/_users/org.couchdb.user:avataruser/img" -> {
                        // Check that cookie was passed
                        assertEquals("cookie123", request.getHeader("Cookie"))
                        MockResponse().setResponseCode(200).setBody(okio.Buffer().write(avatarBytes))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        mockWebServer.dispatcher = dispatcher
        val baseUrl = mockWebServer.url("/").toString()

        val result = userProfileSync.refreshProfile(baseUrl, "avataruser", "cookie123")

        assertTrue(result)

        val captor = argumentCaptor<UserProfile>()
        verify(mockDatabase).saveProfile(captor.capture())

        val savedProfile = captor.firstValue
        assertEquals("avataruser", savedProfile.username)
        assertNotNull(savedProfile.avatarImage)
        assertTrue(savedProfile.avatarImage!!.contentEquals(avatarBytes))

        assertEquals(2, mockWebServer.requestCount)
    }

    @Test
    fun `refreshProfile with valid profile and avatar but avatar fetch fails saves profile without avatar`() = runTest {
         val jsonResponse = """
            {
                "name": "avataruser_fail",
                "_attachments": {
                    "img": {
                        "content_type": "image/jpeg",
                        "length": 100
                    }
                }
            }
        """.trimIndent()

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/db/_users/org.couchdb.user:avataruser_fail" -> {
                        MockResponse().setResponseCode(200).setBody(jsonResponse)
                    }
                    "/db/_users/org.couchdb.user:avataruser_fail/img" -> {
                        MockResponse().setResponseCode(404) // Failed fetch
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        mockWebServer.dispatcher = dispatcher
        val baseUrl = mockWebServer.url("/").toString()

        val result = userProfileSync.refreshProfile(baseUrl, "avataruser_fail", null)

        assertTrue(result)

        val captor = argumentCaptor<UserProfile>()
        verify(mockDatabase).saveProfile(captor.capture())

        val savedProfile = captor.firstValue
        assertEquals("avataruser_fail", savedProfile.username)
        assertNull(savedProfile.avatarImage) // Avatar fetch failed, should be null
    }

    @Test
    fun `refreshProfile with mocked OkHttpClient unsuccessful response returns false`() = runTest {
        val mockClient: OkHttpClient = mock()
        val mockCall: okhttp3.Call = mock()
        val mockResponse = okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("http://localhost").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(500)
            .message("Server Error")
            .build()

        org.mockito.kotlin.whenever(mockClient.newCall(org.mockito.kotlin.any())).thenReturn(mockCall)
        org.mockito.kotlin.whenever(mockCall.execute()).thenReturn(mockResponse)

        val sync = UserProfileSync(mockClient, mockDatabase)
        val result = sync.refreshProfile("http://localhost", "testuser", null)

        assertFalse(result)
    }

    @Test
    fun `refreshProfile with exception returns false`() = runTest {
        val failingClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                throw IOException("Network error")
            }
            .build()
        val failingSync = UserProfileSync(failingClient, mockDatabase)

        val result = failingSync.refreshProfile("http://localhost", "testuser", null)
        assertFalse(result)
    }

    @Test
    fun `refreshProfile with invalid JSON returns false`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("invalid_json"))
        val baseUrl = mockWebServer.url("/").toString()

        val result = userProfileSync.refreshProfile(baseUrl, "testuser", null)

        assertFalse(result)
    }

    @Test
    fun `refreshProfile with database exception returns false`() = runTest {
        val jsonResponse = """
            {
                "name": "testuser",
                "firstName": "Test"
            }
        """.trimIndent()

        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(jsonResponse))
        val baseUrl = mockWebServer.url("/").toString()

        org.mockito.kotlin.whenever(mockDatabase.saveProfile(org.mockito.kotlin.any())).thenThrow(RuntimeException("Database error"))

        val result = userProfileSync.refreshProfile(baseUrl, "testuser", null)

        assertFalse(result)
    }

    @Test
    fun `refreshProfile with valid profile and avatar but avatar fetch throws exception saves profile without avatar`() = runTest {
        val jsonResponse = """
            {
                "name": "avataruser_throw",
                "_attachments": {
                    "img": {
                        "content_type": "image/jpeg",
                        "length": 100
                    }
                }
            }
        """.trimIndent()

        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody(jsonResponse))
        val baseUrl = mockWebServer.url("/").toString()

        val failingClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().url.encodedPath.endsWith("/img")) {
                    throw IOException("Avatar fetch error")
                }
                chain.proceed(chain.request())
            }
            .build()
        val customSync = UserProfileSync(failingClient, mockDatabase)

        val result = customSync.refreshProfile(baseUrl, "avataruser_throw", null)

        assertTrue(result)

        val captor = argumentCaptor<UserProfile>()
        verify(mockDatabase).saveProfile(captor.capture())

        val savedProfile = captor.firstValue
        assertEquals("avataruser_throw", savedProfile.username)
        assertNull(savedProfile.avatarImage)
    }

    @Test
    fun `validateSession returns VALID when session belongs to the user`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200).setBody("{\"ok\":true,\"userCtx\":{\"name\":\"testuser\",\"roles\":[]}}"),
        )
        val baseUrl = mockWebServer.url("/").toString()

        val result = userProfileSync.validateSession(baseUrl, "testuser", "my_cookie")

        assertEquals(UserProfileSync.SessionStatus.VALID, result)
        val request = mockWebServer.takeRequest()
        assertEquals("/db/_session", request.path)
        assertEquals("my_cookie", request.getHeader("Cookie"))
    }

    @Test
    fun `validateSession returns INVALID when session has expired`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200).setBody("{\"ok\":true,\"userCtx\":{\"name\":null,\"roles\":[]}}"),
        )
        val baseUrl = mockWebServer.url("/").toString()

        assertEquals(UserProfileSync.SessionStatus.INVALID, userProfileSync.validateSession(baseUrl, "testuser", "my_cookie"))
    }

    @Test
    fun `validateSession returns INVALID when session belongs to another user`() = runTest {
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200).setBody("{\"ok\":true,\"userCtx\":{\"name\":\"other\",\"roles\":[]}}"),
        )
        val baseUrl = mockWebServer.url("/").toString()

        assertEquals(UserProfileSync.SessionStatus.INVALID, userProfileSync.validateSession(baseUrl, "testuser", "my_cookie"))
    }

    @Test
    fun `validateSession returns INVALID on 401 or without a cookie`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        val baseUrl = mockWebServer.url("/").toString()

        assertEquals(UserProfileSync.SessionStatus.INVALID, userProfileSync.validateSession(baseUrl, "testuser", "my_cookie"))
        assertEquals(UserProfileSync.SessionStatus.INVALID, userProfileSync.validateSession(baseUrl, "testuser", "  "))
    }

    @Test
    fun `validateSession returns UNREACHABLE on server error or disconnect`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(500))
        val baseUrl = mockWebServer.url("/").toString()

        assertEquals(UserProfileSync.SessionStatus.UNREACHABLE, userProfileSync.validateSession(baseUrl, "testuser", "my_cookie"))
        // Port 1 refuses connections, like a server that is down.
        assertEquals(UserProfileSync.SessionStatus.UNREACHABLE, userProfileSync.validateSession("http://127.0.0.1:1/", "testuser", "my_cookie"))
    }

    @Test
    fun `validateSession returns UNKNOWN on unreadable response`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("not json"))
        val baseUrl = mockWebServer.url("/").toString()

        assertEquals(UserProfileSync.SessionStatus.UNKNOWN, userProfileSync.validateSession(baseUrl, "testuser", "my_cookie"))
    }

    private fun avatarProfileJson(digest: String) =
        """{"name":"avataruser","_attachments":{"img":{"content_type":"image/jpeg","length":5,"digest":"$digest"}}}"""

    private fun cachedProfile(rawDocument: String, avatar: ByteArray) =
        UserProfile(
            username = "avataruser",
            firstName = null,
            middleName = null,
            lastName = null,
            email = null,
            language = null,
            phoneNumber = null,
            birthDate = null,
            gender = null,
            level = null,
            avatarImage = avatar,
            revision = null,
            derivedKey = null,
            rawDocument = rawDocument,
            isUserAdmin = false,
        )

    private fun serveAvatarProfile(document: String, avatar: ByteArray) {
        mockWebServer.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.path) {
                        "/db/_users/org.couchdb.user:avataruser" -> MockResponse().setResponseCode(200).setBody(document)
                        "/db/_users/org.couchdb.user:avataruser/img" ->
                            MockResponse().setResponseCode(200).setBody(okio.Buffer().write(avatar))
                        else -> MockResponse().setResponseCode(404)
                    }
            }
    }

    @Test
    fun `refreshProfile reuses cached avatar when digest is unchanged`() = runTest {
        val cachedAvatar = byteArrayOf(9, 9, 9)
        whenever(mockDatabase.getProfile()).thenReturn(cachedProfile(avatarProfileJson("md5-same"), cachedAvatar))
        serveAvatarProfile(avatarProfileJson("md5-same"), byteArrayOf(1, 2, 3, 4, 5))

        val result = userProfileSync.refreshProfile(mockWebServer.url("/").toString(), "avataruser", "cookie")

        assertTrue(result)
        assertEquals("Avatar should not be downloaded again", 1, mockWebServer.requestCount)
        val captor = argumentCaptor<UserProfile>()
        verify(mockDatabase).saveProfile(captor.capture())
        assertTrue(captor.firstValue.avatarImage!!.contentEquals(cachedAvatar))
    }

    @Test
    fun `refreshProfile downloads avatar when digest has changed`() = runTest {
        val newAvatar = byteArrayOf(1, 2, 3, 4, 5)
        whenever(mockDatabase.getProfile()).thenReturn(cachedProfile(avatarProfileJson("md5-old"), byteArrayOf(9, 9, 9)))
        serveAvatarProfile(avatarProfileJson("md5-new"), newAvatar)

        val result = userProfileSync.refreshProfile(mockWebServer.url("/").toString(), "avataruser", "cookie")

        assertTrue(result)
        assertEquals(2, mockWebServer.requestCount)
        val captor = argumentCaptor<UserProfile>()
        verify(mockDatabase).saveProfile(captor.capture())
        assertTrue(captor.firstValue.avatarImage!!.contentEquals(newAvatar))
    }

    @Test
    fun `clearProfile calls database clearProfile`() = runTest {
        userProfileSync.clearProfile()
        verify(mockDatabase).clearProfile()
    }

    @Test
    fun `refreshProfile with server disconnect returns false`() = runTest {
        mockWebServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        val baseUrl = mockWebServer.url("/").toString()
        val result = userProfileSync.refreshProfile(baseUrl, "testuser", null)
        assertFalse(result)
    }

    @Test
    fun `refreshProfile with avatar server disconnect returns profile without avatar`() = runTest {
        val jsonResponse = """
            {
                "name": "avataruser_disconnect",
                "_attachments": {
                    "img": {
                        "content_type": "image/jpeg",
                        "length": 100
                    }
                }
            }
        """.trimIndent()

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/db/_users/org.couchdb.user:avataruser_disconnect" -> {
                        MockResponse().setResponseCode(200).setBody(jsonResponse)
                    }
                    "/db/_users/org.couchdb.user:avataruser_disconnect/img" -> {
                        MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        mockWebServer.dispatcher = dispatcher
        val baseUrl = mockWebServer.url("/").toString()

        val result = userProfileSync.refreshProfile(baseUrl, "avataruser_disconnect", null)

        assertTrue(result)

        val captor = argumentCaptor<UserProfile>()
        verify(mockDatabase).saveProfile(captor.capture())

        assertNull(captor.firstValue.avatarImage)
    }

    @Test
    fun `refreshProfile with blank cookie does not add cookie header`() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val baseUrl = mockWebServer.url("/").toString()

        userProfileSync.refreshProfile(baseUrl, "testuser", "   ")

        val request = mockWebServer.takeRequest()
        assertNull(request.getHeader("Cookie"))
    }
}
