package org.ole.planet.myplanet.lite

import android.view.View
import android.widget.ImageView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import okhttp3.Credentials
import org.ole.planet.myplanet.lite.dashboard.DashboardPostImageLoader
import org.ole.planet.myplanet.lite.dashboard.TeamDocument
import org.ole.planet.myplanet.lite.dashboard.coverImagePath
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore

/**
 * Shows the team's cover image over its initials badge when the team document has a
 * `coverFileName`. The cover sits on a white circle, and the purple initials badge is hidden once
 * the image loads; it stays visible as the fallback while loading, on failure or without a cover.
 */
internal fun TeamsFragment.bindTeamCover(coverView: ImageView, initialsView: View, team: TeamDocument) {
    coverView.isVisible = false
    initialsView.isVisible = true
    val path = team.coverImagePath() ?: return
    val base = baseUrl?.takeIf(String::isNotBlank) ?: return
    val authorization = ProfileCredentialsStore.getStoredCredentials(requireContext())
        ?.let { Credentials.basic(it.username, it.password) }
    coverView.clipToOutline = true
    DashboardPostImageLoader(
        baseUrl = base,
        sessionCookie = sessionCookie,
        scope = viewLifecycleOwner.lifecycleScope,
        authorizationHeader = authorization,
    ).bind(coverView, path) { success ->
        coverView.isVisible = success
        initialsView.isVisible = !success
    }
}
