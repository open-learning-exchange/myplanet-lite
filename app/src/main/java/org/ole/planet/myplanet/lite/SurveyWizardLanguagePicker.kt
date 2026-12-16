package org.ole.planet.myplanet.lite

import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import java.util.Locale
import kotlinx.coroutines.launch
import org.ole.planet.myplanet.lite.surveys.SurveyTranslationCache

private const val ORIGINAL_LANGUAGE = "original"

// Rows where SurveyTranslationManager caches the title and description (its TITLE_INDEX and
// DESCRIPTION_INDEX, which are private to it).
private const val CACHED_TITLE_INDEX = -1
private const val CACHED_DESCRIPTION_INDEX = -2

/**
 * Shows, on the first screen, the languages this survey was already translated to on this device
 * (plus the original). Picking one only changes what is shown: nothing is saved and the answers
 * still go against the original survey.
 */
internal suspend fun SurveyWizardFragment.setupSurveyLanguagePicker() {
    val survey = document ?: return
    val surveyId = survey.id ?: survey.sourceSurveyId ?: return
    val cache = SurveyTranslationCache.getInstance(requireContext())
    val source = detectedSurveyLanguage?.lowercase(Locale.ROOT)
    val cached = cache.getCachedLanguages(surveyId).filter { it != source }
    if (!isAdded) return
    surveyLanguageCodes = if (cached.isEmpty()) emptyList() else listOf(ORIGINAL_LANGUAGE) + cached
    updateDescriptionVisibility(currentIndex)
    if (surveyLanguageCodes.isEmpty()) return

    val displayLocale = resources.configuration.locales[0]
    fun label(code: String) = Locale.forLanguageTag(code).getDisplayLanguage(displayLocale)
        .replaceFirstChar { it.titlecase(displayLocale) }
    val labels = surveyLanguageCodes.map { code ->
        if (code == ORIGINAL_LANGUAGE) {
            getString(R.string.survey_language_original) + (source?.let { " (${label(it)})" } ?: "")
        } else {
            label(code)
        }
    }
    val current = targetSurveyLanguage?.lowercase(Locale.ROOT)
        ?.takeIf { translationApplied && it in surveyLanguageCodes } ?: ORIGINAL_LANGUAGE
    shownSurveyLanguage = current
    languageSpinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels)
    languageSpinner.setSelection(surveyLanguageCodes.indexOf(current), false)
    languageSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            val code = surveyLanguageCodes.getOrNull(position) ?: return
            if (code == shownSurveyLanguage) return
            shownSurveyLanguage = code
            viewLifecycleOwner.lifecycleScope.launch { showSurveyLanguage(cache, surveyId, code) }
        }

        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
    }
}

private suspend fun SurveyWizardFragment.showSurveyLanguage(
    cache: SurveyTranslationCache,
    surveyId: String,
    code: String,
) {
    if (code == ORIGINAL_LANGUAGE) {
        translatedTitle = null
        translatedDescription = null
        questionTranslations = emptyMap()
        translationApplied = false
    } else {
        val translations = cache.getTranslations(surveyId, code)
        translatedTitle = translations[CACHED_TITLE_INDEX]?.body?.takeIf { it.isNotBlank() }
        translatedDescription = translations[CACHED_DESCRIPTION_INDEX]?.body?.takeIf { it.isNotBlank() }
        questionTranslations = translations.filterKeys { it >= 0 }.filterValues { it.hasTranslation }
        translationApplied = true
    }
    if (!isAdded) return
    applySurveyTranslations()
    updateTranslationNotice(showConsentNotice = false, showAppliedNotice = translationApplied)
    if (steps.getOrNull(currentIndex) is WizardStep.Question) showStep(currentIndex)
}
