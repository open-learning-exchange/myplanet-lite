package org.ole.planet.myplanet.lite.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class TeamActivityLoggerTest {
    @Test
    fun buildDocument_matchesPlanetTeamActivity() {
        val visit = TeamVisit("team-1", "Team One", "local", "planet-a", "planet-a", "earth")
        val doc = TeamActivityLogger.buildDocument("ana", visit, 500L, "Pixel")
        assertEquals("team-1", doc.getString("teamId"))
        assertEquals("Team One", doc.getString("title"))
        assertEquals("ana", doc.getString("user"))
        assertEquals("teamVisit", doc.getString("type"))
        assertEquals("local", doc.getString("teamType"))
        assertEquals("planet-a", doc.getString("teamPlanetCode"))
        assertEquals(500L, doc.getLong("time"))
        assertEquals("planet-a", doc.getString("createdOn"))
        assertEquals("earth", doc.getString("parentCode"))
        assertEquals("myplanet-lite", doc.getString("app"))
    }
}
