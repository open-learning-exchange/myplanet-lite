package org.ole.planet.myplanet.lite

import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.dashboard.RatingType
import org.ole.planet.myplanet.lite.profile.CurrentUserSession
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore

private val PRIVATE_USER_FIELDS =
    listOf("derived_key", "iterations", "password_scheme", "salt", "key", "iv", "password", "password_sha", "_attachments")

internal fun DashboardResourcesPageFragment.setupLibraryFilters(view: View) {
    setupCatalogSpinner(
        spinner = view.findViewById(R.id.resourcesSubjectSpinner),
        allLabel = R.string.dashboard_resources_filter_subject_all,
        labels = R.array.dashboard_resources_subjects,
        values = ResourceCatalog.SUBJECTS,
        current = { selectedSubject },
        select = { selectedSubject = it },
    )
    setupCatalogSpinner(
        spinner = view.findViewById(R.id.resourcesLevelSpinner),
        allLabel = R.string.dashboard_resources_filter_level_all,
        labels = R.array.dashboard_resources_levels,
        values = ResourceCatalog.LEVELS,
        current = { selectedLevel },
        select = { selectedLevel = it },
    )
    val chip: Chip = view.findViewById(R.id.resourcesMyLibraryChip)
    chip.isChecked = isShelfOnly
    chip.setOnCheckedChangeListener { _, isChecked ->
        if (isChecked != isShelfOnly) {
            isShelfOnly = isChecked
            reloadWithFilters()
        }
    }
}

private fun DashboardResourcesPageFragment.setupCatalogSpinner(
    spinner: Spinner,
    @StringRes allLabel: Int,
    labels: Int,
    values: List<String>,
    current: () -> String?,
    select: (String?) -> Unit,
) {
    val context = requireContext()
    val options = listOf(getString(allLabel)) + context.resources.getStringArray(labels)
    spinner.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, options)
    spinner.setSelection(values.indexOf(current()) + 1)
    spinner.onItemSelectedListener =
        object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val next = values.getOrNull(position - 1)
                if (next != current()) {
                    select(next)
                    reloadWithFilters()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
}

private fun DashboardResourcesPageFragment.reloadWithFilters() {
    hasLoadedMainResources = false
    hasLoadedTeamResources = false
    refreshContent(forceRefresh = true)
}

internal fun DashboardResourcesPageFragment.currentResourceFilters(): ResourceFilters =
    ResourceFilters(
        subject = selectedSubject,
        level = selectedLevel,
        shelfIds = shelfResourceIds.takeIf { isShelfOnly },
    )

internal fun DashboardResourcesPageFragment.createResourceAdapter(items: List<ResourceUi>): ResourceExplorerAdapter =
    ResourceExplorerAdapter(
        items,
        resourceDownloadProgress,
        ::openResource,
        ::onSecondaryAction,
        ResourceLibraryBinding(
            isInShelf = { it.id in shelfResourceIds },
            ratingFor = { resourceRatings[it.id] },
            onToggleShelf = ::toggleShelf,
            onRate = ::showRatingDialog,
        ),
    )

internal fun DashboardResourcesPageFragment.restoreCachedShelf() {
    if (hasLoadedShelf || shelfResourceIds.isNotEmpty()) return
    val context = context ?: return
    shelfResourceIds = ResourceShelfCache.load(context)
}

internal suspend fun DashboardResourcesPageFragment.prepareShelf(baseUrl: String) {
    if (hasLoadedShelf) return
    if (isShelfOnly) {
        loadShelf(baseUrl)
    } else {
        lifecycleScope.launch { loadShelf(baseUrl) }
    }
}

private suspend fun DashboardResourcesPageFragment.loadShelf(baseUrl: String) {
    val appContext = context?.applicationContext ?: return
    val credentials = ProfileCredentialsStore.getStoredCredentials(appContext) ?: return
    libraryRepository.fetchShelfResourceIds(baseUrl, credentials).onSuccess { updateShelf(it) }
}

private fun DashboardResourcesPageFragment.updateShelf(ids: Set<String>) {
    shelfResourceIds = ids
    hasLoadedShelf = true
    context?.let { ResourceShelfCache.save(it, ids) }
    notifyLibraryChanged()
}

private fun DashboardResourcesPageFragment.notifyLibraryChanged() {
    (resourcesList?.adapter as? ResourceExplorerAdapter)?.notifyLibraryChanged()
}

internal fun DashboardResourcesPageFragment.loadResourceRatings(items: List<ResourceUi>) {
    val appContext = context?.applicationContext ?: return
    val currentBaseUrl = baseUrl ?: return
    val credentials = ProfileCredentialsStore.getStoredCredentials(appContext) ?: return
    val ids = items.map { it.id }.filter { it.isNotBlank() && it !in resourceRatings }
    if (ids.isEmpty()) return
    lifecycleScope.launch {
        libraryRepository.fetchRatings(currentBaseUrl, credentials, ids).onSuccess { ratings ->
            resourceRatings.putAll(ratings)
            notifyLibraryChanged()
        }
    }
}

internal fun DashboardResourcesPageFragment.toggleShelf(item: ResourceUi) {
    if (!requireConnection()) return
    val currentBaseUrl = DashboardServerPreferences.getServerBaseUrl(requireContext())
    val credentials = ProfileCredentialsStore.getStoredCredentials(requireContext())
    if (currentBaseUrl == null || credentials == null) {
        showLibraryMessage(R.string.dashboard_resources_shelf_error)
        return
    }
    if (!shelfUpdatesInFlight.add(item.id)) return
    val addToShelf = item.id !in shelfResourceIds
    lifecycleScope.launch {
        val result = libraryRepository.setInShelf(currentBaseUrl, credentials, item.id, addToShelf)
        shelfUpdatesInFlight.remove(item.id)
        if (!isAdded) return@launch
        result
            .onSuccess { ids ->
                updateShelf(ids)
                if (isShelfOnly) removeOutsideShelf()
                showLibraryMessage(
                    if (addToShelf) R.string.dashboard_resources_shelf_added else R.string.dashboard_resources_shelf_removed
                )
            }.onFailure { showLibraryMessage(R.string.dashboard_resources_shelf_error) }
    }
}

private fun DashboardResourcesPageFragment.removeOutsideShelf() {
    val items = if (isTeamResourcesTab) teamResourcesItems else mainResourcesItems
    val removed = items.count { it.id !in shelfResourceIds }
    items.removeAll { it.id !in shelfResourceIds }
    if (!isTeamResourcesTab) mainResourcesSkip = (mainResourcesSkip - removed).coerceAtLeast(0)
    (resourcesList?.adapter as? ResourceExplorerAdapter)?.replaceResources(items)
    finishResourcesLoading()
}

internal fun DashboardResourcesPageFragment.showRatingDialog(item: ResourceUi) {
    if (!requireConnection()) return
    if (item.id !in shelfResourceIds) {
        showLibraryMessage(R.string.dashboard_resources_rate_requires_library)
        return
    }
    showRatingDialog(R.string.dashboard_resources_rate_title, item.name, resourceRatings[item.id]) { input ->
        val appContext = requireContext().applicationContext
        val saved = libraryRepository.submitRating(appContext, RatingType.RESOURCE, item.id, item.name, input)
        saved?.updated?.let { resourceRatings[item.id] = it }
        if (saved != null && isAdded) notifyLibraryChanged()
        saved != null
    }
}
internal fun ratingUser(session: CurrentUserSession): JSONObject {
    val username = session.credentials.username
    val document =
        session.profile?.rawDocument
            ?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() }
            ?.takeIf { it.optString("name") == username }
            ?: return JSONObject().put("_id", "org.couchdb.user:$username").put("name", username)
    PRIVATE_USER_FIELDS.forEach { document.remove(it) }
    return document
}

private fun DashboardResourcesPageFragment.requireConnection(): Boolean {
    if (!isResourcesOfflineMode()) return true
    showLibraryMessage(R.string.dashboard_resources_requires_connection)
    return false
}

private fun DashboardResourcesPageFragment.showLibraryMessage(@StringRes message: Int) {
    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
}
