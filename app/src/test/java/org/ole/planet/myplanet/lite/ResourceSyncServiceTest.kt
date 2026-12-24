package org.ole.planet.myplanet.lite

import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.ole.planet.myplanet.lite.dashboard.DashboardResourcesRepository
import org.ole.planet.myplanet.lite.dashboard.DashboardResourcesRepository.ResourceDocument

@OptIn(ExperimentalCoroutinesApi::class)
class ResourceSyncServiceTest {

    private lateinit var repository: DashboardResourcesRepository
    private lateinit var downloadService: ResourceDownloadService
    private lateinit var service: ResourceSyncService

    @Before
    fun setUp() {
        repository = mock()
        downloadService = mock()
        service = ResourceSyncService(repository, downloadService)
    }

    @Test
    fun `fetchCommunityResources filters duplicates and maps correctly`() = runTest {
        val doc1 = ResourceDocument(
            id = "id1",
            title = "Title 1",
            filename = "file1.pdf",
            createdDate = 1600000000000L,
            mediaType = "pdf",
            isDownloadable = true,
            attachments = null
        )
        val doc2 = ResourceDocument(
            id = "id2",
            title = "",
            filename = "file2.pdf",
            createdDate = null,
            mediaType = null,
            isDownloadable = "true",
            attachments = null
        )
        val doc1DuplicateWithDifferentFile = doc1.copy(filename = "file1-copy.pdf")

        whenever(repository.fetchCommunityResources(
            baseUrl = any(),
            sessionCookie = anyOrNull(),
            searchQuery = any(),
            mediaTypeFilter = anyOrNull(),
            sortBy = eq("title"),
            sortDescending = eq(false),
            limit = eq(100),
            skip = eq(0),
            subjectFilter = anyOrNull(),
            levelFilter = anyOrNull(),
            includedIds = anyOrNull()
        )).doReturn(Result.success(listOf(doc1, doc2, doc1DuplicateWithDifferentFile)))

        val mockFile = mock<File>()
        whenever(mockFile.exists()).doReturn(true)
        whenever(downloadService.findLocalResourceFile(eq("id1"), eq("file1.pdf"), eq(false))).doReturn(mockFile)
        whenever(downloadService.findLocalResourceFile(eq("id2"), eq("file2.pdf"), eq(false))).doReturn(null)

        val result = service.fetchCommunityResources(
            baseUrl = "http://base",
            sessionCookie = "cookie",
            searchQuery = "query",
            mediaTypeFilter = null,
            isSortDescending = false,
            skip = 0,
            limit = 100,
            existingKeys = setOf()
        )

        assertEquals(2, result.page.size)

        val ui1 = result.page[0]
        assertEquals("id1", ui1.id)
        assertEquals("Title 1", ui1.name)
        assertEquals("file1.pdf", ui1.filename)
        assertEquals("PDF", ui1.type)
        assertTrue(ui1.isDownloaded)
        assertTrue(ui1.isDownloadable)
        assertFalse(ui1.isTeamResource)

        val ui2 = result.page[1]
        assertEquals("id2", ui2.id)
        assertEquals("file2.pdf", ui2.name)
        assertEquals("file2.pdf", ui2.filename)
        assertEquals("PDF", ui2.type)
        assertFalse(ui2.isDownloaded)
        assertTrue(ui2.isDownloadable)
    }

    @Test
    fun `fetchCommunityResources filters against existing keys`() = runTest {
        val doc1 = ResourceDocument("id1", "Title 1", "file1.pdf", null, null, null, null)

        whenever(repository.fetchCommunityResources(
            any(), anyOrNull(), any(), anyOrNull(), any(), any(), any(), any(), anyOrNull(), anyOrNull(), anyOrNull()
        )).doReturn(Result.success(listOf(doc1)))

        val existingKey = "id1"

        val result = service.fetchCommunityResources(
            baseUrl = "http://base",
            sessionCookie = null,
            searchQuery = "",
            mediaTypeFilter = null,
            isSortDescending = false,
            skip = 0,
            limit = 100,
            existingKeys = setOf(existingKey)
        )

        assertTrue(result.page.isEmpty())
    }

    @Test
    fun `fetchTeamResources appends and deduplicates`() = runTest {
        val doc1 = ResourceDocument("id1", "Title 1", "file1.pdf", null, null, null, null)
        val doc2 = ResourceDocument("id2", "Title 2", "file2.pdf", null, null, null, null)

        whenever(repository.fetchTeamResources(
            any()
        )).doReturn(Result.success(listOf(doc1, doc2)))

        val downloadedResource = ResourceUi(
            id = "id1",
            filename = "file1.pdf",
            name = "Title 1",
            type = "PDF",
            date = "-",
            createdDate = null,
            isDownloaded = true,
            isDownloadable = true,
            isTeamResource = true
        )

        val result = service.fetchTeamResources(
            baseUrl = "http://base",
            sessionCookie = null,
            username = "user",
            password = "pwd",
            teamId = "team1",
            searchQuery = "",
            mediaTypeFilter = null,
            isSortDescending = false,
            limit = 100,
            downloadedResources = listOf(downloadedResource)
        )

        assertFalse(result.failed)
        assertEquals(2, result.items.size)
        assertEquals(downloadedResource, result.items[0])
        assertEquals("id2", result.items[1].id)
    }

    @Test
    fun `fetchTeamResources keeps only shelf resources and opens the chosen attachment`() = runTest {
        val attachment = DashboardResourcesRepository.ResourceAttachment("text/html")
        val bundle = ResourceDocument(
            id = "id1",
            title = "Bundle",
            filename = "bundle.zip",
            createdDate = null,
            mediaType = "HTML",
            isDownloadable = true,
            attachments = mapOf("css/site.css" to attachment, "web/index.html" to attachment),
            subject = listOf("Science"),
            level = "Graduate"
        )
        val other = ResourceDocument("id2", "Title 2", "file2.pdf", null, null, null, null)
        whenever(repository.fetchTeamResources(any())).doReturn(Result.success(listOf(bundle, other)))

        val result = service.fetchTeamResources(
            baseUrl = "http://base",
            sessionCookie = null,
            username = "user",
            password = "pwd",
            teamId = "team1",
            searchQuery = "",
            mediaTypeFilter = null,
            isSortDescending = false,
            limit = 100,
            downloadedResources = emptyList(),
            filters = ResourceFilters(shelfIds = setOf("id1"))
        )

        val item = result.items.single()
        assertEquals("web/index.html", item.filename)
        assertEquals(listOf("Science"), item.subjects)
        assertEquals(listOf("Graduate"), item.levels)
    }

    @Test
    fun `fetchTeamResources reports a failed request`() = runTest {
        whenever(repository.fetchTeamResources(any())).doReturn(Result.failure(Exception("Network Error")))

        val result = service.fetchTeamResources(
            baseUrl = "http://base",
            sessionCookie = null,
            username = "user",
            password = "pwd",
            teamId = "team1",
            searchQuery = "",
            mediaTypeFilter = null,
            isSortDescending = false,
            limit = 100,
            downloadedResources = emptyList()
        )

        assertTrue(result.failed)
        assertTrue(result.items.isEmpty())
    }

    @Test
    fun `downloadResource returns true on success`() = runTest {
        val item = ResourceUi("id1", "file1.pdf", "Title", "PDF", "-", null, false, true, false)
        val bytes = byteArrayOf(1, 2, 3)
        val file = File("dummy")

        whenever(repository.downloadResourceBytes(any(), anyOrNull(), eq("id1"), eq("file1.pdf"), anyOrNull()))
            .doReturn(Result.success(bytes))
        whenever(downloadService.saveDownloadedResourceFile(eq(item), eq(bytes)))
            .doReturn(file)

        val success = service.downloadResource("http://base", null, item)

        assertTrue(success)
        verify(downloadService).upsertDownloadedResource(item.copy(isDownloaded = true))
    }

    @Test
    fun `downloadResource returns false when save fails`() = runTest {
        val item = ResourceUi("id1", "file1.pdf", "Title", "PDF", "-", null, false, true, false)
        val bytes = byteArrayOf(1, 2, 3)

        whenever(repository.downloadResourceBytes(any(), anyOrNull(), eq("id1"), eq("file1.pdf"), anyOrNull()))
            .doReturn(Result.success(bytes))
        whenever(downloadService.saveDownloadedResourceFile(eq(item), eq(bytes)))
            .doReturn(null)

        val success = service.downloadResource("http://base", null, item)

        assertFalse(success)
        verify(downloadService, never()).upsertDownloadedResource(any())
    }

    @Test
    fun `downloadResource returns false when download fails`() = runTest {
        val item = ResourceUi("id1", "file1.pdf", "Title", "PDF", "-", null, false, true, false)

        whenever(repository.downloadResourceBytes(any(), anyOrNull(), eq("id1"), eq("file1.pdf"), anyOrNull()))
            .doReturn(Result.failure(Exception("Network Error")))

        val success = service.downloadResource("http://base", null, item)

        assertFalse(success)
        verify(downloadService, never()).saveDownloadedResourceFile(any(), any())
    }
}
