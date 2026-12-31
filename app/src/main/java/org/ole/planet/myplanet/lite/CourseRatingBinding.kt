package org.ole.planet.myplanet.lite

import android.util.TypedValue
import android.widget.TextView
import androidx.core.view.isVisible

private const val RATING_TOUCH_TARGET_DP = 48f

internal fun TextView.bindCourseRating(course: CourseItem, onRate: ((CourseItem) -> Unit)?) {
    val average = course.rating?.let { context.getString(R.string.dashboard_courses_rating_format, it) }
    val canRate = onRate != null
    isVisible = canRate || average != null
    text = average ?: if (canRate) context.getString(R.string.dashboard_courses_rating_empty) else null
    setOnClickListener(onRate?.let { rate -> { _ -> rate(course) } })
    isClickable = canRate
    isFocusable = canRate
    val touchTarget = if (canRate) ratingTouchTarget() else 0
    minWidth = touchTarget
    minHeight = touchTarget
    setBackgroundResource(if (canRate) selectableBackground() else 0)
    contentDescription =
        if (canRate) {
            listOfNotNull(context.getString(R.string.dashboard_courses_rate_action), average).joinToString()
        } else {
            null
        }
}

private fun TextView.ratingTouchTarget(): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, RATING_TOUCH_TARGET_DP, resources.displayMetrics).toInt()

private fun TextView.selectableBackground(): Int {
    val value = TypedValue()
    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
    return value.resourceId
}
