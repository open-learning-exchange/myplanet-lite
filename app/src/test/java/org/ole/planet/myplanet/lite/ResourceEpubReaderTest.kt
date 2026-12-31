package org.ole.planet.myplanet.lite

import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResourceEpubReaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val container =
        "<container xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles>" +
            "<rootfile full-path=\"OEBPS/content.opf\"/></rootfiles></container>"
    private val packageDocument =
        "<package xmlns=\"http://www.idpf.org/2007/opf\"><manifest>" +
            "<item id=\"two\" href=\"text/chapter%202.xhtml\" media-type=\"application/xhtml+xml\"/>" +
            "<item id=\"one\" href=\"text/chapter1.html\" media-type=\"application/xhtml+xml\"/>" +
            "<item id=\"css\" href=\"style.css\" media-type=\"text/css\"/></manifest>" +
            "<spine><itemref idref=\"one\"/><itemref idref=\"two\"/><itemref idref=\"missing\"/></spine></package>"

    @Test
    fun `chapters follow the spine order`() {
        val book = ResourceEpubReader.open(epub(), folder.newFolder("book"))
        assertEquals(listOf("OEBPS/text/chapter1.html", "OEBPS/text/chapter 2.xhtml"), book.chapters)
        assertEquals("application/xhtml+xml", book.mediaTypes["OEBPS/text/chapter1.html"])
    }

    @Test
    fun `content source serves book files only`() {
        val book = ResourceEpubReader.open(epub(), folder.newFolder("book"))
        File(folder.root, "secret.txt").writeText("secret")
        val source = EpubContentSource(book)
        val chapter = requireNotNull(source.open("OEBPS/text/chapter1.html"))
        assertEquals("application/xhtml+xml", chapter.mimeType)
        assertTrue(String(chapter.bytes).contains("<style"))
        assertEquals("text/css", source.open("OEBPS/style.css")?.mimeType)
        assertNull(source.open("../secret.txt"))
    }

    @Test
    fun `entries outside the destination are not extracted`() {
        val destination = File(folder.root, "nested/book")
        runCatching { ResourceEpubReader.open(epub("../escaped.txt" to "x"), destination) }
        assertFalse(File(folder.root, "nested/escaped.txt").exists())
    }

    @Test
    fun `a file without a package is rejected`() {
        val archive = zip("notes.txt" to "x")
        assertThrows(IOException::class.java) { ResourceEpubReader.open(archive, folder.newFolder("book")) }
    }

    @Test
    fun `relative paths are resolved`() {
        assertEquals("OEBPS/images/a+b.png", ResourceEpubReader.resolvePath("OEBPS/text", "../images/a+b.png#top"))
    }

    private fun epub(vararg extra: Pair<String, String>): File =
        zip(
            "META-INF/container.xml" to container,
            "OEBPS/content.opf" to packageDocument,
            "OEBPS/text/chapter1.html" to "<html><head><title/></head><body>One</body></html>",
            "OEBPS/text/chapter 2.xhtml" to "<html><head/><body>Two</body></html>",
            "OEBPS/style.css" to "p{}",
            *extra,
        )

    private fun zip(vararg entries: Pair<String, String>): File {
        val file = folder.newFile()
        ZipOutputStream(file.outputStream()).use { output ->
            entries.forEach { (name, content) ->
                output.putNextEntry(ZipEntry(name))
                output.write(content.toByteArray())
                output.closeEntry()
            }
        }
        return file
    }
}
