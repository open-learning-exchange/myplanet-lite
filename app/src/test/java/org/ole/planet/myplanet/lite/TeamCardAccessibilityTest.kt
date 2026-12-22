package org.ole.planet.myplanet.lite

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.testing.launchFragmentInContainer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.dashboard.MembershipDocument
import org.ole.planet.myplanet.lite.dashboard.TeamDocument
import org.ole.planet.myplanet.lite.util.FakeSharedPreferences
import org.ole.planet.myplanet.lite.util.SecurePreferencesProvider
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TeamCardAccessibilityTest {
    @Before
    fun setUp() {
        SecurePreferencesProvider.injectedPreferences = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        SecurePreferencesProvider.injectedPreferences = null
    }

    @Test
    fun `enterprise cards use enterprise labels`() = withFragment(true) { fragment ->
        val available = fragment.buildTeamCard(team(), emptyMap(), null)
        val joined = fragment.buildTeamCard(team(), emptyMap(), membership())
        assertEquals("Join enterprise", label(available, R.id.teamAction))
        assertEquals("Leave enterprise", label(joined, R.id.teamAction))
        assertEquals("Bookmark enterprise", label(joined, R.id.teamBookmark))
        assertEquals("You are the enterprise leader", label(joined, R.id.teamLeaderBadge))
        assertEquals("Enterprise options", label(joined, R.id.teamManage))
        assertEquals("Enterprise cover image", label(joined, R.id.teamCover))
    }

    @Test
    fun `team cards keep team labels`() = withFragment(false) { fragment ->
        val available = fragment.buildTeamCard(team(), emptyMap(), null)
        val joined = fragment.buildTeamCard(team(), emptyMap(), membership())
        assertEquals("Join team", label(available, R.id.teamAction))
        assertEquals("Leave team", label(joined, R.id.teamAction))
        assertEquals("Bookmark team", label(joined, R.id.teamBookmark))
        assertEquals("You are the team leader", label(joined, R.id.teamLeaderBadge))
        assertEquals("Team options", label(joined, R.id.teamManage))
        assertEquals("Team cover image", label(joined, R.id.teamCover))
    }

    @Test
    fun `finance row menu describes transaction options`() = withFragment(true) { fragment ->
        val row = LayoutInflater.from(fragment.requireActivity())
            .inflate(R.layout.item_enterprise_finance_transaction, FrameLayout(fragment.requireActivity()), false)
        assertEquals("Transaction options", label(row, R.id.financeTransactionActions))
    }

    private fun withFragment(enterprise: Boolean, block: (TeamsFragment) -> Unit) {
        val arguments = Bundle().apply { putBoolean("enterprise_mode", enterprise) }
        launchFragmentInContainer<TeamsFragment>(arguments, R.style.Theme_MyPlanetLite).use { scenario ->
            scenario.onFragment { block(it) }
        }
    }

    private fun label(root: View, id: Int) = root.findViewById<View>(id).contentDescription.toString()

    private fun team() = TeamDocument(
        id = "one", revision = "1", limit = null, status = "active", type = null, teamType = "sync",
        name = "One", teamName = null, planetCode = "planet", teamPlanetCode = "planet",
        description = null, services = null, rules = null, requests = null, createdDate = null,
        createdBy = null, parentCode = null, isPublic = true, memberCount = null, membersCount = null,
        members = null,
    )

    private fun membership() = MembershipDocument(
        id = "membership", revision = "1", teamId = "one", userId = "org.couchdb.user:ana",
        teamPlanetCode = "planet", teamType = "sync", userPlanetCode = "planet",
        docType = "membership", isLeader = false, status = null,
    )
}
