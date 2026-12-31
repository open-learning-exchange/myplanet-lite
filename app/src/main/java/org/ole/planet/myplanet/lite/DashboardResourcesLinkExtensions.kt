package org.ole.planet.myplanet.lite

import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import kotlinx.coroutines.launch
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.util.AppSectionLink

internal fun DashboardResourcesPageFragment.registerResourceLinkListener() {
    requireActivity().supportFragmentManager.setFragmentResultListener(
        AppSectionLink.Section.RESOURCES.resultKey,
        viewLifecycleOwner,
    ) { _, bundle ->
        AppSectionLink.idFromResult(bundle)?.let { openLinkedResource(it) }
    }
}

private fun DashboardResourcesPageFragment.openLinkedResource(resourceId: String) {
    val appContext = requireContext().applicationContext
    val base = DashboardServerPreferences.getServerBaseUrl(appContext)?.takeIf { it.isNotBlank() } ?: return
    viewLifecycleOwner.lifecycleScope.launch {
        val cookie = runCatching {
            AuthDependencies.provideAuthService(appContext, base).getStoredToken()
        }.getOrNull()
        val result = resourceSyncService.fetchCommunityResources(
            baseUrl = base,
            sessionCookie = cookie,
            searchQuery = "",
            mediaTypeFilter = null,
            isSortDescending = false,
            skip = 0,
            limit = 1,
            existingKeys = emptySet(),
            filters = ResourceFilters(shelfIds = setOf(resourceId)),
        )
        val item = result.page.firstOrNull { it.id == resourceId }
        if (item == null) {
            val message = if (result.failed) {
                R.string.dashboard_resources_loading_error
            } else {
                R.string.deep_link_item_not_found
            }
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            return@launch
        }
        viewLifecycleOwner.lifecycle.withStarted {
            openResource(item)
        }
    }
}
