package org.ole.planet.myplanet.lite

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import org.ole.planet.myplanet.lite.dashboard.DashboardResourceLibraryRepository
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.dashboard.RatingType
import org.ole.planet.myplanet.lite.dashboard.ResourceRating
import org.ole.planet.myplanet.lite.dashboard.SaveResourceRatingRequest
import org.ole.planet.myplanet.lite.databinding.DialogResourceRatingBinding
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore

internal data class RatingInput(val rate: Int, val comment: String)

internal data class SavedRating(val updated: ResourceRating?)

internal fun Fragment.showRatingDialog(
    @StringRes title: Int,
    itemName: String,
    current: ResourceRating?,
    onSubmit: suspend (RatingInput) -> Boolean,
): AlertDialog {
    val form = DialogResourceRatingBinding.inflate(layoutInflater)
    form.resourceRatingStars.rating = current?.ownRate?.toFloat() ?: 0f
    form.resourceRatingComment.setText(current?.ownComment.orEmpty())
    val dialog =
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(itemName)
            .setView(form.root)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.dashboard_resources_rate_submit, null)
            .create()
    dialog.setOnShowListener {
        val submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        submit.isEnabled = form.resourceRatingStars.rating > 0f
        form.resourceRatingStars.setOnRatingBarChangeListener { _, rating, _ -> submit.isEnabled = rating > 0f }
        submit.setOnClickListener { submitRatingForm(form, dialog, onSubmit) }
    }
    val observer =
        object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                dialog.dismiss()
            }
        }
    val lifecycle = viewLifecycleOwner.lifecycle
    lifecycle.addObserver(observer)
    dialog.setOnDismissListener { lifecycle.removeObserver(observer) }
    dialog.show()
    return dialog
}

private fun Fragment.submitRatingForm(
    form: DialogResourceRatingBinding,
    dialog: AlertDialog,
    onSubmit: suspend (RatingInput) -> Boolean,
) {
    if (form.resourceRatingProgress.isVisible) return
    val input =
        RatingInput(
            rate = form.resourceRatingStars.rating.toInt(),
            comment = form.resourceRatingComment.text?.toString().orEmpty().trim(),
        )
    setRatingFormSaving(form, dialog, true)
    lifecycleScope.launch {
        val isSaved = onSubmit(input)
        val context = context ?: return@launch
        if (isSaved) {
            dialog.dismiss()
            Toast.makeText(context, R.string.dashboard_resources_rate_success, Toast.LENGTH_SHORT).show()
        } else {
            setRatingFormSaving(form, dialog, false)
            Toast.makeText(context, R.string.dashboard_resources_rate_error, Toast.LENGTH_SHORT).show()
        }
    }
}

private fun setRatingFormSaving(form: DialogResourceRatingBinding, dialog: AlertDialog, isSaving: Boolean) {
    form.resourceRatingProgress.isVisible = isSaving
    form.resourceRatingStars.setIsIndicator(isSaving)
    form.resourceRatingComment.isEnabled = !isSaving
    dialog.setCancelable(!isSaving)
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = !isSaving
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = !isSaving
}

internal suspend fun DashboardResourceLibraryRepository.submitRating(
    appContext: Context,
    type: RatingType,
    itemId: String,
    title: String,
    input: RatingInput,
): SavedRating? {
    val session = ProfileCredentialsStore.getCurrentUserSession(appContext) ?: return null
    val baseUrl = DashboardServerPreferences.getServerBaseUrl(appContext) ?: return null
    val request =
        SaveResourceRatingRequest(
            baseUrl = baseUrl,
            credentials = session.credentials,
            itemId = itemId,
            title = title,
            rate = input.rate,
            comment = input.comment,
            user = ratingUser(session),
            planetCode = DashboardServerPreferences.getServerCode(appContext),
            parentCode = DashboardServerPreferences.getServerParentCode(appContext),
            type = type,
        )
    if (saveRating(request).isFailure) return null
    return SavedRating(fetchRatings(baseUrl, session.credentials, listOf(itemId), type).getOrNull()?.get(itemId))
}
