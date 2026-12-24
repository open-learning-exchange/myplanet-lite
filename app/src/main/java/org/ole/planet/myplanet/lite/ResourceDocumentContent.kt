package org.ole.planet.myplanet.lite

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer

internal data class CsvPreview(val rows: List<List<String>>, val truncated: Boolean)

internal data class TextPreview(val text: String, val truncated: Boolean)

internal object ResourceDocumentContent {
    const val MAX_TEXT_BYTES = 5 * 1024 * 1024
    const val MAX_CSV_ROWS = 5000
    private const val ENCODING_SCAN_BYTES = 1024
    private val DELIMITERS = listOf(',', ';', '\t', '|')
    private val HEAD_END = Regex("</head\\s*>", RegexOption.IGNORE_CASE)
    private const val EPUB_STYLE =
        "<style type=\"text/css\">body{padding:0 16px 24px !important;margin:0 !important;" +
            "overflow-wrap:break-word}img,svg,video{max-width:100% !important;height:auto}</style>"
    private const val PAGE_STYLE =
        "body{font-family:sans-serif;line-height:1.55;color:#1f1f1f;background:#fff;margin:0;padding:16px;" +
            "overflow-wrap:break-word}img{max-width:100%;height:auto}pre{white-space:pre-wrap}" +
            "pre.text{font-family:inherit;margin:0}code{background:#f2f2f2;border-radius:4px;padding:1px 4px}" +
            "pre code{display:block;padding:12px}blockquote{border-inline-start:4px solid #d4d4d4;margin:0;" +
            "padding-inline-start:12px;color:#555}table{border-collapse:collapse}" +
            "th,td{border:1px solid #d4d4d4;padding:6px 10px;text-align:start;vertical-align:top}" +
            "th{background:#f2f2f2}.csv{overflow-wrap:normal}.csv td,.csv th{max-width:280px}" +
            ".notice{background:#fff4d6;border-radius:8px;padding:8px 12px;margin:0 0 12px}"

    fun readText(file: File, maxBytes: Int = MAX_TEXT_BYTES): TextPreview {
        val buffer = ByteArray(minOf(file.length(), maxBytes.toLong()).toInt())
        var count = 0
        file.inputStream().use { input ->
            while (count < buffer.size) {
                val read = input.read(buffer, count, buffer.size - count)
                if (read == -1) break
                count += read
            }
        }
        val truncated = file.length() > maxBytes
        val end = if (truncated) completeUtf8Length(buffer, count) else count
        return TextPreview(decode(buffer.copyOf(end)), truncated)
    }

    fun decode(bytes: ByteArray): String {
        val value =
            when {
                bytes.startsWith(0xFE, 0xFF) -> String(bytes, Charsets.UTF_16BE)
                bytes.startsWith(0xFF, 0xFE) -> String(bytes, Charsets.UTF_16LE)
                else -> decodeUtf8(bytes) ?: String(bytes, Charset.forName("windows-1252"))
            }
        return value.removePrefix("\uFEFF")
    }

    fun htmlEncoding(bytes: ByteArray): String? {
        val head = String(bytes, 0, minOf(bytes.size, ENCODING_SCAN_BYTES), Charsets.ISO_8859_1)
        if (head.contains("charset", ignoreCase = true)) return null
        return if (decodeUtf8(bytes) != null) "utf-8" else null
    }

    fun parseCsv(text: String, maxRows: Int = MAX_CSV_ROWS): CsvPreview {
        val delimiter = detectDelimiter(text)
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var index = 0
        fun endRow() {
            row.add(cell.toString())
            cell.setLength(0)
            if (row.any { it.isNotEmpty() }) rows.add(row)
            row = mutableListOf()
        }
        while (index < text.length) {
            val char = text[index]
            when {
                quoted && char == '"' && text.getOrNull(index + 1) == '"' -> {
                    cell.append('"')
                    index++
                }
                quoted && char == '"' -> quoted = false
                quoted -> cell.append(char)
                char == '"' && cell.isEmpty() -> quoted = true
                char == delimiter -> {
                    row.add(cell.toString())
                    cell.setLength(0)
                }
                char == '\n' || char == '\r' -> {
                    if (char == '\r' && text.getOrNull(index + 1) == '\n') index++
                    endRow()
                    if (rows.size >= maxRows && index + 1 < text.length) return CsvPreview(rows, true)
                }
                else -> cell.append(char)
            }
            index++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return CsvPreview(rows, false)
    }

    fun csvPage(preview: CsvPreview, notice: String?): String {
        val columns = preview.rows.maxOfOrNull { it.size } ?: 0
        val body =
            buildString {
                append("<table class=\"csv\">")
                preview.rows.forEachIndexed { rowIndex, row ->
                    val tag = if (rowIndex == 0) "th" else "td"
                    append("<tr>")
                    repeat(columns) { column ->
                        append("<$tag dir=\"auto\">").append(escape(row.getOrNull(column).orEmpty())).append("</$tag>")
                    }
                    append("</tr>")
                }
                append("</table>")
            }
        return page(body, notice)
    }

    fun textPage(text: String, notice: String?): String = page("<pre class=\"text\" dir=\"auto\">${escape(text)}</pre>", notice)

    fun markdownPage(text: String, notice: String?): String {
        val extensions = listOf(TablesExtension.create())
        val document = Parser.builder().extensions(extensions).build().parse(text)
        return page(HtmlRenderer.builder().extensions(extensions).escapeHtml(true).build().render(document), notice)
    }

    fun styledChapter(html: String): String {
        val match = HEAD_END.find(html) ?: return html
        return html.replaceRange(match.range.first, match.range.first, EPUB_STYLE)
    }

    fun escape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun page(body: String, notice: String?): String {
        val banner = notice?.let { "<p class=\"notice\">${escape(it)}</p>" }.orEmpty()
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<style>$PAGE_STYLE</style></head><body dir=\"auto\">$banner$body</body></html>"
    }

    private fun detectDelimiter(text: String): Char {
        val counts = DELIMITERS.associateWith { 0 }.toMutableMap()
        var quoted = false
        for (char in text) {
            if (char == '"') quoted = !quoted
            if (quoted) continue
            if (char == '\n' || char == '\r') break
            counts[char]?.let { counts[char] = it + 1 }
        }
        return DELIMITERS.maxByOrNull { counts.getValue(it) } ?: ','
    }

    private fun decodeUtf8(bytes: ByteArray): String? =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }

    private fun completeUtf8Length(bytes: ByteArray, count: Int): Int {
        var end = count
        while (end > 0 && count - end < 3 && bytes[end - 1].toInt() and 0xC0 == 0x80) end--
        return if (end > 0 && bytes[end - 1].toInt() and 0xC0 == 0xC0) end - 1 else count
    }

    private fun ByteArray.startsWith(first: Int, second: Int): Boolean =
        size >= 2 && this[0] == first.toByte() && this[1] == second.toByte()
}
