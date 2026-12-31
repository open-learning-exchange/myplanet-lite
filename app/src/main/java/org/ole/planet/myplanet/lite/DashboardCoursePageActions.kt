package org.ole.planet.myplanet.lite

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.dashboard.DashboardTeamSelectionPreferences
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore
import org.ole.planet.myplanet.lite.util.AppSectionLink
import org.ole.planet.myplanet.lite.util.NetworkUtils

private const val RESULT_JOINED_COURSE = "dashboard_course_joined"
private const val KEY_JOINED_COURSE_ID = "joined_course_id"
private const val KEY_LEFT_COURSE = "left_course"
private val pendingRefreshTabs = mutableSetOf<Int>()

fun DashboardCoursePageFragment.isOfflineModeActive(): Boolean {
    return (activity as? DashboardActivity)?.isOfflineModeActive() == true ||
        (activity as? TeamsDashboard)?.isOfflineModeActive() == true
}

fun DashboardCoursePageFragment.showOfflineDownloadedCourses(
    adapter: CourseAdapter,
    refreshLayout: SwipeRefreshLayout?
) {
    val offlineCourses = when (tabPosition) {
        0 -> OfflineCourseStorage.loadDownloadedCourses(
            requireContext(),
            OfflineCourseStorage.DownloadSource.MY_COURSES
        )
        2 -> OfflineCourseStorage.loadDownloadedCourses(
            requireContext(),
            OfflineCourseStorage.DownloadSource.TEAM_COURSES
        )
        else -> emptyList()
    }
    val emptyMessage = if (tabPosition == 1) {
        R.string.dashboard_courses_all_offline
    } else {
        R.string.dashboard_courses_offline_empty
    }
    adapter.submitCourses(offlineCourses, emptyMessageRes = emptyMessage)
    adapter.updateDownloadedCourses(OfflineCourseStorage.downloadedCourseIds(requireContext()))
    refreshLayout?.isRefreshing = false
    showLoadingOverlay(false)
}

fun DashboardCoursePageFragment.loadCourseCategories() {
    val base = baseUrl ?: return
    viewLifecycleOwner.lifecycleScope.launch {
        val credentials = ProfileCredentialsStore.getStoredCredentials(requireContext())
        val authService = AuthDependencies.provideAuthService(requireContext(), base)
        val sessionCookie = withContext(Dispatchers.IO) { authService.getStoredToken() }
        val tagsResult = coursesRepository.fetchCourseTags(base, credentials, sessionCookie)
        val tags = tagsResult.getOrElse { emptyList() }
        val mapped = tags.mapNotNull { tag ->
            val id = tag.id?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = tag.name?.trim()?.takeIf { it.isNotEmpty() } ?: id
            CourseCategory(id = id, name = name)
        }
        courseCategories = listOf(
            CourseCategory(id = null, name = getString(R.string.dashboard_courses_category_all))
        ) + mapped
        adapter.updateCategories()
    }
}

fun DashboardCoursePageFragment.loadTagLinks(tagId: String) {
    val cached = tagCourseIdsByTag[tagId]
    if (cached != null) {
        adapter.updateTagFilter(cached)
        return
    }
    val base = baseUrl ?: return
    viewLifecycleOwner.lifecycleScope.launch {
        val credentials = ProfileCredentialsStore.getStoredCredentials(requireContext())
        val authService = AuthDependencies.provideAuthService(requireContext(), base)
        val sessionCookie = withContext(Dispatchers.IO) { authService.getStoredToken() }
        val linksResult = coursesRepository.fetchTagLinks(base, credentials, sessionCookie, tagId)
        val links = linksResult.getOrElse { emptyList() }
        val courseIds = links.mapNotNull { it.linkId?.trim()?.takeIf { id -> id.isNotEmpty() } }.toSet()
        tagCourseIdsByTag[tagId] = courseIds
        if (selectedCategoryId == tagId) {
            adapter.updateTagFilter(courseIds)
        }
    }
}

fun DashboardCoursePageFragment.registerJoinListener() {
    val resultManager = requireActivity().supportFragmentManager
    resultManager.setFragmentResultListener(RESULT_JOINED_COURSE, viewLifecycleOwner) { _, bundle ->
        val joinedCourseId = bundle.getString(KEY_JOINED_COURSE_ID)
        val leftCourse = bundle.getBoolean(KEY_LEFT_COURSE, false)
        if (!joinedCourseId.isNullOrBlank()) {
            myCourseIds = if (leftCourse) {
                myCourseIds.filterNot { it == joinedCourseId }
            } else {
                (myCourseIds + joinedCourseId).distinct()
            }
            needsMyCourseIdsRefresh = true
            synchronized(pendingRefreshTabs) {
                pendingRefreshTabs.addAll(listOf(0, 1, 2))
            }
        }
        resetPagingState()
        adapter.submitCourses(emptyList())
        when (tabPosition) {
            0 -> refreshUserCourses(adapter, refreshLayout)
            1 -> refreshAllCourses(adapter, refreshLayout)
            else -> refreshTeamCourses(adapter, refreshLayout, forceReload = true)
        }
        synchronized(pendingRefreshTabs) {
            pendingRefreshTabs.remove(tabPosition)
        }
    }
}

internal fun DashboardCoursePageFragment.registerCourseLinkListener() {
    requireActivity().supportFragmentManager.setFragmentResultListener(
        AppSectionLink.Section.COURSES.resultKey,
        viewLifecycleOwner,
    ) { _, bundle ->
        AppSectionLink.idFromResult(bundle)?.let { openLinkedCourse(it) }
    }
}

private fun DashboardCoursePageFragment.openLinkedCourse(courseId: String) {
    val base = baseUrl?.takeIf { it.isNotBlank() } ?: return
    val creds = credentials ?: return
    viewLifecycleOwner.lifecycleScope.launch {
        val enrolledIds = coursesRepository.fetchUserCourseIds(base, creds).getOrElse {
            showErrorToast(null)
            return@launch
        }
        val courses = coursesRepository.fetchCourses(base, creds, listOf(courseId)).getOrElse {
            showErrorToast(null)
            return@launch
        }
        val isEnrolled = courseId in enrolledIds
        val progress = if (isEnrolled) {
            coursesRepository.fetchCoursesProgress(base, creds, listOf(courseId)).getOrNull()
        } else {
            null
        }
        val course = courses.toCourseItems(
            getString(R.string.dashboard_courses_title),
            progress,
            emptyMap()
        ).firstOrNull { it.id == courseId }
        if (course == null) {
            Toast.makeText(requireContext(), R.string.deep_link_item_not_found, Toast.LENGTH_LONG).show()
            return@launch
        }
        viewLifecycleOwner.lifecycle.withStarted {
            showCourseDetails(course, isEnrolled)
        }
    }
}

fun DashboardCoursePageFragment.showErrorToast(error: Throwable?) {
    Toast.makeText(
        requireContext(),
        error?.message ?: getString(R.string.dashboard_courses_loading_error),
        Toast.LENGTH_SHORT
    ).show()
}

fun DashboardCoursePageFragment.handleLoadingError(error: Throwable?, refreshLayout: SwipeRefreshLayout?) {
    showErrorToast(error)
    adapter.showEmptyMessage(R.string.dashboard_courses_loading_error)
    refreshLayout?.isRefreshing = false
    showLoadingOverlay(false)
}

fun DashboardCoursePageFragment.refreshUserCourses(
    adapter: CourseAdapter,
    refreshLayout: SwipeRefreshLayout,
    forceRefresh: Boolean = false,
) {
    showLoadingOverlay(true)
    viewLifecycleOwner.lifecycleScope.launch {
        if (isOfflineModeActive() || !NetworkUtils.isDeviceOnline(requireContext())) {
            showOfflineDownloadedCourses(adapter, refreshLayout)
            return@launch
        }
        val base = baseUrl
        val creds = credentials
        if (base.isNullOrBlank() || creds == null) {
            handleMissingCredentials(adapter, refreshLayout)
            return@launch
        }
        val courseIdsResult = coursesRepository.fetchUserCourseIds(base, creds)
        val courseIds = courseIdsResult.getOrElse {
            handleLoadingError(it, refreshLayout)
            return@launch
        }
        myCourseIds = courseIds
        needsMyCourseIdsRefresh = false
        if (courseIds.isEmpty()) {
            adapter.submitCourses(emptyList(), emptyMessageRes = R.string.dashboard_courses_empty)
            refreshLayout.isRefreshing = false
            showLoadingOverlay(false)
            return@launch
        }
        val coursesResult = coursesRepository.fetchCourses(
            base,
            creds,
            courseIds,
            forceRefresh = forceRefresh,
        )
        val courses = coursesResult.getOrElse {
            handleLoadingError(it, refreshLayout)
            return@launch
        }
        val ratings = async { coursesRepository.fetchCourseRatings(base, creds, courseIds) }
        val courseProgress = coursesRepository.fetchCoursesProgress(base, creds, courseIds)
            .onFailure { showErrorToast(it) }
            .getOrNull()
        val mapped = courses.toCourseItems(
            getString(R.string.dashboard_courses_title),
            courseProgress,
            ratings.await().getOrDefault(emptyMap())
        )
        adapter.submitCourses(mapped, forceRefresh, R.string.dashboard_courses_empty)
        adapter.updateDownloadedCourses(OfflineCourseStorage.downloadedCourseIds(requireContext()))
        refreshLayout.isRefreshing = false
        showLoadingOverlay(false)
    }
}

fun DashboardCoursePageFragment.refreshAllCourses(
    adapter: CourseAdapter,
    refreshLayout: SwipeRefreshLayout
) {
    if (isOfflineModeActive() || !NetworkUtils.isDeviceOnline(requireContext())) {
        showOfflineDownloadedCourses(adapter, refreshLayout)
        return
    }
    resetPagingState()
    adapter.submitCourses(emptyList())
    showLoadingOverlay(true)
    loadNextCoursesPage(adapter, refreshLayout)
}

fun DashboardCoursePageFragment.refreshTeamCourses(
    adapter: CourseAdapter,
    refreshLayout: SwipeRefreshLayout,
    forceReload: Boolean
) {
    if (isOfflineModeActive() || !NetworkUtils.isDeviceOnline(requireContext())) {
        showOfflineDownloadedCourses(adapter, refreshLayout)
        return
    }
    val selectedTeamId = DashboardTeamSelectionPreferences.getSelectedTeamId(requireContext())
    val selectedTeamName = DashboardTeamSelectionPreferences.getSelectedTeamName(requireContext())
    if (selectedTeamId.isNullOrBlank() || selectedTeamName.isNullOrBlank()) {
        adapter.submitCourses(emptyList())
        refreshLayout.isRefreshing = false
        showLoadingOverlay(false)
        showEmptyState(getString(R.string.dashboard_teams_select_team_hint))
        currentTeamId = null
        return
    }

    val unchangedSelection = selectedTeamId == currentTeamId && !forceReload
    if (unchangedSelection && adapter.hasCourses()) {
        hideEmptyState()
        refreshLayout.isRefreshing = false
        showLoadingOverlay(false)
        return
    }

    hideEmptyState()
    showLoadingOverlay(true)
    currentTeamId = selectedTeamId

    viewLifecycleOwner.lifecycleScope.launch {
        fetchAndSubmitTeamCourses(adapter, refreshLayout, selectedTeamId, forceReload)
    }
}

private suspend fun DashboardCoursePageFragment.fetchAndSubmitTeamCourses(
    adapter: CourseAdapter,
    refreshLayout: SwipeRefreshLayout,
    selectedTeamId: String,
    forceReload: Boolean,
) {
    val base = baseUrl
    val creds = credentials
    if (base.isNullOrBlank() || creds == null) {
        handleMissingCredentials(adapter, refreshLayout)
        return
    }

    ensureUserCourseIds()

    val coursesResult = coursesRepository.fetchTeamCourses(
        base,
        creds,
        selectedTeamId,
        forceRefresh = forceReload,
    )
    val courses = coursesResult.getOrElse {
        handleLoadingError(it, refreshLayout)
        return
    }
    val ratings = coursesRepository.fetchCourseRatings(base, creds, courses.mapNotNull { it.id })
    val mapped = courses.toCourseItems(
        getString(R.string.dashboard_courses_title),
        progressByCourse = null,
        ratingByCourse = ratings.getOrDefault(emptyMap())
    )
    adapter.submitCourses(mapped, forceReload, R.string.dashboard_courses_empty)
    refreshLayout.isRefreshing = false
    showLoadingOverlay(false)
}

fun DashboardCoursePageFragment.handleJoinCourse(course: CourseItem) {
    showLoadingOverlay(true)
    viewLifecycleOwner.lifecycleScope.launch {
        val base = baseUrl
        val creds = credentials
        if (base.isNullOrBlank() || creds == null) {
            handleMissingCredentials()
            return@launch
        }

        coursesRepository.joinCourse(base, creds, course.id).onFailure { error ->
            showErrorToast(error)
        }.onSuccess {
            myCourseIds = (myCourseIds + course.id).distinct()
            needsMyCourseIdsRefresh = true
            synchronized(pendingRefreshTabs) {
                pendingRefreshTabs.addAll(listOf(0, 1, 2))
            }
            resetPagingState()
            adapter.submitCourses(emptyList())
            when (tabPosition) {
                0 -> refreshUserCourses(adapter, refreshLayout)
                1 -> refreshAllCourses(adapter, refreshLayout)
                2 -> refreshTeamCourses(adapter, refreshLayout, forceReload = true)
            }
            requireActivity().supportFragmentManager.setFragmentResult(
                RESULT_JOINED_COURSE,
                Bundle().apply {
                    putString(KEY_JOINED_COURSE_ID, course.id)
                }
            )
        }

        showLoadingOverlay(false)
    }
}

fun DashboardCoursePageFragment.handleLeaveCourse(course: CourseItem) {
    showLoadingOverlay(true)
    viewLifecycleOwner.lifecycleScope.launch {
        val base = baseUrl
        val creds = credentials
        if (base.isNullOrBlank() || creds == null) {
            handleMissingCredentials()
            return@launch
        }

        coursesRepository.leaveCourse(base, creds, course.id).onFailure { error ->
            showErrorToast(error)
        }.onSuccess {
            myCourseIds = myCourseIds.filterNot { it == course.id }
            needsMyCourseIdsRefresh = true
            synchronized(pendingRefreshTabs) {
                pendingRefreshTabs.addAll(listOf(0, 1, 2))
            }
            resetPagingState()
            adapter.submitCourses(emptyList())
            when (tabPosition) {
                0 -> refreshUserCourses(adapter, refreshLayout)
                1 -> refreshAllCourses(adapter, refreshLayout)
                else -> refreshTeamCourses(adapter, refreshLayout, forceReload = true)
            }
            requireActivity().supportFragmentManager.setFragmentResult(
                RESULT_JOINED_COURSE,
                Bundle().apply {
                    putString(KEY_JOINED_COURSE_ID, course.id)
                    putBoolean(KEY_LEFT_COURSE, true)
                }
            )
        }

        showLoadingOverlay(false)
    }
}

fun DashboardCoursePageFragment.handleMissingCredentials(
    adapter: CourseAdapter? = null,
    refreshLayout: SwipeRefreshLayout? = null
) {
    Toast.makeText(
        requireContext(),
        getString(R.string.dashboard_courses_missing_credentials),
        Toast.LENGTH_SHORT
    ).show()
    adapter?.submitCourses(emptyList())
    refreshLayout?.isRefreshing = false
    showLoadingOverlay(false)
    redirectToLogin()
}

fun DashboardCoursePageFragment.redirectToLogin() {
    val currentActivity = activity ?: return
    val intent = Intent(currentActivity, MyPlanetLite::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
    startActivity(intent)
    currentActivity.finish()
}

fun DashboardCoursePageFragment.loadNextCoursesPage(
    adapter: CourseAdapter,
    refreshLayout: SwipeRefreshLayout?
) {
    if (isOfflineModeActive() || !NetworkUtils.isDeviceOnline(requireContext())) {
        showOfflineDownloadedCourses(adapter, refreshLayout)
        return
    }
    if (isPaging || !hasMorePages) {
        refreshLayout?.isRefreshing = false
        return
    }
    val base = baseUrl
    val creds = credentials
    if (base.isNullOrBlank() || creds == null) {
        hasMorePages = false
        handleMissingCredentials(refreshLayout = refreshLayout)
        return
    }
    isPaging = true
    showLoadingOverlay(true)
    viewLifecycleOwner.lifecycleScope.launch {
        val excludedIds = if (tabPosition == 1) ensureUserCourseIds() else emptyList()
        val pageResult = coursesRepository.fetchCoursesByParent(
            base,
            creds,
            excludedIds,
            currentSkip,
            pageSize
        ).getOrElse {
            handleLoadCoursesError(it, refreshLayout)
            return@launch
        }
        val ratings = coursesRepository.fetchCourseRatings(base, creds, pageResult.courses.mapNotNull { it.id })
        handleLoadCoursesSuccess(pageResult, ratings.getOrDefault(emptyMap()), adapter, refreshLayout)
    }
}

suspend fun DashboardCoursePageFragment.flushPendingSurveyOutbox() {
    localSurveyRepository.flushPendingSurveyOutbox()
}

suspend fun DashboardCoursePageFragment.ensureUserCourseIds(): List<String> {
    if (myCourseIds.isNotEmpty() && !needsMyCourseIdsRefresh) return myCourseIds

    val base = baseUrl
    val creds = credentials
    if (base.isNullOrBlank() || creds == null) {
        return emptyList()
    }

    val result = coursesRepository.fetchUserCourseIds(base, creds)
    val ids = result.getOrElse {
        showErrorToast(it)
        emptyList()
    }
    myCourseIds = ids
    needsMyCourseIdsRefresh = false
    return myCourseIds
}

fun DashboardCoursePageFragment.maybeHandlePendingJoinRefresh() {
    val shouldRefresh = synchronized(pendingRefreshTabs) {
        pendingRefreshTabs.contains(tabPosition)
    }
    if (!shouldRefresh) return

    synchronized(pendingRefreshTabs) {
        pendingRefreshTabs.remove(tabPosition)
    }

    showLoadingOverlay(true)
    when (tabPosition) {
        0 -> refreshUserCourses(adapter, refreshLayout)
        1 -> refreshAllCourses(adapter, refreshLayout)
        else -> refreshTeamCourses(adapter, refreshLayout, forceReload = true)
    }
}

fun DashboardCoursePageFragment.handleLoadCoursesError(
    error: Throwable,
    refreshLayout: SwipeRefreshLayout?
) {
    handleLoadingError(error, refreshLayout)
    isPaging = false
    hasMorePages = false
}

fun DashboardCoursePageFragment.handleLoadCoursesSuccess(
    pageResult: org.ole.planet.myplanet.lite.dashboard.DashboardCoursesRepository.PagedCourses,
    ratingByCourse: Map<String, Double>,
    adapter: CourseAdapter,
    refreshLayout: SwipeRefreshLayout?
) {
    val mapped = pageResult.courses.toCourseItems(
        getString(R.string.dashboard_courses_title),
        progressByCourse = null,
        ratingByCourse = ratingByCourse
    )
    if (currentSkip == 0) {
        adapter.submitCourses(mapped, emptyMessageRes = R.string.dashboard_courses_empty)
    } else {
        adapter.appendCourses(mapped)
    }
    currentSkip += pageResult.fetchedCount
    hasMorePages = pageResult.hasMore && pageResult.fetchedCount > 0
    isPaging = false
    refreshLayout?.isRefreshing = false
    showLoadingOverlay(false)
}
