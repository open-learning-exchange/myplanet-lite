package org.ole.planet.myplanet.lite

import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.CourseStep
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyDocument
import org.ole.planet.myplanet.lite.util.CourseStepGating
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class CourseItem(
    val id: String,
    val title: String,
    val description: String,
    val coverPath: String?,
    val steps: List<LessonStep>,
    val rating: Double?,
    val progressPercent: Int?,
    val currentStep: Int?,
    val downloadSource: OfflineCourseStorage.DownloadSource = OfflineCourseStorage.DownloadSource.MY_COURSES
) {
    val lessonCount: Int
        get() = steps.size

    data class LessonStep(
        val title: String,
        val description: String,
        val mediaTypes: List<String>,
        val resources: List<LessonResource> = emptyList(),
        val survey: SurveyDocument? = null,
        val exam: SurveyDocument? = null,
        val passingRequired: Boolean = false
    ) : java.io.Serializable

    data class LessonResource(
        val id: String,
        val filename: String,
        val mediaType: String
    ) : java.io.Serializable
}

val CourseItem.LessonStep.requiresPass: Boolean
    get() = passingRequired && exam?.questions?.isNotEmpty() == true

fun CourseItem.startStepIndex(passedStepNumbers: Set<Int>): Int {
    val resumeIndex = currentStep?.coerceIn(0, steps.lastIndex) ?: 0
    return CourseStepGating.reachableStepIndex(resumeIndex, steps.map { it.requiresPass }, passedStepNumbers)
}

data class CourseCategory(
    val id: String?,
    val name: String
)

fun List<CourseDocument>.toCourseItems(
    defaultTitle: String,
    progressByCourse: Map<String, Int>?,
    ratingByCourse: Map<String, Double>
): List<CourseItem> =
    filter { !it.id.isNullOrBlank() }
        .distinctBy { it.id }
        .map { course ->
            course.toCourseItem(
                defaultTitle = defaultTitle,
                stepNum = progressByCourse?.let { it[course.id] ?: 0 },
                rating = ratingByCourse[course.id]
            )
        }

fun CourseDocument.toCourseItem(
    defaultTitle: String,
    stepNum: Int?,
    rating: Double? = null
): CourseItem {
    val mappedSteps = steps.mapNotNull { it.toLessonStep() }
    val completedSteps = if (mappedSteps.isNotEmpty() && stepNum != null) {
        stepNum.coerceAtLeast(0).coerceAtMost(mappedSteps.size)
    } else {
        null
    }
    val progressPercent = completedSteps?.let {
        (it * 100.0 / mappedSteps.size)
            .toInt()
            .coerceIn(0, 100)
    }
    return CourseItem(
        id = id.orEmpty(),
        title = courseTitle?.takeIf { it.isNotBlank() } ?: defaultTitle,
        description = description.orEmpty(),
        coverPath = courseCoverAttachmentPath(),
        steps = mappedSteps,
        rating = rating,
        progressPercent = progressPercent,
        currentStep = completedSteps?.takeIf { it > 0 }?.minus(1)
    )
}

private fun CourseDocument.courseCoverAttachmentPath(): String? {
    val courseId = id?.takeIf { it.isNotBlank() } ?: return null
    val fileName = coverFileName?.takeIf { it.isNotBlank() } ?: return null
    return "courses/${courseId.encodePathSegment()}/${fileName.encodePathSegment()}"
}

private fun String.encodePathSegment(): String =
    URLEncoder.encode(this, StandardCharsets.UTF_8.name()).replace("+", "%20")

private fun CourseStep.toLessonStep(): CourseItem.LessonStep? {
    val title = stepTitle?.takeIf { it.isNotBlank() } ?: return null
    val mediaTypes = buildList {
        resources
            ?.mapNotNull { resource -> mapCourseMediaType(resource.mediaType) }
            ?.forEach { add(it) }
        if (survey != null) {
            add("survey")
        }
        if (exam != null) {
            add("exam")
        }
    }
    val mappedResources = resources.orEmpty().flatMap { resource ->
        val resourceId = resource.id?.takeIf { it.isNotBlank() } ?: return@flatMap emptyList()
        val filenames = when {
            resource.attachments.isNotEmpty() -> resource.attachments.keys
            !resource.filename.isNullOrBlank() -> listOf(resource.filename)
            else -> emptyList()
        }
        val mediaType = mapCourseMediaType(resource.mediaType)
            ?: resource.mediaType?.lowercase()?.trim().orEmpty()
        filenames.map { name ->
            CourseItem.LessonResource(
                id = resourceId,
                filename = name,
                mediaType = mediaType
            )
        }
    }
    return CourseItem.LessonStep(
        title = title,
        description = description.orEmpty(),
        mediaTypes = mediaTypes,
        resources = mappedResources,
        survey = survey,
        exam = exam,
        passingRequired = passingRequired == true
    )
}

private fun mapCourseMediaType(raw: String?): String? {
    val normalized = raw?.lowercase()?.trim().orEmpty()
    if (normalized.isBlank()) return null
    return when {
        normalized.contains("video") -> "video"
        normalized.contains("pdf") -> "pdf"
        normalized.contains("image") -> "image"
        normalized.contains("audio") -> "audio"
        else -> normalized
    }
}
