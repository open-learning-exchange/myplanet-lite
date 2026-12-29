package org.ole.planet.myplanet.lite

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseProgressDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyQuestion
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.util.FakeSharedPreferences
import org.ole.planet.myplanet.lite.util.SecurePreferencesProvider
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
class CourseWizardActivityTest {

    private val testDispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        val mockPrefs = mockk<SharedPreferences>(relaxed = true)
        SecurePreferencesProvider.injectedPreferences = mockPrefs
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
        SecurePreferencesProvider.resetForTesting()
        ProfileCredentialsStore.setSessionCredentials(null)
        unmockkAll()
    }

    @Test
    fun `activity finishes when launched without steps`() = runTest(testDispatcher) {
        val controller = Robolectric.buildActivity(CourseWizardActivity::class.java)
        val activity = controller.create().get()

        assertTrue(activity.isFinishing)
        controller.pause().stop().destroy()
    }

    @Test
    fun `activity doesn't finish when launched with steps`() = runTest(testDispatcher) {
        val courseId = "course1"
        val courseTitle = "Test Course"
        val startStep = 0
        val steps = listOf(
            CourseItem.LessonStep(
                title = "Step 1",
                description = "Desc 1",
                mediaTypes = emptyList(),
                resources = emptyList(),
                exam = null,
                survey = null
            )
        )

        val intent = CourseWizardActivity.createIntent(context, courseId, courseTitle, steps, startStep)

        val controller = Robolectric.buildActivity(CourseWizardActivity::class.java, intent)
        val activity = controller.create().get()

        assertFalse(activity.isFinishing)
        controller.pause().stop().destroy()
    }

    @Test
    fun `large course opens from a file and survives recreation`() = runTest(testDispatcher) {
        ProfileCredentialsStore.setSessionCredentials(StoredCredentials("user", "password"))
        val intent = createCourseIntent(largeCourseSteps())

        assertFalse(intent.hasExtra("extra_steps"))
        assertTrue(intent.parcelSize() < 100 * 1024)

        val controller = Robolectric.buildActivity(CourseWizardActivity::class.java, intent)
        controller.create().start().resume().visible()
        advanceUntilIdle()
        assertEquals("Step 1", controller.get().findViewById<TextView>(R.id.courseWizardStepTitle).text.toString())

        controller.recreate()
        advanceUntilIdle()

        val recreated = controller.get()
        assertFalse(recreated.isFinishing)
        assertEquals(8, recreated.steps.size)
        assertEquals("Step 1", recreated.findViewById<TextView>(R.id.courseWizardStepTitle).text.toString())
        controller.pause().stop().destroy()
    }

    @Test
    fun `small course keeps its steps in the intent`() {
        val intent = createCourseIntent(listOf(lessonStep(title = "Step 1")))

        assertTrue(intent.hasExtra("extra_steps"))
        assertFalse(intent.hasExtra("extra_steps_file"))
    }

    @Test
    fun `steps file is deleted once the course is finished`() = runTest(testDispatcher) {
        val intent = createCourseIntent(largeCourseSteps())
        val file = File(File(context.noBackupFilesDir, "course_wizard_steps"), intent.getStringExtra("extra_steps_file")!!)
        val controller = Robolectric.buildActivity(CourseWizardActivity::class.java, intent)
        val activity = controller.create().start().resume().get()
        assertTrue(file.exists())

        activity.finish()
        controller.pause().stop().destroy()

        assertFalse(file.exists())
    }

    @Test
    fun `next shows snackbar and stays on current step when exam is incomplete`() = runTest(testDispatcher) {
        val controller = Robolectric.buildActivity(
            CourseWizardActivity::class.java,
            createCourseIntent(
                listOf(
                    lessonStep(
                        title = "Step 1",
                        exam = requiredSurveyDocument("exam1")
                    ),
                    lessonStep(title = "Step 2")
                )
            )
        )
        val activity = controller.create().start().resume().visible().get()
        advanceUntilIdle()

        activity.findViewById<MaterialButton>(R.id.courseWizardNext).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals("Step 1", activity.findViewById<TextView>(R.id.courseWizardStepTitle).text.toString())
        assertTrue(
            activity.window.decorView.containsText(
                activity.getString(R.string.course_wizard_complete_required_step)
            )
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun `next shows snackbar and stays on current step when survey is incomplete`() = runTest(testDispatcher) {
        val controller = Robolectric.buildActivity(
            CourseWizardActivity::class.java,
            createCourseIntent(
                listOf(
                    lessonStep(
                        title = "Step 1",
                        survey = requiredSurveyDocument("survey1")
                    ),
                    lessonStep(title = "Step 2")
                )
            )
        )
        val activity = controller.create().start().resume().visible().get()
        advanceUntilIdle()

        activity.findViewById<MaterialButton>(R.id.courseWizardNext).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals("Step 1", activity.findViewById<TextView>(R.id.courseWizardStepTitle).text.toString())
        assertTrue(
            activity.window.decorView.containsText(
                activity.getString(R.string.course_wizard_complete_required_step)
            )
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun `next shows pass message and stays when the exam pass isn't saved`() = runTest(testDispatcher) {
        val controller = Robolectric.buildActivity(
            CourseWizardActivity::class.java,
            createCourseIntent(
                listOf(
                    lessonStep(title = "Step 1", exam = requiredSurveyDocument("exam1"), passingRequired = true),
                    lessonStep(title = "Step 2")
                )
            )
        )
        val activity = controller.create().start().resume().visible().get()
        advanceUntilIdle()

        activity.findViewById<MaterialButton>(R.id.courseWizardNext).performClick()
        advanceUntilIdle()
        ShadowLooper.idleMainLooper()

        assertEquals("Step 1", activity.findViewById<TextView>(R.id.courseWizardStepTitle).text.toString())
        assertTrue(
            activity.window.decorView.containsText(
                activity.getString(R.string.course_wizard_pass_exam_to_continue)
            )
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun `next moves on once the exam pass is saved`() = runTest(testDispatcher) {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("passed:course1", "1").apply()
        SecurePreferencesProvider.injectedPreferences = prefs
        val controller = Robolectric.buildActivity(
            CourseWizardActivity::class.java,
            createCourseIntent(
                listOf(
                    lessonStep(title = "Step 1", exam = requiredSurveyDocument("exam1"), passingRequired = true),
                    lessonStep(title = "Step 2")
                )
            )
        )
        val activity = controller.create().start().resume().visible().get()
        advanceUntilIdle()

        activity.findViewById<MaterialButton>(R.id.courseWizardNext).performClick()
        advanceUntilIdle()
        ShadowLooper.idleMainLooper()

        assertEquals("Step 2", activity.findViewById<TextView>(R.id.courseWizardStepTitle).text.toString())
        controller.pause().stop().destroy()
    }

    @Test
    fun `finish shows pass message on a last step whose exam must be passed`() = runTest(testDispatcher) {
        val controller = Robolectric.buildActivity(
            CourseWizardActivity::class.java,
            createCourseIntent(
                listOf(
                    lessonStep(title = "Step 1", exam = requiredSurveyDocument("exam1"), passingRequired = true)
                )
            )
        )
        val activity = controller.create().start().resume().visible().get()
        advanceUntilIdle()

        activity.findViewById<MaterialButton>(R.id.courseWizardNext).performClick()
        advanceUntilIdle()
        ShadowLooper.idleMainLooper()

        assertFalse(activity.isFinishing)
        assertTrue(
            activity.window.decorView.containsText(
                activity.getString(R.string.course_wizard_pass_exam_to_finish)
            )
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun `opening past an unpassed required exam starts at that exam's step`() = runTest(testDispatcher) {
        val controller = Robolectric.buildActivity(
            CourseWizardActivity::class.java,
            createCourseIntent(gatedCourseSteps(), startStep = 3)
        )
        val activity = controller.create().start().resume().visible().get()
        advanceUntilIdle()

        assertEquals("Step 2", activity.findViewById<TextView>(R.id.courseWizardStepTitle).text.toString())
        controller.pause().stop().destroy()
    }

    @Test
    fun `resume stops at the step whose exam must be passed`() = runTest(testDispatcher) {
        val controller = Robolectric.buildActivity(
            CourseWizardActivity::class.java,
            createCourseIntent(gatedCourseSteps())
        )
        val activity = controller.create().start().resume().visible().get()
        advanceUntilIdle()
        activity.cachedProgressDocument = CourseProgressDocument(courseId = "course1", stepNum = 4)

        assertEquals(1, activity.resolveInitialStepIndex(0))
        controller.pause().stop().destroy()
    }

    @Test
    fun `resume goes past a stored pass`() = runTest(testDispatcher) {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("passed:course1", "2").apply()
        SecurePreferencesProvider.injectedPreferences = prefs
        val controller = Robolectric.buildActivity(
            CourseWizardActivity::class.java,
            createCourseIntent(gatedCourseSteps())
        )
        val activity = controller.create().start().resume().visible().get()
        advanceUntilIdle()
        activity.cachedProgressDocument = CourseProgressDocument(courseId = "course1", stepNum = 4)

        assertEquals(3, activity.resolveInitialStepIndex(0))
        controller.pause().stop().destroy()
    }

    @Test
    fun `course progress attribution is added only to new documents`() {
        assertEquals("myplanet-lite", resolveCourseProgressApp(null))
        assertEquals(
            "myplanet",
            resolveCourseProgressApp(CourseProgressDocument(app = "myplanet", courseId = null, stepNum = null)),
        )
        assertNull(
            resolveCourseProgressApp(CourseProgressDocument(app = null, courseId = null, stepNum = null)),
        )
    }

    private fun createCourseIntent(steps: List<CourseItem.LessonStep>, startStep: Int = 0): Intent {
        return CourseWizardActivity.createIntent(context, "course1", "Test Course", steps, startStep)
    }

    private fun Intent.parcelSize(): Int {
        val parcel = Parcel.obtain()
        writeToParcel(parcel, 0)
        return parcel.dataSize().also { parcel.recycle() }
    }

    private fun largeCourseSteps(): List<CourseItem.LessonStep> =
        (1..8).map { number ->
            lessonStep(title = "Step $number").copy(description = "Texto $number ".repeat(25_000))
        }

    private fun gatedCourseSteps(): List<CourseItem.LessonStep> =
        listOf(
            lessonStep(title = "Step 1"),
            lessonStep(title = "Step 2", exam = requiredSurveyDocument("exam1"), passingRequired = true),
            lessonStep(title = "Step 3"),
            lessonStep(title = "Step 4")
        )

    private fun lessonStep(
        title: String,
        survey: SurveyDocument? = null,
        exam: SurveyDocument? = null,
        passingRequired: Boolean = false
    ): CourseItem.LessonStep {
        return CourseItem.LessonStep(
            title = title,
            description = "$title description",
            mediaTypes = emptyList(),
            resources = emptyList(),
            exam = exam,
            survey = survey,
            passingRequired = passingRequired
        )
    }

    private fun requiredSurveyDocument(id: String): SurveyDocument {
        return SurveyDocument(
            id = id,
            name = "Required",
            questions = listOf(SurveyQuestion(body = "Question", type = "input"))
        )
    }

    private fun View.containsText(expected: String): Boolean {
        if (this is TextView && text?.toString() == expected) return true
        if (this is ViewGroup) {
            for (index in 0 until childCount) {
                if (getChildAt(index).containsText(expected)) return true
            }
        }
        return false
    }
}
