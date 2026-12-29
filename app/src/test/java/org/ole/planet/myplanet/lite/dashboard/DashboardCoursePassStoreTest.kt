package org.ole.planet.myplanet.lite.dashboard

import android.content.Context
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.ole.planet.myplanet.lite.util.FakeSharedPreferences
import org.ole.planet.myplanet.lite.util.SecurePreferencesProvider

class DashboardCoursePassStoreTest {

    private val context = mockk<Context>(relaxed = true)

    @Before
    fun setUp() {
        SecurePreferencesProvider.injectedPreferences = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        SecurePreferencesProvider.resetForTesting()
    }

    @Test
    fun `known passes accumulate and are never taken away`() {
        val store = DashboardCoursePassStore(context, "learner")

        store.addPassedSteps("course1", listOf(2))
        store.addPassedSteps("course1", listOf(4))
        store.addPassedSteps("course1", emptyList())

        assertEquals(setOf(2, 4), store.getPassedSteps("course1"))
        assertTrue(store.getPassedSteps("course2").isEmpty())
    }

    @Test
    fun `passes are kept per learner`() {
        DashboardCoursePassStore(context, "learner").addPassedSteps("course1", listOf(2))

        assertTrue(DashboardCoursePassStore(context, "other").getPassedSteps("course1").isEmpty())
    }

    @Test
    fun `completed requirements accumulate per learner and course`() {
        DashboardCoursePassStore(context, "learner").addCompletedRequirements("course1", listOf("exam:a"))
        DashboardCoursePassStore(context, "learner").addCompletedRequirements("course1", listOf("survey:b", ""))

        val reopened = DashboardCoursePassStore(context, "learner")
        assertEquals(setOf("exam:a", "survey:b"), reopened.getCompletedRequirements("course1"))
        assertTrue(reopened.getCompletedRequirements("course2").isEmpty())
        assertTrue(reopened.getPassedSteps("course1").isEmpty())
        assertTrue(DashboardCoursePassStore(context, "other").getCompletedRequirements("course1").isEmpty())
    }

}
