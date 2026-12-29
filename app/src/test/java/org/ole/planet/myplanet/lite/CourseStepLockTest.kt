package org.ole.planet.myplanet.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseProgressDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseStep
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyQuestion

class CourseStepLockTest {

    private val exam = SurveyDocument(id = "exam1", questions = listOf(SurveyQuestion(body = "Q", type = "select")))

    @Test
    fun `course steps carry passingRequired and default to false`() {
        val course =
            CourseDocument(
                id = "course1",
                courseTitle = "Course",
                description = null,
                steps =
                    listOf(
                        CourseStep(stepTitle = "Intro"),
                        CourseStep(stepTitle = "Quiz", exam = exam, passingRequired = true),
                    ),
            ).toCourseItem(defaultTitle = "Course", stepNum = null)

        assertFalse(course.steps[0].passingRequired)
        assertTrue(course.steps[1].passingRequired)
        assertTrue(course.steps[1].requiresPass)
    }

    @Test
    fun `passingRequired without exam questions requires nothing`() {
        val step = lessonStep(passingRequired = true, exam = SurveyDocument(id = "empty", questions = emptyList()))
        assertFalse(step.requiresPass)
        assertFalse(StepDisplay("Step", "", emptyList(), passingRequired = true).requiresPass)
    }

    @Test
    fun `course page start step stops at the step whose exam must be passed`() {
        val course = courseItem(currentStep = 3)

        assertEquals(1, course.startStepIndex(emptySet()))
    }

    @Test
    fun `next keeps its other rules for exams without the flag`() {
        val ungated = StepDisplay("Quiz", "", emptyList(), exam = exam)

        assertEquals(StepBlock.COMPLETE_REQUIRED, stepBlock(ungated, 1, completion()))
        assertNull(stepBlock(ungated, 1, completion("exam:exam1")))
    }

    @Test
    fun `survey and exam in one step are both required`() {
        val step = StepDisplay("Both", "", emptyList(), survey = exam.copy(id = "survey1"), exam = exam)

        assertEquals(StepBlock.COMPLETE_REQUIRED, stepBlock(step, 0, completion("survey:survey1")))
        assertEquals(StepBlock.COMPLETE_REQUIRED, stepBlock(step, 0, completion("exam:exam1")))
        assertNull(stepBlock(step, 0, completion("survey:survey1", "exam:exam1")))
    }

    @Test
    fun `a stored pass without a submission counts only while the server is unknown`() {
        val step = StepDisplay("Gated", "", emptyList(), exam = exam, passingRequired = true)

        assertNull(stepBlock(step, 0, completion(passed = setOf(1))))
        assertEquals(StepBlock.PASS_EXAM, stepBlock(step, 0, completion(passed = setOf(1), verified = true)))
        assertEquals(StepBlock.PASS_EXAM, stepBlock(step, 0, completion("exam:exam1", verified = true)))
        assertNull(stepBlock(step, 0, completion("exam:exam1", passed = setOf(1), verified = true)))
    }

    @Test
    fun `documents without an id are tracked by step`() {
        val step = StepDisplay("Quiz", "", emptyList(), exam = exam.copy(id = " "))

        assertNull(stepBlock(step, 1, completion("exam:step:2")))
        assertEquals(StepBlock.COMPLETE_REQUIRED, stepBlock(step, 2, completion("exam:step:2")))
        assertTrue(requirementKeysByParentId(listOf(step), "course1").isEmpty())
    }

    @Test
    fun `first incomplete step is found across the course`() {
        val steps =
            listOf(
                StepDisplay("Read", "", emptyList()),
                StepDisplay("Quiz", "", emptyList(), exam = exam),
                StepDisplay("Last", "", emptyList(), exam = exam.copy(id = "exam2")),
            )

        assertEquals(1, firstIncompleteStepIndex(steps, completion("exam:exam2")))
        assertEquals(2, firstIncompleteStepIndex(steps, completion("exam:exam1")))
        assertEquals(-1, firstIncompleteStepIndex(steps, completion("exam:exam1", "exam:exam2")))
        assertEquals(
            mapOf("exam1@course1" to "exam:exam1", "exam2@course1" to "exam:exam2"),
            requirementKeysByParentId(steps, "course1"),
        )
    }

    @Test
    fun `a step is saved as passed on opening only when it has no test questions`() {
        assertTrue(StepDisplay("Read", "", emptyList()).passesOnOpen)
        assertTrue(StepDisplay("Survey", "", emptyList(), survey = exam).passesOnOpen)
        assertTrue(StepDisplay("Empty", "", emptyList(), exam = SurveyDocument(id = "empty", questions = emptyList())).passesOnOpen)
        assertFalse(StepDisplay("Quiz", "", emptyList(), exam = exam).passesOnOpen)
    }

    @Test
    fun `a step's progress is created, upgraded to passed and never downgraded`() {
        val notPassed = CourseProgressDocument(courseId = "course1", stepNum = 2, passed = false)
        val passed = CourseProgressDocument(courseId = "course1", stepNum = 2, passed = true)

        assertEquals(false, progressToWrite(null, passed = false))
        assertEquals(true, progressToWrite(null, passed = true))
        assertEquals(true, progressToWrite(notPassed, passed = true))
        assertNull(progressToWrite(notPassed, passed = false))
        assertNull(progressToWrite(passed, passed = false))
        assertNull(progressToWrite(passed, passed = true))
    }

    private fun completion(
        vararg keys: String,
        passed: Set<Int> = emptySet(),
        verified: Boolean = false,
    ) = CourseCompletion(keys.toSet(), passed, verified)

    private fun courseItem(currentStep: Int?): CourseItem =
        CourseItem(
            id = "course1",
            title = "Course",
            description = "",
            coverPath = null,
            steps =
                listOf(
                    lessonStep(),
                    lessonStep(exam = exam, passingRequired = true),
                    lessonStep(),
                    lessonStep(),
                ),
            rating = 4.0,
            progressPercent = 0,
            currentStep = currentStep,
        )

    private fun lessonStep(
        exam: SurveyDocument? = null,
        passingRequired: Boolean = false,
    ) = CourseItem.LessonStep(
        title = "Step",
        description = "",
        mediaTypes = emptyList(),
        exam = exam,
        passingRequired = passingRequired,
    )
}
