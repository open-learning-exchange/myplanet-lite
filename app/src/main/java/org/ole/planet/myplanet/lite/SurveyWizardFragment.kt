/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2025-12-12
 */

package org.ole.planet.myplanet.lite

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.os.BundleCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import io.noties.markwon.Markwon
import kotlinx.coroutines.launch
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveySubmissionsRepository
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveyDraftStore
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyQuestion
import org.ole.planet.myplanet.lite.profile.StoredCredentials
import org.ole.planet.myplanet.lite.survey.DashboardLocalSurveyRepository
import org.ole.planet.myplanet.lite.surveys.SurveyTranslationManager
import org.ole.planet.myplanet.lite.surveys.SurveyTranslationManager.TranslatedQuestion

class SurveyWizardFragment : Fragment(R.layout.fragment_survey_wizard) {
    internal var document: SurveyDocument? = null
    internal var questions: List<SurveyQuestion> = emptyList()
    internal var teamId: String? = null
    internal var teamName: String? = null
    internal var teamType: String? = null
    internal var courseId: String? = null
    internal var baseUrlOverride: String? = null
    internal var includeUserContext: Boolean = true
    internal var offlineMode: Boolean = false
    internal var steps: List<WizardStep> = emptyList()
    internal var currentIndex = 0
    internal val answers: MutableMap<Int, SurveyAnswer> = mutableMapOf()
    internal var activeCollector: (() -> Boolean)? = null
    internal val respondent = SurveyRespondent()
    internal var birthDateSelection: Long? = null
    internal var includeOptionalDetails = false
    internal val submissionRepository = DashboardSurveySubmissionsRepository()
    internal var baseUrl: String? = null
    internal var credentials: StoredCredentials? = null
    internal var sessionCookie: String? = null
    internal var serverCode: String? = null
    internal var parentCode: String? = null
    internal var isExam: Boolean = false
    internal var startTimeMillis: Long = System.currentTimeMillis()
    internal var isSubmitting = false
    internal var draftKey: String? = null
    internal var draftPersistenceDisabled = false
    internal lateinit var translationManager: SurveyTranslationManager
    internal var questionTranslations: Map<Int, TranslatedQuestion> = emptyMap()
    internal var targetSurveyLanguage: String? = null
    internal var detectedSurveyLanguage: String? = null
    internal var translatedTitle: String? = null
    internal var translatedDescription: String? = null
    internal val localSurveyRepository by lazy { DashboardLocalSurveyRepository(requireContext()) }
    internal val draftStore by lazy { DashboardSurveyDraftStore(requireContext()) }

    internal lateinit var markwon: Markwon
    internal lateinit var titleView: TextView
    internal lateinit var descriptionView: TextView
    internal lateinit var counterView: TextView
    internal lateinit var progressBar: ProgressBar
    internal lateinit var translationOverlay: View
    internal lateinit var translationProgressBar: ProgressBar
    internal lateinit var translationNoticeView: TextView
    internal var translationApplied: Boolean = false
    internal lateinit var languageRow: View
    internal lateinit var languageSpinner: android.widget.Spinner
    /** "original" first, then the language codes cached for this survey. */
    internal var surveyLanguageCodes: List<String> = emptyList()
    internal var shownSurveyLanguage: String? = null
    internal lateinit var questionBodyView: TextView
    internal lateinit var questionScrollView: ScrollView
    internal lateinit var questionContainer: LinearLayout
    internal lateinit var previousButton: Button
    internal lateinit var nextButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        document =
            arguments?.let { args ->
                BundleCompat.getSerializable(args, ARG_DOCUMENT, SurveyDocument::class.java)
            }
        teamId = arguments?.getString(ARG_TEAM_ID)
        teamName = arguments?.getString(ARG_TEAM_NAME)
        teamType = arguments?.getString(ARG_TEAM_TYPE)
        courseId = arguments?.getString(ARG_COURSE_ID)
        isExam = arguments?.getBoolean(ARG_IS_EXAM) == true
        baseUrlOverride =
            arguments
                ?.getString(ARG_BASE_URL)
                ?.trim()
                ?.trimEnd('/')
                ?.takeIf { it.isNotBlank() }
        includeUserContext = arguments?.getBoolean(ARG_INCLUDE_USER_CONTEXT, true) != false
        offlineMode = arguments?.getBoolean(ARG_OFFLINE_MODE, false) == true
        draftKey = arguments?.getString(ARG_DRAFT_KEY)
        questions = document?.questions.orEmpty()
        applyProfileDefaultsForCourseContent()
        birthDateSelection = respondent.birthDate?.let { parseBirthDateIso(it) } ?: birthDateSelection
        includeOptionalDetails = respondent.additionalInfo
        steps = buildSteps(includeOptionalDetails)
        restoreDraftIfAvailable()
        translationManager = SurveyTranslationManager(requireContext().applicationContext)
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        bindViews(view)
        setupInsets(view)
        markwon = Markwon.builder(requireContext()).build()

        translationNoticeView.setOnClickListener {
            startActivity(Intent(requireContext(), PrivacyPolicyActivity::class.java))
        }

        lifecycleScope.launch {
            initializeSession()
            attemptSurveyTranslation()
            setupSurveyLanguagePicker()
            if (baseUrlOverride == null && !offlineMode) {
                flushPendingSurveySubmissions()
            }
        }

        val survey = document
        if (survey == null || questions.isEmpty()) {
            Toast.makeText(requireContext(), getString(R.string.dashboard_survey_wizard_empty_questions), Toast.LENGTH_SHORT).show()
            parentFragmentManager.popBackStack()
            return
        }

        setSurveyTitle(survey.name.orEmpty())
        val description = survey.description?.takeIf { it.isNotBlank() }
        setSurveyDescription(description.orEmpty())
        descriptionView.isVisible = !description.isNullOrBlank()

        progressBar.max = steps.size

        showStep(currentIndex)
        saveDraft()

        setupNavigationButtons()
    }

    override fun onPause() {
        if (!isSubmitting) {
            val _ = activeCollector?.invoke()
            saveDraft()
        }
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        viewLifecycleOwner.lifecycleScope.launch {
            if (baseUrlOverride == null && !offlineMode) {
                flushPendingSurveySubmissions()
            }
        }
    }

    fun showStep(index: Int) {
        val step = steps[index]
        progressBar.max = steps.size
        counterView.text = getString(R.string.dashboard_survey_wizard_step_counter, index + 1, steps.size)
        updateDescriptionVisibility(index)
        val questionBody =
            when (step) {
                WizardStep.Basics -> {
                    getString(R.string.dashboard_survey_wizard_participant_basics_title)
                }

                WizardStep.Names -> {
                    getString(R.string.dashboard_survey_wizard_names_title)
                }

                WizardStep.BirthDate -> {
                    getString(R.string.dashboard_survey_wizard_birthdate_title)
                }

                WizardStep.Contact -> {
                    getString(R.string.dashboard_survey_wizard_contact_title)
                }

                WizardStep.LanguageLevel -> {
                    getString(R.string.dashboard_survey_wizard_language_level_title)
                }

                is WizardStep.Question -> {
                    questionTranslations[step.questionIndex]?.body
                        ?: step.question.body.orEmpty()
                }
            }
        setQuestionBody(questionBody)
        questionContainer.removeAllViews()
        val (renderedView, collector) = renderStep(step)
        questionContainer.addView(renderedView)
        activeCollector = collector
        progressBar.progress = index + 1
        val isLast = index == steps.lastIndex
        nextButton.text =
            if (isLast) {
                getString(R.string.dashboard_survey_wizard_finish)
            } else {
                getString(R.string.dashboard_survey_wizard_next)
            }
        updateNavigationEnabled()
    }

    companion object {
        private const val ARG_DOCUMENT = "arg_document"
        private const val ARG_TEAM_ID = "arg_team_id"
        private const val ARG_TEAM_NAME = "arg_team_name"
        private const val ARG_TEAM_TYPE = "arg_team_type"
        private const val ARG_COURSE_ID = "arg_course_id"
        private const val ARG_IS_EXAM = "arg_is_exam"
        private const val ARG_BASE_URL = "arg_base_url"
        private const val ARG_INCLUDE_USER_CONTEXT = "arg_include_user_context"
        private const val ARG_DRAFT_KEY = "arg_draft_key"
        private const val ARG_OFFLINE_MODE = "arg_offline_mode"

        fun newInstance(
            document: SurveyDocument,
            teamId: String?,
            teamName: String?,
            courseId: String?,
            isExam: Boolean = false,
            baseUrl: String? = null,
            includeUserContext: Boolean = true,
            draftKey: String? = null,
            offlineMode: Boolean = false,
            teamType: String? = null,
        ): SurveyWizardFragment =
            SurveyWizardFragment().apply {
                arguments =
                    Bundle().apply {
                        putSerializable(ARG_DOCUMENT, document)
                        putString(ARG_TEAM_ID, teamId)
                        putString(ARG_TEAM_NAME, teamName)
                        putString(ARG_TEAM_TYPE, teamType)
                        putString(ARG_COURSE_ID, courseId)
                        putBoolean(ARG_IS_EXAM, isExam)
                        putString(ARG_BASE_URL, baseUrl)
                        putBoolean(ARG_INCLUDE_USER_CONTEXT, includeUserContext)
                        putString(ARG_DRAFT_KEY, draftKey)
                        putBoolean(ARG_OFFLINE_MODE, offlineMode)
                    }
            }
    }
}
