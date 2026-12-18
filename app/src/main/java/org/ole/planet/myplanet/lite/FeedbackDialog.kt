/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2026-12-11
 */

package org.ole.planet.myplanet.lite

import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.dashboard.FeedbackInput
import org.ole.planet.myplanet.lite.dashboard.FeedbackRepository
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore

/** Opens the feedback form from a dashboard drawer; [screen] becomes the feedback's `url`. */
internal fun AppCompatActivity.showFeedbackDialog(screen: String) {
    val view = layoutInflater.inflate(R.layout.dialog_feedback, null)
    val typeGroup = view.findViewById<RadioGroup>(R.id.feedbackTypeGroup)
    val urgent = view.findViewById<MaterialSwitch>(R.id.feedbackUrgent)
    val messageLayout = view.findViewById<TextInputLayout>(R.id.feedbackMessageLayout)
    val messageInput = view.findViewById<TextInputEditText>(R.id.feedbackMessage)
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle(R.string.feedback_dialog_title)
        .setView(view)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.feedback_send, null)
        .create()
    dialog.setOnShowListener {
        val sendButton = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
        sendButton.setOnClickListener {
            val message = messageInput.text?.toString()?.trim().orEmpty()
            if (message.isEmpty()) {
                messageLayout.error = getString(R.string.feedback_message_required)
                return@setOnClickListener
            }
            messageLayout.error = null
            val type = when (typeGroup.checkedRadioButtonId) {
                R.id.feedbackTypeBug -> "bug"
                R.id.feedbackTypeSuggestion -> "suggestion"
                else -> "question"
            }
            sendButton.isEnabled = false
            lifecycleScope.launch {
                val sent = sendFeedback(FeedbackInputDraft(type, if (urgent.isChecked) "yes" else "no", message, screen))
                if (sent) {
                    Toast.makeText(this@showFeedbackDialog, R.string.feedback_sent, Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                } else {
                    Toast.makeText(this@showFeedbackDialog, R.string.feedback_send_failed, Toast.LENGTH_SHORT).show()
                    sendButton.isEnabled = true
                }
            }
        }
    }
    dialog.show()
}

private data class FeedbackInputDraft(val type: String, val priority: String, val message: String, val screen: String)

private suspend fun AppCompatActivity.sendFeedback(draft: FeedbackInputDraft): Boolean {
    val baseUrl = DashboardServerPreferences.getServerBaseUrl(applicationContext)?.takeIf { it.isNotBlank() } ?: return false
    val credentials = ProfileCredentialsStore.getStoredCredentials(applicationContext) ?: return false
    val cookie = runCatching { AuthDependencies.provideAuthService(this, baseUrl).getStoredToken() }.getOrNull()
    val input = FeedbackInput(
        type = draft.type,
        priority = draft.priority,
        message = draft.message,
        screen = draft.screen,
        planetCode = DashboardServerPreferences.getServerCode(applicationContext),
        parentCode = DashboardServerPreferences.getServerParentCode(applicationContext),
    )
    return FeedbackRepository(AuthDependencies.client).submit(baseUrl, credentials, cookie, input).isSuccess
}
