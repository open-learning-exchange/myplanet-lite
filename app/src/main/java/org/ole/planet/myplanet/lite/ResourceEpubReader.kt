package org.ole.planet.myplanet.lite

import java.io.File
import java.io.IOException
import java.io.StringReader
import java.net.URLDecoder
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource

internal data class EpubBook(
    val root: File,
    val chapters: List<String>,
    val mediaTypes: Map<String, String>,
)

internal object ResourceEpubReader {
    private const val CONTAINER_PATH = "META-INF/container.xml"
    private const val MAX_ENTRIES = 20_000
    private const val MAX_TOTAL_BYTES = 500L * 1024 * 1024

    fun open(archive: File, destination: File): EpubBook {
        extract(archive, destination)
        val container = parse(File(destination, CONTAINER_PATH))
        val packagePath =
            container.elements("rootfile")
                .firstNotNullOfOrNull { it.getAttribute("full-path").takeIf(String::isNotBlank) }
                ?: throw IOException("Missing EPUB package")
        val packageDocument = parse(File(destination, packagePath))
        val packageFolder = packagePath.substringBeforeLast('/', "")
        val pathsById = mutableMapOf<String, String>()
        val mediaTypes = mutableMapOf<String, String>()
        packageDocument.elements("item").forEach { item ->
            val href = item.getAttribute("href").takeIf { it.isNotBlank() } ?: return@forEach
            val path = resolvePath(packageFolder, href)
            pathsById[item.getAttribute("id")] = path
            item.getAttribute("media-type").takeIf { it.isNotBlank() }?.let { mediaTypes[path] = it }
        }
        val chapters =
            packageDocument.elements("itemref")
                .mapNotNull { pathsById[it.getAttribute("idref")] }
                .filter { File(destination, it).isFile }
                .distinct()
        if (chapters.isEmpty()) throw IOException("EPUB without chapters")
        return EpubBook(destination, chapters, mediaTypes)
    }

    fun resolvePath(folder: String, href: String): String {
        val segments = ArrayDeque<String>()
        val decoded = URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), Charsets.UTF_8.name())
        (folder.split('/') + decoded.split('/')).forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> segments.removeLastOrNull()
                else -> segments.addLast(segment)
            }
        }
        return segments.joinToString("/")
    }

    private fun extract(archive: File, destination: File) {
        destination.mkdirs()
        val rootPath = destination.canonicalPath + File.separator
        ZipFile(archive).use { zip ->
            if (zip.size() > MAX_ENTRIES) throw IOException("EPUB has too many files")
            var remaining = MAX_TOTAL_BYTES
            zip.entries().asSequence().filterNot { it.isDirectory }.forEach { entry ->
                val target = File(destination, entry.name)
                if (!target.canonicalPath.startsWith(rootPath)) return@forEach
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            remaining -= read
                            if (remaining < 0) throw IOException("EPUB is too large")
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
        }
    }

    private fun parse(file: File): Document {
        if (!file.isFile) throw IOException("Missing ${file.name}")
        val builder = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        return file.inputStream().use { builder.parse(it) }
    }

    private fun Document.elements(name: String): List<Element> {
        val nodes = getElementsByTagNameNS("*", name)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }
}
