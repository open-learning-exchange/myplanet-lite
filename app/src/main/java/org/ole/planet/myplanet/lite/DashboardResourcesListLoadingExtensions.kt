package org.ole.planet.myplanet.lite

import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.dashboard.DashboardTeamSelectionPreferences
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore
import org.ole.planet.myplanet.lite.profile.StoredCredentials

internal fun DashboardResourcesPageFragment.refreshContent(forceRefresh: Boolean = false) {
        val content = contentView ?: return
        val empty = emptyView ?: return
        val list = resourcesList ?: return
        val offlineMode = isResourcesOfflineMode()
        restoreCachedShelf()
        addResourceFab?.isVisible = !offlineMode && (!isTeamResourcesTab || hasSelectedTeam())

        if (isTeamResourcesTab) {
            refreshTeamResources(content, empty, list, offlineMode, forceRefresh)
        } else {
            refreshMainResources(content, empty, list, offlineMode, forceRefresh)
        }
    }

internal fun DashboardResourcesPageFragment.isResourcesOfflineMode(): Boolean =
    (activity as? DashboardActivity)?.isOfflineModeActive() == true ||
        (activity as? TeamsDashboard)?.isOfflineModeActive() == true

private fun DashboardResourcesPageFragment.refreshTeamResources(
    content: View,
    empty: TextView,
    list: RecyclerView,
    offlineMode: Boolean,
    forceRefresh: Boolean
) {
    if (offlineMode) {
        content.isVisible = true
        empty.isVisible = false
        showDownloadedResourcesOnly(list)
        finishResourcesLoading()
        return
    }
    if (!hasSelectedTeam()) {
        content.isVisible = false
        empty.text = getString(R.string.dashboard_teams_select_team_hint)
        empty.isVisible = true
        finishResourcesLoading()
        return
    }

    content.isVisible = true
    empty.isVisible = false
    if (forceRefresh || !hasLoadedTeamResources) {
        loadTeamResources(forceRefresh)
        return
    }
    val currentAdapter = list.adapter as? ResourceExplorerAdapter
    if (currentAdapter == null) {
        list.adapter = createResourceAdapter(teamResourcesItems.toList())
    } else {
        currentAdapter.replaceResources(teamResourcesItems)
    }
    finishResourcesLoading()
}

private fun DashboardResourcesPageFragment.refreshMainResources(
    content: View,
    empty: TextView,
    list: RecyclerView,
    offlineMode: Boolean,
    forceRefresh: Boolean
) {
    content.isVisible = true
    empty.isVisible = false
    if (offlineMode) {
        showDownloadedResourcesOnly(list)
        finishResourcesLoading()
        return
    }
    if (forceRefresh || !hasLoadedMainResources) {
        resetMainResourcesAndLoad()
        return
    }
    val currentAdapter = list.adapter as? ResourceExplorerAdapter
    if (currentAdapter == null) {
        list.adapter = createResourceAdapter(mainResourcesItems.toList())
    } else {
        currentAdapter.replaceResources(mainResourcesItems)
    }
    finishResourcesLoading()
}

internal fun DashboardResourcesPageFragment.showDownloadedResourcesOnly(list: RecyclerView) {
        val downloadedResources = loadDownloadedResourcesFiltered().toMutableList()
        ResourceSearchEngine.sortResources(downloadedResources, selectedSortBy, isSortDescending)
        if (isTeamResourcesTab) {
            teamResourcesItems.clear()
            teamResourcesItems.addAll(downloadedResources)
        } else {
            mainResourcesItems.clear()
            mainResourcesItems.addAll(downloadedResources)
        }
        list.adapter = createResourceAdapter(downloadedResources)
    }

internal fun DashboardResourcesPageFragment.resetMainResourcesAndLoad() {
        mainResourcesRequest++
        mainResourcesSkip = 0
        hasMoreMainResources = true
        isLoadingMainResources = false
        hasLoadedMainResources = false
        mainResourcesItems.clear()
        mainResourcesItems.addAll(loadDownloadedResourcesFiltered())
        ResourceSearchEngine.sortResources(mainResourcesItems, selectedSortBy, isSortDescending)
        resourcesList?.adapter = createResourceAdapter(mainResourcesItems.toList())
        loadMoreMainResources()
    }

internal fun DashboardResourcesPageFragment.loadMoreMainResources() {
        if (isLoadingMainResources || !hasMoreMainResources) {
            return
        }
        val context = context ?: return
        val list = resourcesList ?: return
        val resolvedBaseUrl = DashboardServerPreferences.getServerBaseUrl(context)
        if (resolvedBaseUrl.isNullOrBlank()) {
            list.adapter = createResourceAdapter(mainResourcesItems.toList())
            finishResourcesLoading()
            return
        }
        baseUrl = resolvedBaseUrl

        isLoadingMainResources = true
        val requestId = mainResourcesRequest
        lifecycleScope.launch {
            sessionCookie = runCatching {
                AuthDependencies.provideAuthService(requireContext().applicationContext, resolvedBaseUrl)
                    .getStoredToken()
            }.getOrNull()

            prepareShelf(resolvedBaseUrl)
            if (requestId != mainResourcesRequest) return@launch
            val fetchResult = resourceSyncService.fetchCommunityResources(
                baseUrl = resolvedBaseUrl,
                sessionCookie = sessionCookie,
                searchQuery = searchQuery,
                mediaTypeFilter = selectedMediaType,
                isSortDescending = isSortDescending,
                skip = mainResourcesSkip,
                limit = DashboardResourcesPageFragment.MAIN_RESOURCES_PAGE_SIZE,
                existingKeys = mainResourcesItems.map { it.resourceIdentityKey() }.toSet(),
                filters = currentResourceFilters()
            )
            if (requestId != mainResourcesRequest) return@launch
            isLoadingMainResources = false
            if (isAdded) {
                processMainResourcesResult(list, fetchResult)
            }
        }
    }

private fun DashboardResourcesPageFragment.processMainResourcesResult(
    list: RecyclerView,
    fetchResult: MainResourcesFetchResult
) {
    val items = fetchResult.page
    mainResourcesItems.addAll(items)
    if (isShelfOnly) mainResourcesItems.removeAll { it.id !in shelfResourceIds }
    ResourceSearchEngine.sortResources(mainResourcesItems, selectedSortBy, isSortDescending)
    val currentAdapter = list.adapter as? ResourceExplorerAdapter
    if (currentAdapter == null || mainResourcesSkip == 0) {
        list.adapter = createResourceAdapter(mainResourcesItems.toList())
    } else {
        currentAdapter.replaceResources(mainResourcesItems)
    }
    mainResourcesSkip += fetchResult.serverCount
    hasMoreMainResources = fetchResult.serverCount >= DashboardResourcesPageFragment.MAIN_RESOURCES_PAGE_SIZE
    hasLoadedMainResources = hasLoadedMainResources || !fetchResult.failed
    finishResourcesLoading(fetchResult.failed)
    loadResourceRatings(mainResourcesItems)
}

internal fun DashboardResourcesPageFragment.loadTeamResources(force: Boolean = false) {
        if (isLoadingTeamResources && !force) {
            return
        }
        val context = context ?: return
        val list = resourcesList ?: return
        val teamId = DashboardTeamSelectionPreferences.getSelectedTeamId(context).orEmpty()
        val resolvedBaseUrl = DashboardServerPreferences.getServerBaseUrl(context)
        val credentials = ProfileCredentialsStore.getStoredCredentials(context.applicationContext)
        if (teamId.isBlank() || resolvedBaseUrl.isNullOrBlank()) {
            teamResourcesItems.clear()
            list.adapter = createResourceAdapter(emptyList<ResourceUi>())
            finishResourcesLoading()
            return
        }
        baseUrl = resolvedBaseUrl
        isLoadingTeamResources = true
        fetchAndDisplayTeamResources(resolvedBaseUrl, teamId, credentials, list)
    }

    private fun DashboardResourcesPageFragment.fetchAndDisplayTeamResources(
        resolvedBaseUrl: String,
        teamId: String,
        credentials: StoredCredentials?,
        list: RecyclerView
    ) {
        val requestId = ++teamResourcesRequest
        lifecycleScope.launch {
            sessionCookie = runCatching {
                AuthDependencies.provideAuthService(requireContext().applicationContext, resolvedBaseUrl)
                    .getStoredToken()
            }.getOrNull()

            prepareShelf(resolvedBaseUrl)
            if (requestId != teamResourcesRequest) return@launch
            val fetchResult = resourceSyncService.fetchTeamResources(
                baseUrl = resolvedBaseUrl,
                sessionCookie = sessionCookie,
                username = credentials?.username,
                password = credentials?.password,
                teamId = teamId,
                searchQuery = searchQuery,
                mediaTypeFilter = selectedMediaType,
                isSortDescending = isSortDescending,
                limit = DashboardResourcesPageFragment.TEAM_RESOURCES_LIMIT,
                downloadedResources = loadDownloadedResourcesFiltered(),
                filters = currentResourceFilters()
            )
            if (requestId != teamResourcesRequest) return@launch
            isLoadingTeamResources = false
            if (isAdded) {
                processTeamResourcesResult(list, fetchResult)
            }
        }
    }

private fun DashboardResourcesPageFragment.processTeamResourcesResult(
    list: RecyclerView,
    fetchResult: TeamResourcesFetchResult
) {
    teamResourcesItems.clear()
    teamResourcesItems.addAll(fetchResult.items)
    ResourceSearchEngine.sortResources(teamResourcesItems, selectedSortBy, isSortDescending)
    hasLoadedTeamResources = !fetchResult.failed
    list.adapter = createResourceAdapter(teamResourcesItems.toList())
    finishResourcesLoading(fetchResult.failed)
    loadResourceRatings(teamResourcesItems)
}

internal fun DashboardResourcesPageFragment.finishResourcesLoading(failed: Boolean = false) {
    swipeRefreshLayout?.isRefreshing = false
    searchProgressView?.isVisible = false
    updateResourcesEmptyMessage(failed)
}

private fun DashboardResourcesPageFragment.updateResourcesEmptyMessage(failed: Boolean) {
    if (contentView?.isVisible != true) return
    val empty = emptyView ?: return
    val items = if (isTeamResourcesTab) teamResourcesItems else mainResourcesItems
    empty.isVisible = items.isEmpty()
    if (items.isNotEmpty()) return
    empty.setText(
        when {
            isResourcesOfflineMode() -> R.string.dashboard_resources_offline_empty
            failed -> R.string.dashboard_resources_loading_error
            isShelfOnly && shelfResourceIds.isEmpty() -> R.string.dashboard_resources_my_library_empty
            else -> R.string.dashboard_resources_empty
        }
    )
}
