package org.ole.planet.myplanet.lite

import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyDocument

data class StepDisplay(
    val title: String,
    val description: String,
    val resources: List<CourseItem.LessonResource>,
    val survey: SurveyDocument? = null,
    val exam: SurveyDocument? = null,
    val passingRequired: Boolean = false
)

val StepDisplay.requiresPass: Boolean
    get() = passingRequired && exam?.questions?.isNotEmpty() == true

val StepDisplay.passesOnOpen: Boolean
    get() = exam?.questions.isNullOrEmpty()

enum class StepBlock {
    PASS_EXAM,
    COMPLETE_REQUIRED
}

data class PendingRequirement(
    val stepIndex: Int,
    val key: String
)

data class CourseCompletion(
    val completedKeys: Set<String>,
    val passedStepNumbers: Set<Int>,
    val submissionsVerified: Boolean
)

private val StepDisplay.hasSurveyQuestions: Boolean
    get() = survey?.questions?.isNotEmpty() == true

private val StepDisplay.hasExamQuestions: Boolean
    get() = exam?.questions?.isNotEmpty() == true

fun surveyRequirementKey(survey: SurveyDocument?, stepIndex: Int): String =
    survey?.id?.takeIf { it.isNotBlank() }?.let { "survey:$it" } ?: "survey:step:${stepIndex + 1}"

fun examRequirementKey(exam: SurveyDocument?, stepIndex: Int): String =
    exam?.id?.takeIf { it.isNotBlank() }?.let { "exam:$it" } ?: "exam:step:${stepIndex + 1}"

fun stepBlock(step: StepDisplay, stepIndex: Int, completion: CourseCompletion): StepBlock? {
    val examSubmitted = examRequirementKey(step.exam, stepIndex) in completion.completedKeys
    if (step.requiresPass) {
        val passed = (stepIndex + 1) in completion.passedStepNumbers
        if (!passed || (completion.submissionsVerified && !examSubmitted)) return StepBlock.PASS_EXAM
    } else if (step.hasExamQuestions && !examSubmitted) {
        return StepBlock.COMPLETE_REQUIRED
    }
    val surveyPending = step.hasSurveyQuestions &&
        surveyRequirementKey(step.survey, stepIndex) !in completion.completedKeys
    return if (surveyPending) StepBlock.COMPLETE_REQUIRED else null
}

fun firstIncompleteStepIndex(steps: List<StepDisplay>, completion: CourseCompletion): Int =
    steps.indices.firstOrNull { stepBlock(steps[it], it, completion) != null } ?: -1

fun requirementKeysByParentId(steps: List<StepDisplay>, courseId: String): Map<String, String> =
    buildMap {
        steps.forEachIndexed { index, step ->
            step.survey?.id?.takeIf { it.isNotBlank() && step.hasSurveyQuestions }?.let {
                put("$it@$courseId", surveyRequirementKey(step.survey, index))
            }
            step.exam?.id?.takeIf { it.isNotBlank() && step.hasExamQuestions }?.let {
                put("$it@$courseId", examRequirementKey(step.exam, index))
            }
        }
    }
