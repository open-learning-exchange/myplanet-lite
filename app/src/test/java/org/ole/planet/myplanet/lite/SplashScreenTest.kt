package org.ole.planet.myplanet.lite

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.auth.AuthResult
import org.ole.planet.myplanet.lite.auth.AuthService
import org.ole.planet.myplanet.lite.auth.UserCredentials
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.profile.UserProfile
import org.ole.planet.myplanet.lite.profile.UserProfileDatabase
import org.ole.planet.myplanet.lite.util.SecurePreferencesProvider
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SplashScreenTest {

    private lateinit var context: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockWebServer: MockWebServer

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        mockPrefs = context.getSharedPreferences("mock_prefs", Context.MODE_PRIVATE)
        SecurePreferencesProvider.injectedPreferences = mockPrefs
        mockPrefs.edit().clear().commit()
        ProfileCredentialsStore.setSessionCredentials(null)
        UserProfileDatabase.getInstance(context).clearProfile()
        AuthDependencies.overrideAuthService(MockAuthService())

        mockWebServer = MockWebServer()
        mockWebServer.start()
    }

    @After
    fun tearDown() {
        ProfileCredentialsStore.setSessionCredentials(null)
        SecurePreferencesProvider.resetForTesting()
        AuthDependencies.resetForTesting()
        UserProfileDatabase.getInstance(context).clearProfile()
        mockWebServer.shutdown()
    }

    @Suppress("DEPRECATION")
    private fun setNetworkState(isOnline: Boolean) {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowConnectivityManager = Shadows.shadowOf(connectivityManager)

        if (isOnline) {
            val networkInfo = org.robolectric.shadows.ShadowNetworkInfo.newInstance(
                android.net.NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI,
                0,
                true,
                android.net.NetworkInfo.State.CONNECTED
            )
            shadowConnectivityManager.setActiveNetworkInfo(networkInfo)

            val capabilities = ShadowNetworkCapabilities.newInstance()
            Shadows.shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

            val activeNetwork = connectivityManager.activeNetwork
            if (activeNetwork != null) {
                shadowConnectivityManager.setNetworkCapabilities(activeNetwork, capabilities)
            } else {
                shadowConnectivityManager.setDefaultNetworkActive(true)
            }
        } else {
            shadowConnectivityManager.setActiveNetworkInfo(null)
            shadowConnectivityManager.setDefaultNetworkActive(false)
        }
    }

    private fun rememberCredentials() {
        mockPrefs
            .edit()
            .putBoolean(MyPlanetLite.KEY_REMEMBER_CREDENTIALS, true)
            .putString(MyPlanetLite.KEY_REMEMBERED_USERNAME, "testuser")
            .putString(ProfileCredentialsStore.getPasswordKey("testuser"), "secret")
            .commit()
    }

    private fun assertUnrememberedSessionRequiresLogin(isOnline: Boolean) {
        val baseUrl = mockWebServer.url("/").toString()
        mockPrefs.edit().putString("server_url", baseUrl).commit()
        val mockAuth = MockAuthService()
        mockAuth.storedToken = "valid_token"
        AuthDependencies.overrideAuthService(mockAuth)
        UserProfileDatabase.getInstance(context).saveProfile(createTestUserProfile())
        setNetworkState(isOnline)
        val launcherIntent =
            Intent(context, SplashScreen::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)

        ActivityScenario.launch<SplashScreen>(launcherIntent).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertEquals(MyPlanetLite::class.java.name, nextIntent?.component?.className)
            assertTrue(mockAuth.isLoggedOut)
            assertNull(UserProfileDatabase.getInstance(context).getProfile())
            assertEquals(0, mockWebServer.requestCount)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun createTestUserProfile(): UserProfile {
        return UserProfile(
            username = "testuser",
            firstName = null,
            middleName = null,
            lastName = null,
            email = null,
            language = null,
            phoneNumber = null,
            birthDate = null,
            gender = null,
            level = null,
            avatarImage = null,
            revision = null,
            derivedKey = null,
            rawDocument = null,
            isUserAdmin = false
        )
    }

    private fun routeRequests(responses: Map<String, MockResponse>) {
        mockWebServer.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    responses[request.requestUrl?.encodedPath] ?: MockResponse().setResponseCode(404)
            }
    }

    private fun profileResponse(): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setBody("{\"_id\":\"org.couchdb.user:testuser\",\"name\":\"testuser\",\"roles\":[]}")

    private fun takeRequestsByPath(count: Int): Map<String, RecordedRequest> =
        (1..count)
            .mapNotNull { mockWebServer.takeRequest(2, TimeUnit.SECONDS) }
            .associateBy { it.requestUrl?.encodedPath.orEmpty() }

    private fun waitForNextIntent(scenario: ActivityScenario<SplashScreen>): Intent? {
        val maxWaitTimeMs = 5000
        val incrementMs = 100
        var totalWaitTime = 0
        var nextIntent: Intent? = null

        while (totalWaitTime < maxWaitTimeMs) {
            Thread.sleep(incrementMs.toLong())
            Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks()

            scenario.onActivity { activity ->
                val shadowActivity = Shadows.shadowOf(activity)
                nextIntent = shadowActivity.nextStartedActivity
            }

            if (nextIntent != null) {
                break
            }
            totalWaitTime += incrementMs
        }
        return nextIntent
    }

    @Test
    fun `test splash screen routes to MyPlanetLite when no server URL is set`() {
        mockPrefs.edit().clear().commit()

        ActivityScenario.launch(SplashScreen::class.java).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertNotNull("Expected nextIntent to not be null", nextIntent)
            assertEquals(MyPlanetLite::class.java.name, nextIntent?.component?.className)
            assertTrue(nextIntent?.getBooleanExtra(MyPlanetLite.EXTRA_ALLOW_AUTO_LOGIN, false) ?: false)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `test splash screen routes to MyPlanetLite when no token is stored`() {
        mockPrefs.edit().putString("server_url", "https://example.com").commit()
        val mockAuth = MockAuthService()
        mockAuth.storedToken = null
        AuthDependencies.overrideAuthService(mockAuth)

        ActivityScenario.launch(SplashScreen::class.java).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertNotNull("Expected nextIntent to not be null", nextIntent)
            assertEquals(MyPlanetLite::class.java.name, nextIntent?.component?.className)
            assertTrue(nextIntent?.getBooleanExtra(MyPlanetLite.EXTRA_ALLOW_AUTO_LOGIN, false) ?: false)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `test splash screen routes to MyPlanetLite when user profile is not found`() {
        mockPrefs.edit().putString("server_url", "https://example.com").commit()
        val mockAuth = MockAuthService()
        mockAuth.storedToken = "valid_token"
        AuthDependencies.overrideAuthService(mockAuth)

        ActivityScenario.launch(SplashScreen::class.java).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertNotNull("Expected nextIntent to not be null", nextIntent)
            assertEquals(MyPlanetLite::class.java.name, nextIntent?.component?.className)
            assertTrue(nextIntent?.getBooleanExtra(MyPlanetLite.EXTRA_ALLOW_AUTO_LOGIN, false) ?: false)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `test splash screen routes to Teams surveys OFFLINE when network is offline`() {
        mockPrefs.edit().putString("server_url", "https://example.com").commit()
        val mockAuth = MockAuthService()
        mockAuth.storedToken = "valid_token"
        AuthDependencies.overrideAuthService(mockAuth)

        UserProfileDatabase.getInstance(context).saveProfile(createTestUserProfile())
        rememberCredentials()
        setNetworkState(false)

        ActivityScenario.launch(SplashScreen::class.java).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertNotNull("Expected nextIntent to not be null for offline", nextIntent)
            assertEquals(TeamsDashboard::class.java.name, nextIntent?.component?.className)
            assertTrue(nextIntent?.getBooleanExtra(TeamsDashboard.EXTRA_OPEN_SURVEYS, false) ?: false)
            assertTrue(nextIntent?.getBooleanExtra(DashboardActivity.EXTRA_OFFLINE_MODE, false) ?: false)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `test splash screen routes to DashboardActivity ONLINE when profile refresh succeeds`() {
        val baseUrl = mockWebServer.url("/").toString()
        mockPrefs.edit().putString("server_url", baseUrl).commit()
        val mockAuth = MockAuthService()
        mockAuth.storedToken = "valid_token"
        AuthDependencies.overrideAuthService(mockAuth)

        UserProfileDatabase.getInstance(context).saveProfile(createTestUserProfile())
        rememberCredentials()
        setNetworkState(true)

        routeRequests(
            mapOf(
                "/db/_session" to MockResponse().setResponseCode(200).setBody("{\"ok\":true,\"userCtx\":{\"name\":\"testuser\",\"roles\":[]}}"),
                "/db/_users/org.couchdb.user:testuser" to profileResponse(),
            ),
        )

        ActivityScenario.launch(SplashScreen::class.java).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertNotNull("Expected nextIntent to not be null for online", nextIntent)
            assertEquals(DashboardActivity::class.java.name, nextIntent?.component?.className)
            assertEquals(false, nextIntent?.getBooleanExtra(DashboardActivity.EXTRA_OFFLINE_MODE, false))

            val requests = takeRequestsByPath(2)
            assertEquals("valid_token", requests["/db/_session"]?.getHeader("Cookie"))
            assertNotNull("Expected background profile refresh", requests["/db/_users/org.couchdb.user:testuser"])
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `test splash screen falls back to full profile refresh when session check is inconclusive`() {
        val baseUrl = mockWebServer.url("/").toString()
        mockPrefs.edit().putString("server_url", baseUrl).commit()
        val mockAuth = MockAuthService()
        mockAuth.storedToken = "valid_token"
        AuthDependencies.overrideAuthService(mockAuth)

        UserProfileDatabase.getInstance(context).saveProfile(createTestUserProfile())
        rememberCredentials()
        setNetworkState(true)

        routeRequests(
            mapOf(
                "/db/_session" to MockResponse().setResponseCode(200).setBody("not json"),
                "/db/_users/org.couchdb.user:testuser" to profileResponse(),
            ),
        )

        ActivityScenario.launch<SplashScreen>(SplashScreen::class.java).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertNotNull("Expected nextIntent to not be null for fallback", nextIntent)
            assertEquals(DashboardActivity::class.java.name, nextIntent?.component?.className)
            assertEquals(false, mockAuth.isLoggedOut)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `test splash screen records login activity when remembered session restores online`() {
        val baseUrl = mockWebServer.url("/").toString()
        val passwordKey = ProfileCredentialsStore.getPasswordKey("testuser")
        mockPrefs
            .edit()
            .putString("server_url", baseUrl)
            .putBoolean(MyPlanetLite.KEY_REMEMBER_CREDENTIALS, true)
            .putString(MyPlanetLite.KEY_REMEMBERED_USERNAME, "testuser")
            .putString(passwordKey, "secret")
            .putString("server_code", "server-1")
            .putString("server_parent_code", "parent-1")
            .putString("device_android_id", "android-1")
            .putString("device_custom_device_name", "Classroom Tablet")
            .commit()
        val mockAuth = MockAuthService()
        mockAuth.storedToken = "AuthSession=test-cookie"
        AuthDependencies.overrideAuthService(mockAuth)

        UserProfileDatabase.getInstance(context).saveProfile(createTestUserProfile())
        setNetworkState(true)

        routeRequests(
            mapOf(
                "/db/_session" to MockResponse().setResponseCode(200).setBody("{\"ok\":true,\"userCtx\":{\"name\":\"testuser\",\"roles\":[]}}"),
                "/db/_users/org.couchdb.user:testuser" to profileResponse(),
                "/db/login_activities" to MockResponse().setResponseCode(201).setBody("{\"ok\":true}"),
            ),
        )

        ActivityScenario.launch<SplashScreen>(SplashScreen::class.java).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertNotNull("Expected nextIntent to not be null for online", nextIntent)
            assertEquals(DashboardActivity::class.java.name, nextIntent?.component?.className)

            val requests = takeRequestsByPath(3)
            assertNotNull(requests["/db/_session"])
            assertNotNull(requests["/db/_users/org.couchdb.user:testuser"])
            val activityRequest = requests["/db/login_activities"]
            assertNotNull("Expected login activity request", activityRequest)
            assertEquals("POST", activityRequest?.method)
            assertEquals("/db/login_activities", activityRequest?.requestUrl?.encodedPath)
            assertEquals("AuthSession=test-cookie", activityRequest?.getHeader("Cookie"))

            val payload = JSONObject(activityRequest?.body?.readUtf8().orEmpty())
            assertEquals("testuser", payload.getString("user"))
            assertEquals("login", payload.getString("type"))
            assertEquals(0, payload.getInt("logoutTime"))
            assertEquals("server-1", payload.getString("createdOn"))
            assertEquals("parent-1", payload.getString("parentCode"))
            assertEquals("android-1", payload.getString("androidId"))
            assertEquals("myplanet-lite", payload.getString("app"))
            assertTrue(payload.getString("customDeviceName").isNotBlank())
            assertTrue(payload.get("loginTime") is Number)

            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `test splash screen ends unremembered session when online`() {
        assertUnrememberedSessionRequiresLogin(isOnline = true)
    }

    @Test
    fun `test splash screen ends unremembered session when offline`() {
        assertUnrememberedSessionRequiresLogin(isOnline = false)
    }

    @Test
    fun `test splash screen ends unremembered session when reopened from launcher`() {
        ProfileCredentialsStore.setSessionCredentials(StoredCredentials("testuser", "secret"))

        assertUnrememberedSessionRequiresLogin(isOnline = true)

        assertNull(ProfileCredentialsStore.getStoredCredentials(context))
    }

    @Test
    fun `test splash screen keeps unremembered session when opened from inside the app`() {
        val baseUrl = mockWebServer.url("/").toString()
        mockPrefs.edit().putString("server_url", baseUrl).commit()
        ProfileCredentialsStore.setSessionCredentials(StoredCredentials("testuser", "secret"))
        val mockAuth = MockAuthService()
        mockAuth.storedToken = "valid_token"
        AuthDependencies.overrideAuthService(mockAuth)
        UserProfileDatabase.getInstance(context).saveProfile(createTestUserProfile())
        setNetworkState(true)
        routeRequests(
            mapOf(
                "/db/_session" to MockResponse().setResponseCode(200).setBody("{\"ok\":true,\"userCtx\":{\"name\":\"testuser\",\"roles\":[]}}"),
                "/db/_users/org.couchdb.user:testuser" to profileResponse(),
            ),
        )

        ActivityScenario.launch<SplashScreen>(Intent(context, SplashScreen::class.java)).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertEquals(DashboardActivity::class.java.name, nextIntent?.component?.className)
            assertEquals(false, mockAuth.isLoggedOut)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `test splash screen routes to MyPlanetLite when session is rejected`() {
        val baseUrl = mockWebServer.url("/").toString()
        mockPrefs.edit().putString("server_url", baseUrl).commit()
        val mockAuth = MockAuthService()
        mockAuth.storedToken = "valid_token"
        AuthDependencies.overrideAuthService(mockAuth)

        UserProfileDatabase.getInstance(context).saveProfile(createTestUserProfile())
        rememberCredentials()
        setNetworkState(true)

        mockWebServer.enqueue(MockResponse().setResponseCode(401))

        ActivityScenario.launch<SplashScreen>(SplashScreen::class.java).use { scenario ->
            val nextIntent = waitForNextIntent(scenario)
            assertNotNull("Expected nextIntent to not be null for failed refresh", nextIntent)
            assertEquals(MyPlanetLite::class.java.name, nextIntent?.component?.className)
            assertTrue(nextIntent?.getBooleanExtra(MyPlanetLite.EXTRA_ALLOW_AUTO_LOGIN, false) ?: false)
            assertTrue(mockAuth.isLoggedOut)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }
}

class MockAuthService : AuthService {
    var storedToken: String? = null
    var isLoggedOut = false

    override suspend fun authenticate(baseUrl: String, credentials: UserCredentials): AuthResult = AuthResult.Error(null, "Not implemented")
    override suspend fun login(usernameOrEmail: String, password: String): AuthResult = AuthResult.Error(null, "Not implemented")
    override suspend fun getStoredToken(): String? = storedToken
    override suspend fun logout() { isLoggedOut = true }
}
