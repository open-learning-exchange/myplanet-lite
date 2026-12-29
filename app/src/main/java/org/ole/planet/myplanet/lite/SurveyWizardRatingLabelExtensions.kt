package org.ole.planet.myplanet.lite

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.widget.GridLayout
import com.google.android.material.button.MaterialButton
import org.ole.planet.myplanet.lite.dashboard.DashboardSurveysRepository.SurveyQuestion
import org.ole.planet.myplanet.lite.surveys.SurveyTranslationManager.TranslatedQuestion

private const val RATING_LABEL_TEXT_SCALE = 0.7f

internal fun ratingScaleLabels(
    question: SurveyQuestion,
    translation: TranslatedQuestion?,
    scaleMax: Int,
): List<String> {
    val labels =
        (0 until scaleMax).map { index ->
            val original =
                question.scaleLabels
                    ?.getOrNull(index)
                    ?.trim()
                    .orEmpty()
            val translated =
                translation
                    ?.choices
                    ?.getOrNull(index)
                    ?.trim()
                    .orEmpty()
            if (original.isEmpty()) "" else translated.ifEmpty { original }
        }
    return if (labels.any { it.isNotEmpty() }) labels else emptyList()
}

internal fun applyRatingLabel(
    button: MaterialButton,
    value: Int,
    label: String,
    showAsList: Boolean,
) {
    button.isSingleLine = false
    button.text = ratingLabelText(value, label, showAsList)
    val horizontalPadding =
        button.resources.getDimensionPixelSize(
            if (showAsList) R.dimen.dashboard_card_inner_padding else R.dimen.padding_small,
        )
    button.setPaddingRelative(horizontalPadding, button.paddingTop, horizontalPadding, button.paddingBottom)
    if (showAsList) {
        button.gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }
    (button.layoutParams as? GridLayout.LayoutParams)?.let { params ->
        params.rowSpec = GridLayout.spec(GridLayout.UNDEFINED, GridLayout.FILL)
        button.layoutParams = params
    }
}

internal fun ratingLabelText(
    value: Int,
    label: String,
    showAsList: Boolean,
): CharSequence {
    val number = value.toString()
    if (label.isEmpty()) return number
    val text = SpannableStringBuilder(number)
    text.setSpan(StyleSpan(Typeface.BOLD), 0, number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    text.append(if (showAsList) "   " else "\n")
    val labelStart = text.length
    text.append(label)
    if (!showAsList) {
        text.setSpan(
            RelativeSizeSpan(RATING_LABEL_TEXT_SCALE),
            labelStart,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
    }
    return text
}
