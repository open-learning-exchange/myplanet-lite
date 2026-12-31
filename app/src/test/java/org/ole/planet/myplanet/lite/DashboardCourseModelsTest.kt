package org.ole.planet.myplanet.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseStep

class DashboardCourseModelsTest {
    @Test
    fun `maps coverFileName to the CouchDB course attachment path`() {
        val document = CourseDocument(
            id = "course/id",
            courseTitle = "My course",
            description = null,
            coverFileName = "course cover.webp",
        )

        val item = document.toCourseItem(defaultTitle = "Course", stepNum = null)

        assertEquals("courses/course%2Fid/course%20cover.webp", item.coverPath)
    }

    @Test
    fun `does not create a cover path without coverFileName`() {
        val document = CourseDocument(
            id = "course-id",
            courseTitle = "My course",
            description = null,
        )

        val item = document.toCourseItem(defaultTitle = "Course", stepNum = null)

        assertNull(item.coverPath)
    }

    @Test
    fun `uses the real rating and progress`() {
        val item = listOf(courseWithSteps(4))
            .toCourseItems("Course", mapOf("course-id" to 3), mapOf("course-id" to 4.09))
            .single()

        assertEquals(4.09, item.rating!!, 0.0)
        assertEquals(75, item.progressPercent)
        assertEquals(2, item.currentStep)
    }

    @Test
    fun `a course without progress documents is at zero`() {
        val item = listOf(courseWithSteps(4)).toCourseItems("Course", emptyMap(), emptyMap()).single()

        assertEquals(0, item.progressPercent)
        assertNull(item.currentStep)
        assertNull(item.rating)
    }

    @Test
    fun `progress is unknown when it was not read or the course has no steps`() {
        assertNull(listOf(courseWithSteps(4)).toCourseItems("Course", null, emptyMap()).single().progressPercent)
        assertNull(listOf(courseWithSteps(0)).toCourseItems("Course", emptyMap(), emptyMap()).single().progressPercent)
    }

    private fun courseWithSteps(count: Int) = CourseDocument(
        id = "course-id",
        courseTitle = "My course",
        description = null,
        steps = List(count) { CourseStep(stepTitle = "Step ${it + 1}") },
    )
}
