package org.ole.planet.myplanet.lite

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import okhttp3.Credentials
import org.ole.planet.myplanet.lite.auth.AuthDependencies
import org.ole.planet.myplanet.lite.dashboard.DashboardPostImageLoader
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.dashboard.DashboardTeamsDependencies
import org.ole.planet.myplanet.lite.dashboard.DuplicateTeamNameException
import org.ole.planet.myplanet.lite.dashboard.TeamDocument
import org.ole.planet.myplanet.lite.dashboard.TeamUpdate
import org.ole.planet.myplanet.lite.dashboard.coverImagePath
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore

class EditTeamDialogFragment : DialogFragment() {
    private lateinit var content: View
    private lateinit var nameLayout: TextInputLayout
    private lateinit var nameInput: EditText
    private lateinit var descriptionInput: EditText
    private lateinit var servicesInput: EditText
    private lateinit var rulesInput: EditText
    private lateinit var publicSwitch: MaterialSwitch
    private lateinit var progress: ProgressBar
    private val coverPicker = CreateTeamCoverPicker(this)
    private val args get() = requireArguments()
    private val enterpriseMode get() = args.getBoolean(ARG_ENTERPRISE_MODE)

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_create_team, null)
        bindViews(savedInstanceState == null)
        coverPicker.bind(
            content.findViewById(R.id.createTeamCover),
            content.findViewById(R.id.createTeamCoverButton),
            savedInstanceState,
        )
        showCurrentCover()
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (enterpriseMode) R.string.edit_enterprise_title else R.string.edit_team_title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.edit_team_action, null)
            .create()
            .also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit(dialog) }
                }
            }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        coverPicker.saveState(outState)
    }

    private fun bindViews(prefill: Boolean) {
        nameLayout = content.findViewById(R.id.createTeamNameLayout)
        nameInput = content.findViewById(R.id.createTeamName)
        descriptionInput = content.findViewById(R.id.createTeamDescription)
        servicesInput = content.findViewById(R.id.createEnterpriseServices)
        rulesInput = content.findViewById(R.id.createEnterpriseRules)
        publicSwitch = content.findViewById(R.id.createTeamPublic)
        progress = content.findViewById(R.id.createTeamProgress)
        if (enterpriseMode) {
            nameLayout.hint = getString(R.string.create_enterprise_name_label)
            content.findViewById<MaterialSwitch>(R.id.createTeamPublic).setText(R.string.create_enterprise_public_label)
            content.findViewById<View>(R.id.createTeamCover).contentDescription =
                getString(R.string.create_enterprise_cover_description)
            content.findViewById<TextInputLayout>(R.id.createTeamDescriptionLayout)
                .hint = getString(R.string.create_enterprise_mission_label)
        }
        content.findViewById<View>(R.id.createEnterpriseServicesLayout).isVisible = enterpriseMode
        content.findViewById<View>(R.id.createEnterpriseRulesLayout).isVisible = enterpriseMode
        if (args.getBoolean(ARG_HAS_COVER)) {
            content.findViewById<com.google.android.material.button.MaterialButton>(R.id.createTeamCoverButton)
                .setText(R.string.create_team_cover_change)
        }
        if (!prefill) return
        nameInput.setText(args.getString(ARG_NAME))
        descriptionInput.setText(args.getString(ARG_DESCRIPTION))
        servicesInput.setText(args.getString(ARG_SERVICES))
        rulesInput.setText(args.getString(ARG_RULES))
        publicSwitch.isChecked = args.getBoolean(ARG_PUBLIC)
    }

    private fun showCurrentCover() {
        val path = args.getString(ARG_COVER_PATH) ?: return
        val context = requireContext().applicationContext
        val baseUrl = DashboardServerPreferences.getServerBaseUrl(context)?.takeIf(String::isNotBlank) ?: return
        val authorization = ProfileCredentialsStore.getStoredCredentials(context)
            ?.let { Credentials.basic(it.username, it.password) }
        val preview: ImageView = content.findViewById(R.id.createTeamCover)
        lifecycleScope.launch {
            val sessionCookie = AuthDependencies.provideAuthService(context, baseUrl).getStoredToken()
            val loading = ImageView(context)
            DashboardPostImageLoader(baseUrl, sessionCookie, lifecycleScope, authorizationHeader = authorization)
                .bind(loading, path) { success ->
                    if (success && coverPicker.cover == null) {
                        preview.setImageDrawable(loading.drawable)
                        preview.isVisible = true
                    }
                }
        }
    }

    private fun submit(dialog: AlertDialog) {
        val name = nameInput.text?.toString()?.trim().orEmpty()
        nameLayout.error = null
        if (name.isBlank()) {
            nameLayout.error = getString(
                if (enterpriseMode) R.string.create_enterprise_name_required else R.string.create_team_name_required,
            )
            return
        }
        val context = requireContext().applicationContext
        val teamId = args.getString(ARG_TEAM_ID)
        val baseUrl = DashboardServerPreferences.getServerBaseUrl(context)
        val credentials = ProfileCredentialsStore.getStoredCredentials(context)
        if (teamId == null || baseUrl == null || credentials == null) {
            Toast.makeText(context, R.string.create_team_missing_context, Toast.LENGTH_LONG).show()
            return
        }
        val update = TeamUpdate(
            name = name,
            description = descriptionInput.text?.toString().orEmpty(),
            services = servicesInput.text?.toString().takeIf { enterpriseMode },
            rules = rulesInput.text?.toString().takeIf { enterpriseMode },
            isPublic = publicSwitch.isChecked,
            cover = coverPicker.cover,
        )
        lifecycleScope.launch {
            setLoading(dialog, true)
            val sessionCookie = AuthDependencies.provideAuthService(context, baseUrl).getStoredToken()
            val result = DashboardTeamsDependencies.provideRepository()
                .updateTeam(baseUrl, credentials, sessionCookie, teamId, update)
            if (!isAdded) return@launch
            setLoading(dialog, false)
            result.onSuccess {
                Toast.makeText(context, R.string.edit_team_success, Toast.LENGTH_SHORT).show()
                parentFragmentManager.setFragmentResult(
                    RESULT_KEY,
                    Bundle().apply {
                        putString(RESULT_TEAM_ID, teamId)
                        putString(RESULT_NAME, name)
                    },
                )
                dismiss()
            }.onFailure { error ->
                if (error is DuplicateTeamNameException) {
                    nameLayout.error = getString(
                        if (enterpriseMode) R.string.create_enterprise_duplicate_name else R.string.create_team_duplicate_name,
                    )
                } else {
                    Toast.makeText(context, R.string.edit_team_error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun setLoading(dialog: AlertDialog, loading: Boolean) {
        progress.isVisible = loading
        listOf(nameInput, descriptionInput, servicesInput, rulesInput, publicSwitch).forEach { it.isEnabled = !loading }
        coverPicker.setEnabled(!loading)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = !loading
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = !loading
        isCancelable = !loading
    }

    companion object {
        const val TAG = "edit_team_dialog"
        const val RESULT_KEY = "edit_team_result"
        const val RESULT_TEAM_ID = "team_id"
        const val RESULT_NAME = "team_name"
        private const val ARG_TEAM_ID = "team_id"
        private const val ARG_NAME = "name"
        private const val ARG_DESCRIPTION = "description"
        private const val ARG_SERVICES = "services"
        private const val ARG_RULES = "rules"
        private const val ARG_PUBLIC = "public"
        private const val ARG_HAS_COVER = "has_cover"
        private const val ARG_COVER_PATH = "cover_path"
        private const val ARG_ENTERPRISE_MODE = "enterprise_mode"

        fun newInstance(team: TeamDocument, displayName: String, enterpriseMode: Boolean) = EditTeamDialogFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_TEAM_ID, team.id)
                putString(ARG_NAME, team.name ?: displayName)
                putString(ARG_DESCRIPTION, team.description)
                putString(ARG_SERVICES, team.services)
                putString(ARG_RULES, team.rules)
                putBoolean(ARG_PUBLIC, team.isPublic == true)
                putBoolean(ARG_HAS_COVER, !team.coverFileName.isNullOrBlank())
                putString(ARG_COVER_PATH, team.coverImagePath())
                putBoolean(ARG_ENTERPRISE_MODE, enterpriseMode)
            }
        }
    }
}
