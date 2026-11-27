package org.ole.planet.myplanet.lite

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.ole.planet.myplanet.lite.dashboard.DashboardNewsRepository.NewsDocument
import org.ole.planet.myplanet.lite.dashboard.DashboardNewsRepository.NewsImage
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DashboardNewsItemMapperWebpTest {
    @Test
    fun webpImagesFromMarkdownAndImageEntriesAppearInFeed() {
        val document = NewsDocument(
            id = "post", revision = null, docType = null, time = null, createdOn = null,
            parentCode = null, user = null, replyTo = null, viewIn = null, messageType = null,
            messagePlanetCode = null, message = "![](resources/one/photo.webp)",
            images = listOf(NewsImage("two", "other.webp", null)), updatedDate = null, isDeleted = null,
        )
        val item = DashboardNewsItemMapper(ApplicationProvider.getApplicationContext())
            .map(document, 0, null, null, false)
        assertEquals(listOf("resources/one/photo.webp", "resources/two/other.webp"), item?.imagePaths)
    }
}
