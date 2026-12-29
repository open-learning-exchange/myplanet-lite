package org.ole.planet.myplanet.lite.surveys

import android.content.Context
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyQuestion
import org.ole.planet.myplanet.lite.dashboard.ServerConfigurationRepository
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class SurveyTranslationManager(
    private val appContext: Context,
    private val configurationRepository: ServerConfigurationRepository = ServerConfigurationRepository(),
    private val languageIdentifier: com.google.mlkit.nl.languageid.LanguageIdentifier =
        LanguageIdentification.getClient(),
    private val translationClient: OpenAiTranslationClient = OpenAiTranslationClient(),
    private val translationCache: SurveyTranslationCache = SurveyTranslationCache.getInstance(appContext),
) {
    suspend fun translateSurvey(
        baseUrl: String?,
        survey: SurveyDocument,
        targetLanguage: String,
        detectedLanguage: String? = null,
    ): SurveyTranslationResult {
        if (targetLanguage.isBlank()) {
            return SurveyTranslationResult(null, null, null, emptyMap())
        }
        val normalizedTargetLanguage = normalizeLanguageCode(targetLanguage)
        val cacheSurveyId = survey.id ?: survey.sourceSurveyId
        val cachedTranslations =
            cacheSurveyId
                ?.let {
                    translationCache.getTranslations(it, normalizedTargetLanguage)
                }.orEmpty()
        val cachedTitle = cachedTranslations[TITLE_INDEX]?.body
        val cachedDescription = cachedTranslations[DESCRIPTION_INDEX]?.body
        val cachedQuestionTranslations = cachedTranslations.filterKeys { it >= 0 }

        val configuration =
            configurationRepository.fetchConfiguration(baseUrl).getOrNull()
                ?: return SurveyTranslationResult(null, cachedTitle, cachedDescription, cachedQuestionTranslations)
        val openAiKey =
            configuration.keys?.openAi?.takeIf { it.isNotBlank() }
                ?: return SurveyTranslationResult(null, cachedTitle, cachedDescription, cachedQuestionTranslations)
        val openAiModel = configuration.models?.openAi?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL

        val sourceLanguage =
            detectedLanguage ?: runCatching {
                detectLanguage(buildLanguageSample(survey))
            }.getOrNull()
        val normalizedSourceLanguage = sourceLanguage?.let(::normalizeLanguageCode)
        if (sourceLanguage == null) {
            return if (cachedQuestionTranslations.isNotEmpty() || cachedTitle != null || cachedDescription != null) {
                SurveyTranslationResult(null, cachedTitle, cachedDescription, cachedQuestionTranslations)
            } else {
                SurveyTranslationResult(null, null, null, emptyMap())
            }
        }
        if (normalizedSourceLanguage == normalizedTargetLanguage) {
            return SurveyTranslationResult(sourceLanguage, null, null, emptyMap())
        }

        val (translatedTitle, translatedDescription, metadataToCache) =
            translateSurveyMetadata(
                survey = survey,
                cachedTitle = cachedTitle,
                cachedDescription = cachedDescription,
                normalizedTargetLanguage = normalizedTargetLanguage,
                sourceLanguage = normalizedSourceLanguage ?: sourceLanguage,
                openAiKey = openAiKey,
                openAiModel = openAiModel,
            )

        val (translations, questionsToCache) =
            translateSurveyQuestionList(
                questions = survey.questions.orEmpty(),
                cachedQuestionTranslations = cachedQuestionTranslations,
                normalizedTargetLanguage = normalizedTargetLanguage,
                sourceLanguage = normalizedSourceLanguage ?: sourceLanguage,
                openAiKey = openAiKey,
                openAiModel = openAiModel,
            )

        if (cacheSurveyId != null) {
            val allToCache = metadataToCache + questionsToCache
            if (allToCache.isNotEmpty()) {
                translationCache.saveTranslations(cacheSurveyId, normalizedTargetLanguage, allToCache)
            }
        }

        return SurveyTranslationResult(sourceLanguage, translatedTitle, translatedDescription, translations)
    }

    private suspend fun translateSurveyMetadata(
        survey: SurveyDocument,
        cachedTitle: String?,
        cachedDescription: String?,
        normalizedTargetLanguage: String,
        sourceLanguage: String,
        openAiKey: String,
        openAiModel: String,
    ): Triple<String?, String?, Map<Int, TranslatedQuestion>> {
        val newToCache = mutableMapOf<Int, TranslatedQuestion>()
        val translatedTitle =
            survey.name?.let { title ->
                cachedTitle ?: translationClient
                    .translate(
                        text = title,
                        targetLanguage = normalizedTargetLanguage,
                        apiKey = openAiKey,
                        model = openAiModel,
                        sourceLanguage = sourceLanguage,
                    )?.also { newToCache[TITLE_INDEX] = TranslatedQuestion(body = it) }
            }
        val translatedDescription =
            survey.description?.let { description ->
                cachedDescription ?: translationClient
                    .translate(
                        text = description,
                        targetLanguage = normalizedTargetLanguage,
                        apiKey = openAiKey,
                        model = openAiModel,
                        sourceLanguage = sourceLanguage,
                    )?.also { newToCache[DESCRIPTION_INDEX] = TranslatedQuestion(body = it) }
            }
        return Triple(translatedTitle, translatedDescription, newToCache)
    }

    private suspend fun translateSurveyQuestionList(
        questions: List<SurveyQuestion>,
        cachedQuestionTranslations: Map<Int, TranslatedQuestion>,
        normalizedTargetLanguage: String,
        sourceLanguage: String,
        openAiKey: String,
        openAiModel: String,
    ): Pair<Map<Int, TranslatedQuestion>, Map<Int, TranslatedQuestion>> =
        coroutineScope {
            val semaphore = Semaphore(5)
            val newToCache = mutableMapOf<Int, TranslatedQuestion>()
            val translations =
                questions
                    .mapIndexed { index, question ->
                        async {
                            val cached = cachedQuestionTranslations[index]

                            if (cached != null && cached.hasTranslation && cached.coversOptionsOf(question)) {
                                index to cached
                            } else {
                                val body =
                                    semaphore.withPermit {
                                        translationClient.translate(
                                            text = question.body.orEmpty(),
                                            targetLanguage = normalizedTargetLanguage,
                                            apiKey = openAiKey,
                                            model = openAiModel,
                                            sourceLanguage = sourceLanguage,
                                        )
                                    }
                                val choices =
                                    question
                                        .translatableOptions()
                                        .map { option ->
                                            async {
                                                option?.let { text ->
                                                    semaphore.withPermit {
                                                        translationClient.translate(
                                                            text = text,
                                                            targetLanguage = normalizedTargetLanguage,
                                                            apiKey = openAiKey,
                                                            model = openAiModel,
                                                            sourceLanguage = sourceLanguage,
                                                        )
                                                    }
                                                }
                                            }
                                        }.awaitAll()

                                if (!body.isNullOrBlank() || choices.any { !it.isNullOrBlank() }) {
                                    val translation = TranslatedQuestion(body, choices)
                                    synchronized(newToCache) {
                                        newToCache[index] = translation
                                    }
                                    index to translation
                                } else {
                                    null
                                }
                            }
                        }
                    }.awaitAll()
                    .filterNotNull()
                    .toMap()

            translations to newToCache
        }

    suspend fun translateQuestion(
        baseUrl: String?,
        survey: SurveyDocument,
        questionIndex: Int,
        targetLanguage: String,
        detectedLanguage: String? = null,
        forceRetranslate: Boolean = false,
    ): TranslatedQuestion? {
        if (targetLanguage.isBlank()) return null
        val normalizedTargetLanguage = normalizeLanguageCode(targetLanguage)
        val cacheSurveyId = survey.id ?: survey.sourceSurveyId
        if (!forceRetranslate) {
            val cached =
                cacheSurveyId?.let {
                    translationCache.getTranslation(it, questionIndex, normalizedTargetLanguage)
                }
            val cachedQuestion = survey.questions?.getOrNull(questionIndex)
            if (cached?.hasTranslation == true && (cachedQuestion == null || cached.coversOptionsOf(cachedQuestion))) {
                return cached
            }
        }

        val configuration =
            configurationRepository.fetchConfiguration(baseUrl).getOrNull()
                ?: return null
        val openAiKey = configuration.keys?.openAi?.takeIf { it.isNotBlank() } ?: return null
        val openAiModel = configuration.models?.openAi?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
        val sourceLanguage =
            detectedLanguage ?: runCatching {
                detectLanguage(buildLanguageSample(survey))
            }.getOrNull()
        val normalizedSourceLanguage = sourceLanguage?.let(::normalizeLanguageCode)
        if (sourceLanguage == null || normalizedSourceLanguage == normalizedTargetLanguage) {
            return null
        }

        val question = survey.questions?.getOrNull(questionIndex) ?: return null
        val translatedBody =
            translationClient.translate(
                text = question.body.orEmpty(),
                targetLanguage = normalizedTargetLanguage,
                apiKey = openAiKey,
                model = openAiModel,
                sourceLanguage = normalizedSourceLanguage ?: sourceLanguage,
            )
        val translatedChoices =
            coroutineScope {
                question
                    .translatableOptions()
                    .map { option ->
                        async {
                            option?.let { text ->
                                translationClient.translate(
                                    text = text,
                                    targetLanguage = normalizedTargetLanguage,
                                    apiKey = openAiKey,
                                    model = openAiModel,
                                    sourceLanguage = normalizedSourceLanguage ?: sourceLanguage,
                                )
                            }
                        }
                    }.awaitAll()
            }
        val translation = TranslatedQuestion(translatedBody, translatedChoices)
        if (cacheSurveyId != null && translation.hasTranslation) {
            translationCache.saveTranslation(
                cacheSurveyId,
                questionIndex,
                normalizedTargetLanguage,
                translation,
            )
        }
        return translation
    }

    suspend fun detectSurveyLanguage(survey: SurveyDocument): String? {
        val sample = buildLanguageSample(survey)
        return runCatching { detectLanguage(sample) }.getOrNull()
    }

    private suspend fun detectLanguage(text: String): String? {
        if (text.isBlank()) return null
        return suspendCancellableCoroutine { continuation ->
            val task = languageIdentifier.identifyLanguage(text)
            task.addOnSuccessListener { languageCode ->
                val code = languageCode.takeIf { it.isNotBlank() && it.lowercase() != "und" }
                if (continuation.isActive) {
                    continuation.resume(code)
                }
            }
            task.addOnFailureListener { error ->
                if (continuation.isActive) {
                    continuation.resumeWithException(error)
                }
            }
            continuation.invokeOnCancellation {
                languageIdentifier.close()
            }
        }
    }

    private fun buildLanguageSample(survey: SurveyDocument): String {
        val questionBodies =
            survey.questions
                .orEmpty()
                .asSequence()
                .mapNotNull { it.body?.takeIf(String::isNotBlank) }
                .take(LANGUAGE_SAMPLE_QUESTION_LIMIT)
                .toList()
        val choiceTexts =
            survey.questions
                .orEmpty()
                .asSequence()
                .flatMap { it.choices.orEmpty().asSequence() }
                .mapNotNull { it.text?.takeIf(String::isNotBlank) }
                .take(LANGUAGE_SAMPLE_CHOICE_LIMIT)
                .toList()
        return buildList {
            survey.name?.takeIf(String::isNotBlank)?.let(::add)
            survey.description?.takeIf(String::isNotBlank)?.let(::add)
            addAll(questionBodies)
            addAll(choiceTexts)
        }.joinToString(". ").take(MAX_LANGUAGE_SAMPLE_LENGTH)
    }

    private fun SurveyQuestion.translatableOptions(): List<String?> =
        if (type == RATING_SCALE_TYPE) {
            scaleLabels.orEmpty().map { label -> label?.takeIf(String::isNotBlank) }
        } else {
            choices.orEmpty().map { it.text }
        }

    private fun TranslatedQuestion.coversOptionsOf(question: SurveyQuestion): Boolean =
        question.type != RATING_SCALE_TYPE || choices.size >= question.scaleLabels.orEmpty().size

    private fun normalizeLanguageCode(value: String): String =
        value
            .trim()
            .replace('_', '-')
            .substringBefore('-')
            .lowercase(Locale.ROOT)

    data class SurveyTranslationResult(
        val sourceLanguage: String?,
        val titleTranslation: String?,
        val descriptionTranslation: String?,
        val translations: Map<Int, TranslatedQuestion>,
    )

    data class TranslatedQuestion(
        val body: String?,
        val choices: List<String?> = emptyList(),
    ) {
        val hasTranslation: Boolean
            get() = !body.isNullOrBlank() || choices.any { !it.isNullOrBlank() }
    }

    private companion object {
        private const val DEFAULT_MODEL = "gpt-3.5-turbo"
        private const val MAX_LANGUAGE_SAMPLE_LENGTH = 300
        private const val LANGUAGE_SAMPLE_QUESTION_LIMIT = 3
        private const val LANGUAGE_SAMPLE_CHOICE_LIMIT = 6
        private const val RATING_SCALE_TYPE = "ratingScale"
        private const val TITLE_INDEX = -1
        private const val DESCRIPTION_INDEX = -2
    }
}
