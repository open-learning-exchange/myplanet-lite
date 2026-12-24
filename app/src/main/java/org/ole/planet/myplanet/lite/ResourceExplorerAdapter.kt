package org.ole.planet.myplanet.lite

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.ole.planet.myplanet.lite.dashboard.ResourceRating
import org.ole.planet.myplanet.lite.databinding.ItemDashboardResourceExplorerBinding
import org.ole.planet.myplanet.lite.util.DiffUtils

internal class ResourceLibraryBinding(
    val isInShelf: (ResourceUi) -> Boolean,
    val ratingFor: (ResourceUi) -> ResourceRating?,
    val onToggleShelf: (ResourceUi) -> Unit,
    val onRate: (ResourceUi) -> Unit,
)

internal class ResourceExplorerAdapter(
    initialResources: List<ResourceUi>,
    private val downloadProgressByKey: Map<String, Int?>,
    private val onViewResource: (ResourceUi) -> Unit,
    private val onSecondaryAction: (ResourceUi) -> Unit,
    private val library: ResourceLibraryBinding? = null
) : ListAdapter<ResourceUi, ResourceExplorerAdapter.ResourceViewHolder>(
    DiffUtils.itemCallback(
        areItemsTheSame = { old, new -> old.uniqueKey() == new.uniqueKey() },
        getChangePayload = { _, _ -> Any() }
    )
) {

    init {
        submitList(initialResources)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ResourceViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        val binding = ItemDashboardResourceExplorerBinding.inflate(inflater, parent, false)
        return ResourceViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ResourceViewHolder, position: Int) {
        val item = getItem(position)
        val key = item.uniqueKey()
        holder.bind(item, downloadProgressByKey[key], downloadProgressByKey.containsKey(key), onViewResource, onSecondaryAction, library)
    }

    override fun onBindViewHolder(holder: ResourceViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) {
            val item = getItem(position)
            val key = item.uniqueKey()
            holder.bind(item, downloadProgressByKey[key], downloadProgressByKey.containsKey(key), onViewResource, onSecondaryAction, library)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    fun replaceResources(newResources: List<ResourceUi>) {
        submitList(newResources.toList())
    }

    fun notifyLibraryChanged() {
        notifyItemRangeChanged(0, itemCount, Any())
    }

    fun notifyResourceChanged(item: ResourceUi) {
        val index = currentList.indexOfFirst { it.uniqueKey() == item.uniqueKey() }
        if (index >= 0) {
            notifyItemChanged(index, Any())
        }
    }

    class ResourceViewHolder(
        private val binding: ItemDashboardResourceExplorerBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        private var lastRootTapAt: Long = 0L

        fun bind(
            item: ResourceUi,
            downloadProgress: Int?,
            isDownloading: Boolean,
            onViewResource: (ResourceUi) -> Unit,
            onSecondaryAction: (ResourceUi) -> Unit,
            library: ResourceLibraryBinding? = null
        ) {
            binding.resourceName.text = item.name
            val format = ResourceFormat.detect(item.type, item.filename)
            val typeLabel = if (format.isDocument) format.name else item.type
            binding.resourceType.text = typeLabel
            binding.resourceDate.text = item.date
            val iconRes = when (format) {
                ResourceFormat.AUDIO -> R.drawable.ic_course_step_audio_24
                ResourceFormat.VIDEO -> R.drawable.ic_course_step_video_24
                ResourceFormat.IMAGE -> R.drawable.ic_course_step_image_24
                ResourceFormat.PDF -> R.drawable.ic_course_step_pdf_24
                ResourceFormat.EPUB -> R.drawable.ic_resource_epub_24
                ResourceFormat.HTML -> R.drawable.ic_resource_html_24
                ResourceFormat.MARKDOWN -> R.drawable.ic_resource_markdown_24
                ResourceFormat.CSV -> R.drawable.ic_resource_csv_24
                else -> R.drawable.ic_resource_document_24
            }
            binding.resourceTypeIcon.setImageResource(iconRes)
            binding.resourceTypeIcon.contentDescription = typeLabel
            binding.resourceViewButton.setOnClickListener {
                onViewResource(item)
            }
            binding.root.setOnClickListener {
                val now = System.currentTimeMillis()
                if (now - lastRootTapAt <= DOUBLE_TAP_WINDOW_MS) {
                    onViewResource(item)
                }
                lastRootTapAt = now
            }
            val (secondaryIcon, secondaryDescriptionRes) = if (item.isDownloaded) {
                R.drawable.ic_dashboard_delete_24 to R.string.dashboard_resources_action_delete
            } else {
                R.drawable.ic_survey_download_24 to R.string.dashboard_resources_download
            }
            binding.resourceSecondaryActionButton.setImageResource(secondaryIcon)
            binding.resourceSecondaryActionButton.contentDescription =
                binding.root.context.getString(secondaryDescriptionRes)
            binding.resourceSecondaryActionButton.setOnClickListener {
                if (!isDownloading) {
                    onSecondaryAction(item)
                }
            }
            binding.resourceSecondaryActionButton.alpha =
                if (isDownloading || (!item.isDownloaded && !item.isDownloadable)) 0.4f else 1f
            binding.resourceSecondaryActionButton.isEnabled = !isDownloading
            binding.resourceDownloadProgress.isVisible = isDownloading
            if (isDownloading) {
                binding.resourceDownloadProgress.max = 100
                binding.resourceDownloadProgress.isIndeterminate = downloadProgress == null
                if (downloadProgress != null) {
                    binding.resourceDownloadProgress.progress = downloadProgress
                }
            }
            bindLibrary(item, library)
        }

        private fun bindLibrary(item: ResourceUi, library: ResourceLibraryBinding?) {
            binding.resourceLibraryActions.isVisible = library != null && item.id.isNotBlank()
            if (library == null) return
            val context = binding.root.context
            val rating = library.ratingFor(item)
            binding.resourceRating.text =
                if (rating == null || rating.count == 0) {
                    context.getString(R.string.dashboard_resources_rate)
                } else {
                    context.getString(R.string.dashboard_resources_rating_value, rating.average, rating.count)
                }
            binding.resourceRating.setOnClickListener { library.onRate(item) }
            val inShelf = library.isInShelf(item)
            binding.resourceShelfButton.setImageResource(
                if (inShelf) R.drawable.ic_bookmark_selected_24 else R.drawable.ic_bookmark_24
            )
            binding.resourceShelfButton.contentDescription =
                context.getString(
                    if (inShelf) R.string.dashboard_resources_shelf_remove else R.string.dashboard_resources_shelf_add
                )
            binding.resourceShelfButton.setOnClickListener { library.onToggleShelf(item) }
        }
    }

    private companion object {
        const val DOUBLE_TAP_WINDOW_MS = 350L
    }
}
