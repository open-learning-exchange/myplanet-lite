package org.ole.planet.myplanet.lite

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.File
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal class ResourceContent(val bytes: ByteArray, val mimeType: String, val encoding: String?)

internal fun interface ResourceContentSource {
    fun open(path: String): ResourceContent?
}

internal class EpubContentSource(private val book: EpubBook) : ResourceContentSource {
    private val rootPath = book.root.canonicalPath + File.separator

    override fun open(path: String): ResourceContent? {
        val file = File(book.root, path)
        if (!file.canonicalPath.startsWith(rootPath) || !file.isFile) return null
        val mimeType = book.mediaTypes[path] ?: ResourceMimeTypes.forPath(path)
        if (path !in book.chapters) return ResourceContent(file.readBytes(), mimeType, null)
        val bytes = file.readBytes()
        val styled = ResourceDocumentContent.styledChapter(ResourceDocumentContent.decode(bytes))
        return ResourceContent(styled.toByteArray(), mimeType, "utf-8")
    }
}

internal class RemoteResourceSource(
    private val entry: String,
    private val entryContent: ResourceContent,
    private val rootUrl: String?,
    private val headers: Map<String, String>,
    private val client: OkHttpClient,
) : ResourceContentSource {
    override fun open(path: String): ResourceContent? {
        if (path == entry) return entryContent
        val url = rootUrl?.toHttpUrlOrNull()?.newBuilder()?.addPathSegments(path)?.build() ?: return null
        val request = Request.Builder().url(url).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val type = response.body.contentType()
                val guessed = ResourceMimeTypes.forPath(path)
                ResourceContent(
                    bytes = response.body.bytes(),
                    mimeType = if (guessed == FALLBACK_TYPE && type != null) "${type.type}/${type.subtype}" else guessed,
                    encoding = type?.charset()?.name(),
                )
            }
        }.getOrNull()
    }

    private companion object {
        const val FALLBACK_TYPE = "application/octet-stream"
    }
}

internal class ResourceDocumentWebClient(
    private val source: ResourceContentSource,
    private val allowsRemoteContent: Boolean,
    private val onDocumentLink: (Uri) -> Boolean,
    private val onExternalLink: (Uri) -> Unit,
    private val onLoaded: () -> Unit,
) : WebViewClient() {
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.url.host != HOST) {
            return if (allowsRemoteContent) null else notFound()
        }
        val content = source.open(request.url.path.orEmpty().trimStart('/')) ?: return notFound()
        return WebResourceResponse(content.mimeType, content.encoding, ByteArrayInputStream(content.bytes))
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false
        if (request.url.host == HOST) return onDocumentLink(request.url)
        onExternalLink(request.url)
        return true
    }

    override fun onPageFinished(view: WebView, url: String?) {
        onLoaded()
    }

    private fun notFound(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    companion object {
        const val HOST = "resource.myplanet.invalid"

        fun urlFor(path: String): String = "https://$HOST/${Uri.encode(path, "/")}"
    }
}
