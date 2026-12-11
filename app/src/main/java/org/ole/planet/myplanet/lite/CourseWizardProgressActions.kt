package org.ole.planet.myplanet.lite

import android.content.Intent
import android.app.Activity
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.ole.planet.myplanet.lite.dashboard.CourseStepProgressRequest
import org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.util.NetworkUtils
import org.ole.planet.myplanet.lite.util.PlanetAppIdentity

suspend fun CourseWizardActivity.resolveInitialStepIndex(fallbackIndex: Int): Int {
    if (cachedProgressDocument != null) {
        val progressStep = cachedProgressDocument?.stepNum
        val resolvedIndex = progressStep?.minus(1) ?: fallbackIndex
        return resolvedIndex.coerceIn(0, steps.lastIndex)
    }
    val normalizedBase = baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return fallbackIndex
    val creds = credentials ?: return fallbackIndex
    val id = courseId?.takeIf { it.isNotBlank() } ?: return fallbackIndex
    getPendingProgress(id).maxOrNull()
    val progressDocuments = coursesRepository.fetchCoursesProgressDocuments(
        normalizedBase,
        creds,
        listOf(id)
    ).getOrNull()
    cachedProgressDocument = progressDocuments?.get(id)
    val progressStep = cachedProgressDocument?.stepNum
    val resolvedIndex = progressStep?.minus(1) ?: fallbackIndex
    return resolvedIndex.coerceIn(0, steps.lastIndex)
}

fun CourseWizardActivity.maybeAutoCompleteFirstStep() {
    if (hasAutoCompletedFirstStep || currentIndex != 0) return
    hasAutoCompletedFirstStep = true
    lifecycleScope.launch {
        runCatching { updateCourseProgressIfNeeded(1) }
    }
}

fun CourseWizardActivity.advanceToNextStep() {
    val targetIndex = (currentIndex + 1).coerceAtMost(steps.lastIndex)
    val targetStepNumber = targetIndex + 1
    lifecycleScope.launch {
        runCatching { updateCourseProgressIfNeeded(targetStepNumber) }
    }
    currentIndex = targetIndex
    bindStep()
}

/**
 * Records progress for the step the learner opens, one document per step as in Planet: the steps
 * before it are done (the wizard only moves on once a step's survey or test is completed and
 * passed), and the opened step counts as passed only when it has no test. A target past the last
 * step means the course was finished.
 */
suspend fun CourseWizardActivity.updateCourseProgressIfNeeded(targetStepNumber: Int) {
    val normalizedBase = baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return
    val creds = credentials ?: return
    val id = courseId?.takeIf { it.isNotBlank() } ?: return
    if (!NetworkUtils.isDeviceOnline(this)) {
        enqueuePendingProgress(id, targetStepNumber)
        return
    }
    val result = coursesRepository.syncCourseStepProgress(normalizedBase, creds, stepProgressRequest(id, targetStepNumber))
    if (result.isFailure) {
        enqueuePendingProgress(id, targetStepNumber)
    } else {
        rememberReachedStep(id, targetStepNumber)
    }
}

internal fun CourseWizardActivity.stepProgressRequest(courseId: String, targetStepNumber: Int): CourseStepProgressRequest {
    val stepCount = steps.size
    val openedStep = targetStepNumber.takeIf { it in 1..stepCount }
    val openedHasExam = openedStep?.let { steps[it - 1].exam?.questions?.isNotEmpty() == true } ?: false
    return CourseStepProgressRequest(
        courseId = courseId,
        completedThrough = (targetStepNumber - 1).coerceIn(0, stepCount),
        openedStep = openedStep,
        openedStepPassed = !openedHasExam,
        planetCode = DashboardServerPreferences.getServerCode(applicationContext),
        parentCode = DashboardServerPreferences.getServerParentCode(applicationContext),
    )
}

private fun CourseWizardActivity.rememberReachedStep(courseId: String, targetStepNumber: Int) {
    val reached = targetStepNumber.coerceIn(1, steps.size.coerceAtLeast(1))
    val current = cachedProgressDocument
    if (current != null && (current.stepNum ?: 0) >= reached) return
    cachedProgressDocument = DashboardCoursesRepository.CourseProgressDocument(
        id = current?.id,
        rev = current?.rev,
        courseId = courseId,
        stepNum = reached,
        passed = current?.passed,
        createdDate = current?.createdDate,
        updatedDate = System.currentTimeMillis(),
        createdOn = current?.createdOn,
        parentCode = current?.parentCode,
        androidId = current?.androidId,
        app = current?.app,
    )
}

suspend fun CourseWizardActivity.finishCourse() {
    runCatching { updateCourseProgressIfNeeded(steps.size + 1) }
    setResult(
        Activity.RESULT_OK,
        Intent().apply {
            putExtra(CourseWizardActivity.EXTRA_RESULT_COURSE_ID, courseId)
            putExtra(CourseWizardActivity.EXTRA_RESULT_PROGRESS_PERCENT, 100)
            putExtra(CourseWizardActivity.EXTRA_RESULT_CURRENT_STEP, steps.lastIndex)
        }
    )
    finish()
}

suspend fun CourseWizardActivity.flushPendingCourseProgress() {
    val normalizedBase = baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return
    val creds = credentials ?: return
    val id = courseId?.takeIf { it.isNotBlank() } ?: return
    if (!NetworkUtils.isDeviceOnline(this)) return
    val pendingSteps = getPendingProgress(id)
    val target = pendingSteps.maxOrNull() ?: return
    val result = coursesRepository.syncCourseStepProgress(normalizedBase, creds, stepProgressRequest(id, target))
    if (result.isSuccess) {
        removePendingProgressBatch(id, pendingSteps.toSet())
        rememberReachedStep(id, target)
    }
}

internal fun resolveCourseProgressApp(existingDocument: DashboardCoursesRepository.CourseProgressDocument?): String? =
    if (existingDocument == null) PlanetAppIdentity.APP_ID else existingDocument.app

suspend fun CourseWizardActivity.flushPendingExamSubmissions() {
    localSurveyRepository.flushPendingSurveyOutbox("exam")
}

fun CourseWizardActivity.enqueuePendingProgress(courseId: String, stepNumber: Int) {
    val updated = (getPendingProgress(courseId) + stepNumber).distinct().sorted()
    val array = JSONArray()
    updated.forEach { array.put(it) }
    pendingProgressPrefs.edit { putString(progressKey(courseId), array.toString()) }
}

fun CourseWizardActivity.getPendingProgress(courseId: String): List<Int> {
    val raw = pendingProgressPrefs.getString(progressKey(courseId), null) ?: return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val step = array.optInt(index)
            if (step > 0) step else null
        }
    }.getOrDefault(emptyList())
}

fun CourseWizardActivity.removePendingProgressBatch(courseId: String, stepNumbers: Set<Int>) {
    if (stepNumbers.isEmpty()) return
    val remaining = getPendingProgress(courseId).filterNot { stepNumbers.contains(it) }
    if (remaining.isEmpty()) {
        pendingProgressPrefs.edit { remove(progressKey(courseId)) }
        return
    }
    val array = JSONArray()
    remaining.forEach { array.put(it) }
    pendingProgressPrefs.edit { putString(progressKey(courseId), array.toString()) }
}

fun CourseWizardActivity.progressKey(courseId: String): String = "course_progress_$courseId"
