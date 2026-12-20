/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2026-12-11
 */

package org.ole.planet.myplanet.lite

import android.annotation.SuppressLint
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.ImageButton
import androidx.appcompat.view.menu.MenuBuilder
import androidx.appcompat.widget.PopupMenu
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import org.ole.planet.myplanet.lite.dashboard.TeamDocument
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore

/**
 * Who may manage a team: its leader (owner) edits and deletes it, and a super admin can delete
 * any team, even one they do not belong to. Like Planet web, editing stays with the leader.
 */
internal data class TeamManagePermissions(val canEdit: Boolean, val canDelete: Boolean) {
    val hasActions get() = canEdit || canDelete

    companion object {
        fun resolve(isLeader: Boolean, isSuperAdmin: Boolean) =
            TeamManagePermissions(canEdit = isLeader, canDelete = isLeader || isSuperAdmin)
    }
}

/**
 * Super admin rights are read from the server (session roles and the user document), because the
 * profile stored on the device can be outdated. The cards are redrawn when the answer arrives.
 */
internal suspend fun TeamsFragment.refreshAdminRights() {
    val base = baseUrl ?: return
    val username = currentUsername?.takeIf(String::isNotBlank) ?: return
    val credentials = ProfileCredentialsStore.getStoredCredentials(requireContext()) ?: return
    val isAdmin = runCatching {
        repository.hasAdminRights(base, credentials, sessionCookie, username).getOrThrow()
    }.getOrDefault(false)
    if (!isAdmin || view == null) return
    isCurrentUserAdmin = true
    if (!isLoading && searchQuery.isEmpty()) renderTeams(memberTeams, availableTeams, memberCounts)
}

internal fun TeamsFragment.registerTeamManageResults() {
    childFragmentManager.setFragmentResultListener(EditTeamDialogFragment.RESULT_KEY, viewLifecycleOwner) { _, result ->
        val teamId = result.getString(EditTeamDialogFragment.RESULT_TEAM_ID)
        if (teamId != null && teamId == selectedTeamId) {
            setSelectedItem(teamId, result.getString(EditTeamDialogFragment.RESULT_NAME), findTeam(teamId))
        }
        reloadTeams()
    }
}

@SuppressLint("RestrictedApi")
internal fun TeamsFragment.bindTeamManageAction(card: View, team: TeamDocument, isLeader: Boolean) {
    val manageButton: ImageButton = card.findViewById(R.id.teamManage)
    val permissions = TeamManagePermissions.resolve(isLeader, isCurrentUserAdmin)
    manageButton.isVisible = team.id != null && permissions.hasActions
    if (!manageButton.isVisible) return
    manageButton.setOnClickListener {
        // Same look as the voices menu: themed popup with the shared edit/delete icons.
        val themedContext = ContextThemeWrapper(requireContext(), R.style.Widget_MyPlanet_PopupMenu)
        PopupMenu(themedContext, manageButton).apply {
            menuInflater.inflate(R.menu.menu_team_manage, menu)
            menu.findItem(R.id.action_team_edit).isVisible = permissions.canEdit
            menu.findItem(R.id.action_team_delete).isVisible = permissions.canDelete
            (menu as? MenuBuilder)?.setOptionalIconsVisible(true)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.action_team_edit -> showEditTeamDialog(team)
                    R.id.action_team_delete -> confirmDeleteTeam(team)
                }
                true
            }
        }.show()
    }
}

private fun TeamsFragment.showEditTeamDialog(team: TeamDocument) {
    if (childFragmentManager.findFragmentByTag(EditTeamDialogFragment.TAG) != null) return
    EditTeamDialogFragment.newInstance(team, resolveTeamName(team), isEnterpriseMode)
        .show(childFragmentManager, EditTeamDialogFragment.TAG)
}

private fun TeamsFragment.confirmDeleteTeam(team: TeamDocument) {
    MaterialAlertDialogBuilder(requireContext())
        .setTitle(R.string.delete_team_title)
        .setMessage(getString(R.string.delete_team_message, resolveTeamName(team)))
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.team_manage_delete) { _, _ -> deleteTeam(team) }
        .show()
}

private fun TeamsFragment.deleteTeam(team: TeamDocument) {
    val teamId = team.id ?: return
    val base = baseUrl ?: return
    val credentials = ProfileCredentialsStore.getStoredCredentials(requireContext()) ?: return
    viewLifecycleOwner.lifecycleScope.launch {
        val result = repository.archiveTeam(base, credentials, sessionCookie, teamId, communityId)
        if (!isAdded) return@launch
        result.onSuccess {
            Toast.makeText(requireContext(), R.string.delete_team_success, Toast.LENGTH_SHORT).show()
            if (teamId == selectedTeamId) {
                selectedTeamId = null
                setSelectedItem(null, null)
            }
            reloadTeams()
        }.onFailure {
            Toast.makeText(requireContext(), R.string.delete_team_error, Toast.LENGTH_LONG).show()
        }
    }
}

private fun TeamsFragment.findTeam(teamId: String): TeamDocument? =
    (memberTeams + availableTeams).firstOrNull { it.id == teamId }
