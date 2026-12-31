package org.ole.planet.myplanet.lite

import java.util.Locale

internal enum class ResourceFormat {
    IMAGE,
    VIDEO,
    AUDIO,
    PDF,
    EPUB,
    HTML,
    MARKDOWN,
    CSV,
    TEXT,
    OTHER;

    val isDocument: Boolean
        get() = this == EPUB || this == HTML || this == MARKDOWN || this == CSV || this == TEXT

    companion object {
        private val EXTENSIONS =
            mapOf(
                "epub" to EPUB,
                "html" to HTML,
                "htm" to HTML,
                "xhtml" to HTML,
                "md" to MARKDOWN,
                "markdown" to MARKDOWN,
                "csv" to CSV,
                "tsv" to CSV,
                "txt" to TEXT,
                "text" to TEXT,
                "log" to TEXT,
                "json" to TEXT,
                "xml" to TEXT,
                "pdf" to PDF,
                "mp4" to VIDEO,
                "m4v" to VIDEO,
                "mov" to VIDEO,
                "webm" to VIDEO,
                "mkv" to VIDEO,
                "mp3" to AUDIO,
                "m4a" to AUDIO,
                "aac" to AUDIO,
                "wav" to AUDIO,
                "ogg" to AUDIO,
                "jpg" to IMAGE,
                "jpeg" to IMAGE,
                "png" to IMAGE,
                "gif" to IMAGE,
                "webp" to IMAGE,
            )
        private val OTHER_EXTENSIONS =
            setOf("doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "zip", "rar", "7z", "apk")

        fun detect(mediaType: String?, filename: String): ResourceFormat {
            val type = mediaType.orEmpty().trim().lowercase(Locale.ROOT)
            when {
                type.contains("image") -> return IMAGE
                type.contains("video") -> return VIDEO
                type.contains("audio") -> return AUDIO
            }
            val extension = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
            EXTENSIONS[extension]?.let { return it }
            if (extension in OTHER_EXTENSIONS) return OTHER
            return when {
                type.isEmpty() || type.contains("pdf") -> PDF
                type.contains("epub") -> EPUB
                type.contains("csv") || type.contains("comma-separated") || type.contains("tab-separated") -> CSV
                type.contains("markdown") -> MARKDOWN
                type.contains("html") -> HTML
                type.startsWith("text") || type.endsWith("json") || type.endsWith("xml") -> TEXT
                else -> OTHER
            }
        }
    }
}

internal object ResourceMimeTypes {
    private val TYPES =
        mapOf(
            "html" to "text/html",
            "htm" to "text/html",
            "xhtml" to "application/xhtml+xml",
            "css" to "text/css",
            "js" to "text/javascript",
            "mjs" to "text/javascript",
            "json" to "application/json",
            "xml" to "application/xml",
            "txt" to "text/plain",
            "svg" to "image/svg+xml",
            "png" to "image/png",
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "gif" to "image/gif",
            "webp" to "image/webp",
            "ico" to "image/x-icon",
            "woff" to "font/woff",
            "woff2" to "font/woff2",
            "ttf" to "font/ttf",
            "otf" to "font/otf",
            "mp3" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "ogg" to "audio/ogg",
            "mp4" to "video/mp4",
            "webm" to "video/webm",
        )

    fun forPath(path: String): String =
        TYPES[path.substringAfterLast('.', "").lowercase(Locale.ROOT)] ?: "application/octet-stream"
}
