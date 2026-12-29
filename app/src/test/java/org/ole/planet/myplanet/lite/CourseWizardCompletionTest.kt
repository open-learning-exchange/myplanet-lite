package org.ole.planet.myplanet.lite

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursePassStore
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseProgressDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyQuestion
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.util.FakeSharedPreferences
import org.ole.planet.myplanet.lite.util.SecurePreferencesProvider
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class CourseWizardCompletionTest {

    private val testDispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        SecurePreferencesProvider.injectedPreferences = FakeSharedPreferences()
        ProfileCredentialsStore.setSessionCredentials(StoredCredentials("learner", "password"))
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
        SecurePreferencesProvider.resetForTesting()
        ProfileCredentialsStore.setSessionCredentials(null)
    }

    @Test
    fun `next needs the exam even when the survey of the step is done`() = runTest(testDispatcher) {
        complete("survey:s1")
        val controller = open(step("Step 1", survey = "s1", exam = "e1"), step("Step 2"))

        clickNext(controller)

        assertEquals("Step 1", title(controller))
        assertTrue(showsRequiredMessage(controller))
    }

    @Test
    fun `finish needs the exam even when the survey of the last step is done`() = runTest(testDispatcher) {
        complete("survey:s1")
        val controller = open(step("Step 1", survey = "s1", exam = "e1"))

        clickNext(controller)

        assertFalse(controller.get().isFinishing)
        assertTrue(showsRequiredMessage(controller))
    }

    @Test
    fun `finish goes back to an earlier incomplete step`() = runTest(testDispatcher) {
        complete("exam:e2")
        val controller = open(step("Step 1", exam = "e1"), step("Step 2", exam = "e2"), startStep = 1)
        assertEquals("Step 2", title(controller))

        clickNext(controller)

        assertFalse(controller.get().isFinishing)
        assertEquals("Step 1", title(controller))
        assertTrue(showsRequiredMessage(controller))
    }

    @Test
    fun `finish closes the course once everything is done`() = runTest(testDispatcher) {
        complete("exam:e1", "survey:s2", "exam:e2")
        val controller = open(step("Step 1", exam = "e1"), step("Step 2", survey = "s2", exam = "e2"), startStep = 1)

        clickNext(controller)

        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun `server submissions count and are kept on the device`() = runTest(testDispatcher) {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody(
                """{"docs":[{"parentId":"e1@course1","status":"complete"},{"parentId":"e2@course1","status":"pending"}]}""",
            ),
        )
        server.start()
        val controller = open(step("Step 1", exam = "e1"), step("Step 2", exam = "e2"), step("Step 3"))
        val activity = controller.get()
        activity.baseUrl = server.url("/").toString()
        activity.cachedProgressDocument = CourseProgressDocument(courseId = "course1", stepNum = 3)

        assertEquals(1, activity.resolveInitialStepIndex(0))
        assertTrue(activity.submissionsVerified)
        assertEquals(setOf("exam:e1"), DashboardCoursePassStore(context, "learner").getCompletedRequirements("course1"))
        server.shutdown()
    }

    @Test
    fun `a failed lookup keeps what the device knows`() = runTest(testDispatcher) {
        complete("exam:e1")
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()
        val controller = open(step("Step 1", exam = "e1"), step("Step 2", exam = "e2"))
        val activity = controller.get()
        activity.baseUrl = server.url("/").toString()

        activity.loadCompletedRequirements()

        assertFalse(activity.submissionsVerified)
        assertEquals(setOf("exam:e1"), activity.completedRequirementKeys.toSet())
        server.shutdown()
    }

    @Test
    fun `opened exam is remembered across recreation`() = runTest(testDispatcher) {
        val controller = open(step("Step 1", exam = "e1"))
        controller.get().pendingRequirement = PendingRequirement(0, "exam:e1")
        val state = Bundle()
        controller.pause().stop().saveInstanceState(state).destroy()

        val restored = Robolectric.buildActivity(CourseWizardActivity::class.java, controller.intent).create(state).get()

        assertEquals(PendingRequirement(0, "exam:e1"), restored.pendingRequirement)
    }

    private fun complete(vararg keys: String) {
        DashboardCoursePassStore(context, "learner").addCompletedRequirements("course1", keys.toList())
    }

    private fun TestScope.open(
        vararg steps: CourseItem.LessonStep,
        startStep: Int = 0,
    ): ActivityController<CourseWizardActivity> {
        val intent = CourseWizardActivity.createIntent(context, "course1", "Course", steps.toList(), startStep)
        val controller = Robolectric.buildActivity(CourseWizardActivity::class.java, intent)
        controller.create().start().resume().visible()
        advanceUntilIdle()
        return controller
    }

    private fun TestScope.clickNext(controller: ActivityController<CourseWizardActivity>) {
        controller.get().findViewById<MaterialButton>(R.id.courseWizardNext).performClick()
        advanceUntilIdle()
        ShadowLooper.idleMainLooper()
    }

    private fun title(controller: ActivityController<CourseWizardActivity>): String =
        controller.get().findViewById<TextView>(R.id.courseWizardStepTitle).text.toString()

    private fun showsRequiredMessage(controller: ActivityController<CourseWizardActivity>): Boolean =
        controller.get().window.decorView.containsText(context.getString(R.string.course_wizard_complete_required_step))

    private fun View.containsText(expected: String): Boolean =
        (this is TextView && text?.toString() == expected) ||
            (this is ViewGroup && (0 until childCount).any { getChildAt(it).containsText(expected) })

    private fun step(
        title: String,
        survey: String? = null,
        exam: String? = null,
    ) = CourseItem.LessonStep(
        title = title,
        description = "",
        mediaTypes = emptyList(),
        survey = survey?.let(::document),
        exam = exam?.let(::document),
    )

    private fun document(id: String) =
        SurveyDocument(id = id, name = id, questions = listOf(SurveyQuestion(body = "Q", type = "input")))
}
