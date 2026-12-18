package org.ole.planet.myplanet.lite

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.BundleCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ole.planet.myplanet.lite.dashboard.TeamCoverImage
import org.ole.planet.myplanet.lite.dashboard.VoiceImageFactory

/**
 * Lets the create-team dialog pick a cover image from the gallery, mirroring myPlanet's
 * TeamCoverPicker. The image is EXIF-oriented, downscaled and re-encoded as JPEG before upload.
 * Must be constructed while the fragment is being created so the result launcher registers in time.
 */
internal class CreateTeamCoverPicker(private val fragment: Fragment) {
    var cover: TeamCoverImage? = null
        private set
    private var selectedUri: Uri? = null
    private var preview: ImageView? = null
    private var button: MaterialButton? = null

    private val launcher = fragment.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(::process)
    }

    fun bind(preview: ImageView, button: MaterialButton, savedState: Bundle?) {
        this.preview = preview
        this.button = button
        button.setOnClickListener { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        savedState?.let { BundleCompat.getParcelable(it, STATE_URI, Uri::class.java) }?.let(::process)
    }

    fun saveState(outState: Bundle) {
        selectedUri?.let { outState.putParcelable(STATE_URI, it) }
    }

    fun setEnabled(enabled: Boolean) {
        button?.isEnabled = enabled
    }

    private fun process(uri: Uri) {
        val context = fragment.context?.applicationContext ?: return
        fragment.lifecycleScope.launch {
            val processed = withContext(Dispatchers.IO) {
                runCatching {
                    VoiceImageFactory.createPendingVoiceImage(uri, context.contentResolver, context.cacheDir) { it }
                        .also { it.file.delete() }
                }.getOrNull()
            }
            if (!fragment.isAdded) return@launch
            if (processed == null) {
                Toast.makeText(context, R.string.create_team_cover_error, Toast.LENGTH_LONG).show()
                return@launch
            }
            selectedUri = uri
            cover = TeamCoverImage(processed.fileName.replaceFirst("post", "cover"), processed.jpegBytes)
            preview?.apply {
                setImageBitmap(BitmapFactory.decodeByteArray(processed.jpegBytes, 0, processed.jpegBytes.size))
                isVisible = true
            }
            button?.setText(R.string.create_team_cover_change)
        }
    }

    private companion object {
        const val STATE_URI = "create_team_cover_uri"
    }
}
