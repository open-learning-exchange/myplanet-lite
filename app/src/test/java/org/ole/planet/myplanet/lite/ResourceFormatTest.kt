package org.ole.planet.myplanet.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceFormatTest {
    @Test
    fun `documents are detected by extension even when the server type is generic`() {
        assertEquals(ResourceFormat.EPUB, ResourceFormat.detect("other", "book.epub"))
        assertEquals(ResourceFormat.HTML, ResourceFormat.detect("HTML", "site/index.html"))
        assertEquals(ResourceFormat.MARKDOWN, ResourceFormat.detect("PDF", "notes.MD"))
        assertEquals(ResourceFormat.CSV, ResourceFormat.detect(null, "data.csv"))
        assertEquals(ResourceFormat.TEXT, ResourceFormat.detect("other", "readme.txt"))
    }

    @Test
    fun `documents are detected by type when the file has no extension`() {
        assertEquals(ResourceFormat.EPUB, ResourceFormat.detect("application/epub+zip", "book"))
        assertEquals(ResourceFormat.MARKDOWN, ResourceFormat.detect("text/markdown", "notes"))
        assertEquals(ResourceFormat.CSV, ResourceFormat.detect("text/csv", "data"))
        assertEquals(ResourceFormat.TEXT, ResourceFormat.detect("text/plain", "notes"))
    }

    @Test
    fun `media and pdf keep their viewers`() {
        assertEquals(ResourceFormat.VIDEO, ResourceFormat.detect("VIDEO", "clip"))
        assertEquals(ResourceFormat.AUDIO, ResourceFormat.detect("audio", "song.mp4"))
        assertEquals(ResourceFormat.IMAGE, ResourceFormat.detect("image", "photo.png"))
        assertEquals(ResourceFormat.PDF, ResourceFormat.detect("PDF", "file.pdf"))
        assertEquals(ResourceFormat.PDF, ResourceFormat.detect(null, "file"))
    }

    @Test
    fun `unsupported files are not sent to the pdf viewer`() {
        assertEquals(ResourceFormat.OTHER, ResourceFormat.detect(null, "letter.docx"))
        assertEquals(ResourceFormat.OTHER, ResourceFormat.detect("other", "file.bin"))
        assertFalse(ResourceFormat.OTHER.isDocument)
        assertTrue(ResourceFormat.EPUB.isDocument)
    }

    @Test
    fun `playback resumes only between the edges`() {
        assertEquals(0L, ResourceProgressStore.resumablePosition(3_000L, 60_000L))
        assertEquals(30_000L, ResourceProgressStore.resumablePosition(30_000L, 60_000L))
        assertEquals(0L, ResourceProgressStore.resumablePosition(58_000L, 60_000L))
    }
}
