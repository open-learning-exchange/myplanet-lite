package org.ole.planet.myplanet.lite

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceDocumentContentTest {
    @Test
    fun `csv supports quotes line breaks and escaped quotes`() {
        val preview = ResourceDocumentContent.parseCsv("name,note\r\n\"Ana, María\",\"line 1\nline \"\"2\"\"\"\r\n")
        assertEquals(listOf(listOf("name", "note"), listOf("Ana, María", "line 1\nline \"2\"")), preview.rows)
        assertFalse(preview.truncated)
    }

    @Test
    fun `csv detects semicolons and tabs`() {
        assertEquals(listOf("a", "b,c"), ResourceDocumentContent.parseCsv("a;b,c;\n1;2;3").rows.first().take(2))
        assertEquals(listOf("a", "b"), ResourceDocumentContent.parseCsv("a\tb").rows.first())
    }

    @Test
    fun `csv stops at the row limit`() {
        val preview = ResourceDocumentContent.parseCsv("a\n1\n2\n3", maxRows = 2)
        assertEquals(2, preview.rows.size)
        assertTrue(preview.truncated)
    }

    @Test
    fun `csv page escapes cells and fills missing columns`() {
        val page = ResourceDocumentContent.csvPage(CsvPreview(listOf(listOf("a", "b"), listOf("<script>")), false), null)
        assertTrue(page.contains("<td dir=\"auto\">&lt;script&gt;</td><td dir=\"auto\"></td>"))
    }

    @Test
    fun `text decodes utf8 and falls back to windows 1252`() {
        assertEquals("año", ResourceDocumentContent.decode("\uFEFFaño".toByteArray()))
        assertEquals("año", ResourceDocumentContent.decode(byteArrayOf(0x61, 0xF1.toByte(), 0x6F)))
    }

    @Test
    fun `long text is cut without breaking a character`() {
        val file = File.createTempFile("text", ".txt").apply { writeText("aaañ" + "b".repeat(10)) }
        val preview = ResourceDocumentContent.readText(file, maxBytes = 4)
        assertEquals("aaa", preview.text)
        assertTrue(preview.truncated)
        file.delete()
    }

    @Test
    fun `markdown renders tables and escapes html`() {
        val page = ResourceDocumentContent.markdownPage("# Title\n\n|a|b|\n|-|-|\n|1|2|\n\n<script>x</script>", null)
        assertTrue(page.contains("<h1>Title</h1>"))
        assertTrue(page.contains("<td>1</td>"))
        assertFalse(page.contains("<script>"))
    }

    @Test
    fun `html encoding respects a declared charset`() {
        assertNull(ResourceDocumentContent.htmlEncoding("<meta charset=\"latin1\">".toByteArray()))
        assertEquals("utf-8", ResourceDocumentContent.htmlEncoding("<p>año</p>".toByteArray()))
    }
}
