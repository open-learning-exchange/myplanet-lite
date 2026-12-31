package org.ole.planet.myplanet.lite

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.dashboard.DashboardResourcesRepository
import org.ole.planet.myplanet.lite.databinding.ActivityResourceDocumentBinding

class ResourceDocumentActivity : BaseActivity() {
    private lateinit var binding: ActivityResourceDocumentBinding
    private lateinit var progressStore: ResourceProgressStore
    private var progressKey = ""
    private var format = ResourceFormat.TEXT
    private var book: EpubBook? = null
    private var chapterIndex = 0
    private var pendingFraction = 0f
    private var isDocumentLoaded = false
    private var temporaryFile: File? = null
    private var epubFolder: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResourceDocumentBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupEdgeToEdgePadding(binding.root)

        val resourceUri = intent.getStringExtra(EXTRA_RESOURCE_URI)
        if (resourceUri.isNullOrBlank()) {
            finish()
            return
        }
        format = ResourceFormat.valueOf(intent.getStringExtra(EXTRA_FORMAT) ?: ResourceFormat.TEXT.name)
        progressKey = intent.getStringExtra(EXTRA_PROGRESS_KEY).orEmpty()
        progressStore = ResourceProgressStore(this)
        binding.resourceDocumentTitle.text = intent.getStringExtra(EXTRA_TITLE)
        binding.resourceDocumentClose.setOnClickListener { finish() }
        binding.resourceDocumentPrevious.setOnClickListener { openChapter(chapterIndex - 1) }
        binding.resourceDocumentNext.setOnClickListener { openChapter(chapterIndex + 1) }
        configureWebView()
        onBackPressedDispatcher.addCallback(this) {
            if (format == ResourceFormat.HTML && binding.resourceDocumentWebView.canGoBack()) {
                binding.resourceDocumentWebView.goBack()
            } else {
                finish()
            }
        }
        lifecycleScope.launch { loadDocument(resourceUri) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        binding.resourceDocumentWebView.settings.apply {
            javaScriptEnabled = format == ResourceFormat.HTML
            domStorageEnabled = format == ResourceFormat.HTML
            allowFileAccess = false
            allowContentAccess = false
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = format != ResourceFormat.EPUB
            loadWithOverviewMode = format == ResourceFormat.HTML
        }
    }

    private suspend fun loadDocument(resourceUri: String) {
        try {
            val file = downloadDocument(resourceUri)
            if (file == null) {
                showErrorAndClose()
                return
            }
            if (format == ResourceFormat.EPUB) openEpub(file) else openDocument(file)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            showErrorAndClose()
        }
    }

    private suspend fun downloadDocument(resourceUri: String): File? {
        val file =
            DashboardResourcesRepository().downloadPdfToCache(
                resourceUri,
                intent.getStringExtra(EXTRA_AUTH_HEADER),
                cacheDir,
            ) { progress -> runOnUiThread { showProgress(progress) } }
        temporaryFile = file?.takeIf { it.parentFile == cacheDir }
        return file
    }

    private fun showProgress(progress: Int?) {
        binding.resourceDocumentProgress.isIndeterminate = progress == null
        if (progress != null) binding.resourceDocumentProgress.progress = progress
    }

    private suspend fun openEpub(file: File) {
        val folder = File(cacheDir, "resource_epub/${UUID.randomUUID()}")
        epubFolder = folder
        val opened = withContext(Dispatchers.IO) { ResourceEpubReader.open(file, folder) }
        book = opened
        attachClient(EpubContentSource(opened), allowsRemoteContent = false)
        val saved = progressStore.documentPosition(progressKey)
        binding.resourceDocumentChapters.isVisible = opened.chapters.size > 1
        openChapter(saved.chapter.coerceIn(opened.chapters.indices), saved.fraction)
    }

    private suspend fun openDocument(file: File) {
        val entry = intent.getStringExtra(EXTRA_ENTRY).orEmpty().ifBlank { "document" }
        val content = withContext(Dispatchers.IO) { readContent(file) }
        val headers =
            buildMap {
                intent.getStringExtra(EXTRA_AUTH_HEADER)?.let { put("Authorization", it) }
                intent.getStringExtra(EXTRA_COOKIE)?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            }
        attachClient(
            RemoteResourceSource(entry, content, intent.getStringExtra(EXTRA_ROOT_URL), headers, AuthDependencies.client),
            allowsRemoteContent = format == ResourceFormat.HTML || format == ResourceFormat.MARKDOWN,
        )
        pendingFraction = progressStore.documentPosition(progressKey).fraction
        binding.resourceDocumentWebView.loadUrl(ResourceDocumentWebClient.urlFor(entry))
    }

    private fun readContent(file: File): ResourceContent {
        if (format == ResourceFormat.HTML) {
            val bytes = file.readBytes()
            return ResourceContent(bytes, "text/html", ResourceDocumentContent.htmlEncoding(bytes))
        }
        val preview = ResourceDocumentContent.readText(file)
        val notice = getString(R.string.dashboard_resources_document_truncated)
        val page =
            when (format) {
                ResourceFormat.CSV -> {
                    val csv = ResourceDocumentContent.parseCsv(preview.text)
                    ResourceDocumentContent.csvPage(csv, notice.takeIf { preview.truncated || csv.truncated })
                }
                ResourceFormat.MARKDOWN ->
                    ResourceDocumentContent.markdownPage(preview.text, notice.takeIf { preview.truncated })
                else -> ResourceDocumentContent.textPage(preview.text, notice.takeIf { preview.truncated })
            }
        return ResourceContent(page.toByteArray(), "text/html", "utf-8")
    }

    private fun attachClient(source: ResourceContentSource, allowsRemoteContent: Boolean) {
        binding.resourceDocumentWebView.webViewClient =
            ResourceDocumentWebClient(
                source = source,
                allowsRemoteContent = allowsRemoteContent,
                onDocumentLink = ::openDocumentLink,
                onExternalLink = ::openExternalLink,
                onLoaded = ::onPageLoaded,
            )
    }

    private fun openChapter(index: Int, fraction: Float = 0f, fragment: String? = null) {
        val chapters = book?.chapters ?: return
        val path = chapters.getOrNull(index) ?: return
        chapterIndex = index
        pendingFraction = fraction
        isDocumentLoaded = false
        binding.resourceDocumentPrevious.isEnabled = index > 0
        binding.resourceDocumentNext.isEnabled = index < chapters.lastIndex
        binding.resourceDocumentPrevious.alpha = if (index > 0) 1f else DISABLED_ALPHA
        binding.resourceDocumentNext.alpha = if (index < chapters.lastIndex) 1f else DISABLED_ALPHA
        binding.resourceDocumentChapterCounter.text =
            getString(R.string.dashboard_resources_chapter_counter, index + 1, chapters.size)
        val suffix = fragment?.takeIf { it.isNotBlank() }?.let { "#${Uri.encode(it)}" }.orEmpty()
        binding.resourceDocumentWebView.loadUrl(ResourceDocumentWebClient.urlFor(path) + suffix)
        if (fraction == 0f) progressStore.saveDocumentPosition(progressKey, DocumentPosition(index, 0f))
    }

    private fun openDocumentLink(uri: Uri): Boolean {
        val chapters = book?.chapters ?: return false
        val index = chapters.indexOf(uri.path.orEmpty().trimStart('/'))
        if (index == -1 || index == chapterIndex) return false
        openChapter(index, fragment = uri.fragment)
        return true
    }

    private fun openExternalLink(uri: Uri) {
        if (uri.scheme !in EXTERNAL_SCHEMES) return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { Toast.makeText(this, R.string.dashboard_resources_document_error, Toast.LENGTH_SHORT).show() }
    }

    private fun onPageLoaded() {
        binding.resourceDocumentProgress.visibility = View.INVISIBLE
        val webView = binding.resourceDocumentWebView
        webView.postVisualStateCallback(
            0L,
            object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (isDestroyed) return
                    val target = pendingFraction
                    pendingFraction = 0f
                    if (target > 0f) webView.scrollTo(0, (scrollRange(webView) * target).toInt())
                    isDocumentLoaded = true
                }
            },
        )
    }

    @Suppress("DEPRECATION")
    private fun scrollRange(webView: WebView): Int =
        ((webView.contentHeight * webView.scale).toInt() - webView.height).coerceAtLeast(0)

    private fun saveReadingPosition() {
        if (!isDocumentLoaded || progressKey.isBlank()) return
        val webView = binding.resourceDocumentWebView
        val range = scrollRange(webView)
        val fraction = if (range > 0) webView.scrollY.toFloat() / range else 0f
        progressStore.saveDocumentPosition(progressKey, DocumentPosition(chapterIndex, fraction))
    }

    private fun showErrorAndClose() {
        Toast.makeText(this, R.string.dashboard_resources_document_error, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onPause() {
        saveReadingPosition()
        binding.resourceDocumentWebView.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        binding.resourceDocumentWebView.onResume()
    }

    override fun onDestroy() {
        binding.resourceDocumentWebView.destroy()
        temporaryFile?.delete()
        epubFolder?.deleteRecursively()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_RESOURCE_URI = "extra_resource_uri"
        private const val EXTRA_ENTRY = "extra_entry"
        private const val EXTRA_ROOT_URL = "extra_root_url"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_FORMAT = "extra_format"
        private const val EXTRA_PROGRESS_KEY = "extra_progress_key"
        private const val EXTRA_AUTH_HEADER = "extra_auth_header"
        private const val EXTRA_COOKIE = "extra_cookie"
        private const val DISABLED_ALPHA = 0.4f
        private val EXTERNAL_SCHEMES = setOf("http", "https", "mailto", "tel")

        internal fun createIntent(
            context: Context,
            resourceUri: String,
            item: ResourceUi,
            format: ResourceFormat,
            baseUrl: String?,
            authorizationHeader: String?,
            sessionCookie: String?,
        ): Intent {
            val rootUrl =
                baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() && item.id.isNotBlank() }
                    ?.toUri()?.buildUpon()
                    ?.appendPath("db")?.appendPath("resources")?.appendPath(item.id)
                    ?.build()?.toString()
            return Intent(context, ResourceDocumentActivity::class.java).apply {
                putExtra(EXTRA_RESOURCE_URI, resourceUri)
                putExtra(EXTRA_ENTRY, item.filename)
                putExtra(EXTRA_ROOT_URL, rootUrl)
                putExtra(EXTRA_TITLE, item.name)
                putExtra(EXTRA_FORMAT, format.name)
                putExtra(EXTRA_PROGRESS_KEY, ResourceProgressStore.keyFor(context, item))
                putExtra(EXTRA_AUTH_HEADER, authorizationHeader.takeIf { rootUrl?.startsWith("https://", true) == true })
                putExtra(EXTRA_COOKIE, sessionCookie)
            }
        }
    }
}
