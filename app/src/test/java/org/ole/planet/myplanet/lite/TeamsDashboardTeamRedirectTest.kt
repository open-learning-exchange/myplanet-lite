package org.ole.planet.myplanet.lite

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.dashboard.DashboardTeamSelectionPreferences
import org.ole.planet.myplanet.lite.util.SecurePreferencesProvider
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowToast

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TeamsDashboardTeamRedirectTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sections = mapOf(
        R.id.teamsDashboardHomeIcon to R.id.teamsDashboardVoicesSection,
        R.id.teamsDashboardCalendarIcon to R.id.teamsDashboardCalendarContainer,
        R.id.teamsDashboardSurveysIcon to R.id.teamsDashboardSurveysContainer,
        R.id.teamsDashboardTeamMembersIcon to R.id.teamsDashboardMembersContainer,
        R.id.teamsDashboardCoursesIcon to R.id.teamsDashboardCoursesContainer,
        R.id.teamsDashboardResourcesIcon to R.id.teamsDashboardResourcesContainer,
    )

    @Before
    fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        SecurePreferencesProvider.injectedPreferences =
            context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        setOnline(true)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
        SecurePreferencesProvider.resetForTesting()
    }

    @Test
    fun `every team section goes to team selection without a team`() {
        launch { activity ->
            assertFalse(activity.isOfflineModeActive())
            sections.forEach { (icon, container) ->
                ShadowToast.reset()
                click(activity, icon)
                assertSelectionShown(activity, icon, container)
                assertEquals(
                    context.getString(R.string.dashboard_teams_select_team_hint),
                    ShadowToast.getTextOfLatestToast(),
                )
            }
        }
    }

    @Test
    fun `every team section opens with a selected team`() {
        selectTeam()
        launch { activity ->
            sections.forEach { (icon, container) ->
                click(activity, icon)
                assertSectionShown(activity, icon, container)
            }
            assertNull(ShadowToast.getLatestToast())
        }
    }

    @Test
    fun `offline downloads stay available without a team`() {
        setOnline(false)
        launch { activity ->
            assertTrue(activity.isOfflineModeActive())
            listOf(R.id.teamsDashboardCoursesIcon, R.id.teamsDashboardResourcesIcon).forEach { icon ->
                click(activity, icon)
                assertSectionShown(activity, icon, sections.getValue(icon))
            }
            click(activity, R.id.teamsDashboardTeamMembersIcon)
            assertSelectionShown(activity, R.id.teamsDashboardTeamMembersIcon, R.id.teamsDashboardMembersContainer)
        }
    }

    @Test
    fun `surveys intent goes to team selection without a team`() {
        val intent = Intent(context, TeamsDashboard::class.java)
            .putExtra(TeamsDashboard.EXTRA_OPEN_SURVEYS, true)
            .putExtra(DashboardActivity.EXTRA_OFFLINE_MODE, true)
        launch(intent) { activity ->
            assertSelectionShown(activity, R.id.teamsDashboardSurveysIcon, R.id.teamsDashboardSurveysContainer)
        }
    }

    @Test
    fun `resuming after the team is cleared goes to team selection`() {
        selectTeam()
        ActivityScenario.launch<TeamsDashboard>(TeamsDashboard::class.java).use { scenario ->
            scenario.onActivity { click(it, R.id.teamsDashboardTeamMembersIcon) }
            scenario.moveToState(Lifecycle.State.STARTED)
            DashboardTeamSelectionPreferences.clearSelectedTeam(context)
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.onActivity {
                assertSelectionShown(it, R.id.teamsDashboardTeamMembersIcon, R.id.teamsDashboardMembersContainer)
            }
        }
    }

    @Test
    fun `restored section goes to team selection after the team is cleared`() {
        selectTeam()
        ActivityScenario.launch<TeamsDashboard>(TeamsDashboard::class.java).use { scenario ->
            scenario.onActivity { click(it, R.id.teamsDashboardSurveysIcon) }
            DashboardTeamSelectionPreferences.clearSelectedTeam(context)
            scenario.recreate()
            scenario.onActivity {
                assertSelectionShown(it, R.id.teamsDashboardSurveysIcon, R.id.teamsDashboardSurveysContainer)
            }
        }
    }

    private fun launch(
        intent: Intent = Intent(context, TeamsDashboard::class.java),
        block: (TeamsDashboard) -> Unit,
    ) {
        ActivityScenario.launch<TeamsDashboard>(intent).use { it.onActivity(block) }
    }

    private fun click(activity: TeamsDashboard, icon: Int) {
        activity.findViewById<View>(icon).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertSelectionShown(activity: TeamsDashboard, icon: Int, container: Int) {
        assertSectionShown(activity, R.id.teamsDashboardMyTeamsIcon, R.id.teamsDashboardMyTeamsContainer)
        assertEquals(View.GONE, activity.findViewById<View>(container).visibility)
        assertFalse(activity.findViewById<View>(icon).isSelected)
    }

    private fun assertSectionShown(activity: TeamsDashboard, icon: Int, container: Int) {
        assertEquals(View.VISIBLE, activity.findViewById<View>(container).visibility)
        assertTrue(activity.findViewById<View>(icon).isSelected)
    }

    private fun selectTeam() {
        DashboardTeamSelectionPreferences.setSelectedTeam(context, "team-1", "Team One")
    }

    private fun setOnline(online: Boolean) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = ShadowNetworkCapabilities.newInstance()
        if (online) {
            Shadows.shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        Shadows.shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
    }
}
