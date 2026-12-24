package org.ole.planet.myplanet.lite

import java.util.Locale
import org.ole.planet.myplanet.lite.dashboard.DashboardResourcesRepository
import org.ole.planet.myplanet.lite.util.DateUtils

internal data class MainResourcesFetchResult(
    val page: List<ResourceUi>,
    val serverCount: Int = page.size,
    val failed: Boolean = false
)

internal data class TeamResourcesFetchResult(
    val items: List<ResourceUi>,
    val failed: Boolean = false
)

internal class ResourceSyncService(
    private val repository: DashboardResourcesRepository,
    private val downloadService: ResourceDownloadService
) {
    suspend fun fetchCommunityResources(
        baseUrl: String,
        sessionCookie: String?,
        searchQuery: String,
        mediaTypeFilter: String?,
        isSortDescending: Boolean,
        skip: Int,
        limit: Int,
        existingKeys: Set<String>,
        filters: ResourceFilters = ResourceFilters()
    ): MainResourcesFetchResult {
        val result = repository.fetchCommunityResources(
            baseUrl = baseUrl,
            sessionCookie = sessionCookie,
            searchQuery = searchQuery,
            mediaTypeFilter = mediaTypeFilter,
            sortBy = "title",
            sortDescending = isSortDescending,
            skip = skip,
            limit = limit,
            subjectFilter = filters.subject,
            levelFilter = filters.level,
            includedIds = filters.shelfIds
        )
        val page = result.getOrDefault(emptyList())
        val mutableKeys = existingKeys.toMutableSet()
        val items = page.map { resource ->
            mapToUiModel(resource, isTeamResource = false)
        }.filter { item ->
            val key = item.resourceIdentityKey()
            if (mutableKeys.contains(key)) false else {
                mutableKeys.add(key)
                true
            }
        }
        return MainResourcesFetchResult(items, serverCount = page.size, failed = result.isFailure)
    }

    suspend fun fetchTeamResources(
        baseUrl: String,
        sessionCookie: String?,
        username: String?,
        password: String?,
        teamId: String,
        searchQuery: String,
        mediaTypeFilter: String?,
        isSortDescending: Boolean,
        limit: Int,
        downloadedResources: List<ResourceUi>,
        filters: ResourceFilters = ResourceFilters()
    ): TeamResourcesFetchResult {
        val result = repository.fetchTeamResources(
            DashboardResourcesRepository.TeamResourcesRequest(
                baseUrl = baseUrl,
                sessionCookie = sessionCookie,
                username = username,
                password = password,
                teamId = teamId,
                searchQuery = searchQuery,
                mediaTypeFilter = mediaTypeFilter,
                sortBy = "title",
                sortDescending = isSortDescending,
                limit = limit,
                subjectFilter = filters.subject,
                levelFilter = filters.level
            )
        )
        val page = result.getOrDefault(emptyList())
        val allRemoteItems = page.map { resource ->
            mapToUiModel(resource, isTeamResource = true)
        }.filter { filters.shelfIds == null || it.id in filters.shelfIds }
        val remoteKeys = allRemoteItems.map { it.resourceIdentityKey() }.toSet()
        val downloaded = downloadedResources.filter { remoteKeys.contains(it.resourceIdentityKey()) }
        val existingKeys = downloaded.map { it.resourceIdentityKey() }.toMutableSet()
        val remoteItems = allRemoteItems.filter { item ->
            val key = item.resourceIdentityKey()
            if (existingKeys.contains(key)) false else {
                existingKeys.add(key)
                true
            }
        }
        return TeamResourcesFetchResult(downloaded + remoteItems, failed = result.isFailure)
    }

    suspend fun downloadResource(
        baseUrl: String,
        sessionCookie: String?,
        item: ResourceUi,
        onProgress: ((Int?) -> Unit)? = null
    ): Boolean {
        val bytesResult = repository.downloadResourceBytes(
            baseUrl = baseUrl,
            sessionCookie = sessionCookie,
            resourceId = item.id,
            filename = item.filename,
            onProgress = onProgress
        )
        return bytesResult.fold(
            onSuccess = { bytes ->
                val localFile = downloadService.saveDownloadedResourceFile(item, bytes)
                if (localFile != null) {
                    downloadService.upsertDownloadedResource(item.copy(isDownloaded = true))
                    true
                } else {
                    false
                }
            },
            onFailure = { false }
        )
    }

    private fun mapToUiModel(
        resource: DashboardResourcesRepository.ResourceDocument,
        isTeamResource: Boolean
    ): ResourceUi {
        val id = resource.id?.trim().orEmpty()
        val filename = entryFilename(resource)
        return ResourceUi(
            id = id,
            filename = filename,
            name = resource.title?.takeIf { it.isNotBlank() }
                ?: resource.filename?.takeIf { it.isNotBlank() }
                ?: "-",
            type = resource.mediaType?.uppercase(Locale.ROOT) ?: "PDF",
            date = DateUtils.toDisplayDate(resource.createdDate),
            createdDate = resource.createdDate,
            isDownloaded = downloadService.findLocalResourceFile(id, filename, isTeamResource = isTeamResource)?.exists() == true,
            isDownloadable = ResourceSearchEngine.parseIsDownloadable(resource.isDownloadable),
            isTeamResource = isTeamResource,
            subjects = ResourceCatalog.parseValues(resource.subject),
            levels = ResourceCatalog.parseValues(resource.level)
        )
    }

    private fun entryFilename(resource: DashboardResourcesRepository.ResourceDocument): String {
        val attachments = resource.attachments?.keys.orEmpty()
        val filename = resource.filename?.trim().orEmpty()
        val chosen = resource.openWhichFile?.trim().orEmpty()
        return when {
            chosen in attachments -> chosen
            attachments.isEmpty() || filename in attachments -> filename
            else ->
                attachments.firstOrNull { it.substringAfterLast('/').equals("index.html", ignoreCase = true) }
                    ?: attachments.firstOrNull { ResourceFormat.detect(null, it) == ResourceFormat.HTML }
                    ?: attachments.first()
        }
    }
}
