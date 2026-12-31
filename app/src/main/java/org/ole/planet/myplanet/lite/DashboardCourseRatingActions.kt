package org.ole.planet.myplanet.lite

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.dashboard.RatingType
import org.ole.planet.myplanet.lite.dashboard.ResourceRating
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore
import org.ole.planet.myplanet.lite.util.NetworkUtils

internal fun DashboardCoursePageFragment.rateCourse(course: CourseItem) {
    if (isLoadingCourseRating) return
    val appContext = requireContext().applicationContext
    if (isOfflineModeActive() || !NetworkUtils.isDeviceOnline(appContext)) {
        showRatingMessage(R.string.dashboard_resources_requires_connection)
        return
    }
    val currentBaseUrl = DashboardServerPreferences.getServerBaseUrl(appContext)
    val currentCredentials = ProfileCredentialsStore.getStoredCredentials(appContext)
    if (currentBaseUrl.isNullOrBlank() || currentCredentials == null) {
        showRatingMessage(R.string.dashboard_resources_rate_error)
        return
    }
    isLoadingCourseRating = true
    showLoadingOverlay(true)
    viewLifecycleOwner.lifecycleScope.launch {
        val ratings =
            try {
                ratingsRepository.fetchRatings(currentBaseUrl, currentCredentials, listOf(course.id), RatingType.COURSE)
            } finally {
                isLoadingCourseRating = false
                showLoadingOverlay(false)
            }
        ratings
            .onSuccess { openCourseRatingDialog(course, it[course.id]) }
            .onFailure { showRatingMessage(R.string.dashboard_resources_rate_error) }
    }
}

private fun DashboardCoursePageFragment.openCourseRatingDialog(course: CourseItem, current: ResourceRating?) {
    showRatingDialog(R.string.dashboard_courses_rate_title, course.title, current) { input ->
        val appContext = requireContext().applicationContext
        val saved = ratingsRepository.submitRating(appContext, RatingType.COURSE, course.id, course.title, input)
        saved?.updated?.let { rating ->
            adapter.updateCourseRating(course.id, rating.average)
            withContext(Dispatchers.IO) {
                OfflineCourseStorage.updateCourseRating(appContext, course.id, rating.average)
            }
        }
        saved != null
    }
}

private fun DashboardCoursePageFragment.showRatingMessage(@StringRes message: Int) {
    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
}
