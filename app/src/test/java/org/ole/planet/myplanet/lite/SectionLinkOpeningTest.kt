package org.ole.planet.myplanet.lite

import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.widget.EditText
import androidx.fragment.app.testing.launchFragmentInContainer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.auth.AuthService
import org.ole.planet.myplanet.lite.dashboard.DashboardImagePreviewActivity
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.dashboard.DashboardTeamSelectionPreferences
import org.ole.planet.myplanet.lite.dashboard.DashboardTeamsDependencies
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.profile.UserProfileDatabase
import org.ole.planet.myplanet.lite.util.AppSectionLink
import org.ole.planet.myplanet.lite.util.SecurePreferencesProvider
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], instrumentedPackages = ["androidx.loader.content"])
class SectionLinkOpeningTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val testDispatcher = StandardTestDispatcher()
    private val server = MockWebServer()
    private var isMember = false

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        DashboardTeamsDependencies.resetForTesting()
        UserProfileDatabase.resetForTesting(context)
        ShadowToast.reset()
        val prefs = TeamsFragmentTest.FakeSharedPreferences()
        SecurePreferencesProvider.injectedPreferences = prefs
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setBody(respond(request.path.orEmpty(), request.body.readUtf8()))
        }
        server.start()
        prefs.edit().putString(DashboardServerPreferences.KEY_SERVER_URL, server.url("/").toString()).apply()
        ProfileCredentialsStore.setSessionCredentials(StoredCredentials("ana", "secret"))
        val authService = mock(AuthService::class.java)
        runBlocking { `when`(authService.getStoredToken()).thenReturn("token") }
        AuthDependencies.overrideAuthService(authService)
    }

    @After
    fun tearDown() {
        server.shutdown()
        DashboardTeamsDependencies.resetForTesting()
        ProfileCredentialsStore.setSessionCredentials(null)
        AuthDependencies.resetForTesting()
        SecurePreferencesProvider.resetForTesting()
        Dispatchers.resetMain()
    }

    private fun respond(path: String, body: String): String = when {
        path.contains("shelf") ->
            """{"docs":[{"_id":"org.couchdb.user:ana","courseIds":[${if (isMember) "\"course-1\"" else ""}]}]}"""
        path.contains("courses/_all_docs") && body.contains("course-1") ->
            """{"rows":[{"id":"course-1","doc":{"_id":"course-1","courseTitle":"Water","steps":[]}}]}"""
        path.contains("_all_docs") -> """{"rows":[{"key":"missing","error":"not_found"}]}"""
        path.contains("resources/_find") && body.contains("resource-1") ->
            """{"docs":[{"_id":"resource-1","title":"Map","filename":"map.png","mediaType":"image","_attachments":{"map.png":{"content_type":"image/png"}}}]}"""
        path.contains("teams/_find") && body.contains("membership") && isMember ->
            """{"docs":[{"_id":"m1","_rev":"1","teamId":"team-1","userId":"org.couchdb.user:ana","docType":"membership"}]}"""
        path.contains("teams/_find") && body.contains("\"team-1\"") && body.contains("\$in") ->
            """{"docs":[{"_id":"team-1","name":"Readers","type":"team","status":"active"}]}"""
        else -> """{"docs":[]}"""
    }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(200) {
            testDispatcher.scheduler.advanceUntilIdle()
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(25)
        }
        assertTrue("Condition was not met", condition())
    }

    private fun openCourse(id: String, check: (DashboardCoursePageFragment) -> Unit) {
        val arguments = DashboardCoursePageFragment.newInstance(0).arguments
        launchFragmentInContainer<DashboardCoursePageFragment>(arguments, R.style.Theme_MyPlanetLite).use { scenario ->
            scenario.onFragment { fragment ->
                val link = AppSectionLink(AppSectionLink.Section.COURSES, id)
                fragment.requireActivity().supportFragmentManager
                    .setFragmentResult(link.section.resultKey, link.toResult())
                check(fragment)
            }
        }
    }

    private fun sheet(fragment: DashboardCoursePageFragment) =
        fragment.childFragmentManager.fragments.filterIsInstance<DashboardCourseDetailsBottomSheet>().firstOrNull()

    @Test
    fun `course link shows the course with the option to join`() {
        openCourse("course-1") { fragment ->
            waitUntil { sheet(fragment) != null }
            val arguments = sheet(fragment)!!.requireArguments()
            assertTrue(arguments.keySet().any { arguments.getString(it) == "course-1" })
            assertEquals(false, arguments.getBoolean("arg_is_enrolled", true))
        }
    }

    @Test
    fun `course link shows an enrolled course ready to open`() {
        isMember = true
        openCourse("course-1") { fragment ->
            waitUntil { sheet(fragment) != null }
            assertTrue(sheet(fragment)!!.requireArguments().getBoolean("arg_is_enrolled"))
        }
    }

    @Test
    fun `course link that does not exist shows a message`() {
        openCourse("missing") { fragment ->
            waitUntil { ShadowToast.getTextOfLatestToast() == context.getString(R.string.deep_link_item_not_found) }
            assertNull(sheet(fragment))
        }
    }

    private fun openResource(id: String, check: (DashboardResourcesPageFragment) -> Unit) {
        val arguments = DashboardResourcesPageFragment.newInstance(isTeamResources = false).arguments
        launchFragmentInContainer<DashboardResourcesPageFragment>(arguments, R.style.Theme_MyPlanetLite).use { scenario ->
            scenario.onFragment { fragment ->
                val link = AppSectionLink(AppSectionLink.Section.RESOURCES, id)
                fragment.requireActivity().supportFragmentManager
                    .setFragmentResult(link.section.resultKey, link.toResult())
                check(fragment)
            }
        }
    }

    @Test
    fun `resource link opens the viewer`() {
        openResource("resource-1") { fragment ->
            var opened: String? = null
            waitUntil {
                opened = opened ?: shadowOf(fragment.requireActivity()).nextStartedActivity?.component?.className
                opened != null
            }
            assertEquals(DashboardImagePreviewActivity::class.java.name, opened)
        }
    }

    @Test
    fun `resource link that does not exist shows a message`() {
        openResource("missing") {
            waitUntil { ShadowToast.getTextOfLatestToast() == context.getString(R.string.deep_link_item_not_found) }
        }
    }

    private fun openTeam(id: String, check: (TeamsFragment) -> Unit) {
        val arguments = Bundle().apply { putString(TeamsFragment.ARG_LINKED_TEAM_ID, id) }
        launchFragmentInContainer<TeamsFragment>(arguments, R.style.Theme_MyPlanetLite).use { scenario ->
            scenario.onFragment { check(it) }
        }
    }

    @Test
    fun `team link selects a team the user belongs to`() {
        isMember = true
        openTeam("team-1") { fragment ->
            waitUntil { DashboardTeamSelectionPreferences.getSelectedTeamId(context) == "team-1" }
            assertNull(fragment.arguments?.getString(TeamsFragment.ARG_LINKED_TEAM_ID))
        }
    }

    @Test
    fun `team link shows a team the user has not joined`() {
        openTeam("team-1") { fragment ->
            val search = fragment.requireView().findViewById<EditText>(R.id.teamsSearchInput)
            waitUntil { search.text.toString() == "Readers" }
            assertNull(DashboardTeamSelectionPreferences.getSelectedTeamId(context))
        }
    }

    @Test
    fun `team link that does not exist shows a message`() {
        openTeam("missing") {
            waitUntil { ShadowToast.getTextOfLatestToast() == context.getString(R.string.deep_link_item_not_found) }
            assertEquals(null, DashboardTeamSelectionPreferences.getSelectedTeamId(context))
        }
    }
}
