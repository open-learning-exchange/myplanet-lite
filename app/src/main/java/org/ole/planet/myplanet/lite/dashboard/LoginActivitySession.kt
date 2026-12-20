/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2026-12-11
 */

package org.ole.planet.myplanet.lite.dashboard

import android.content.Context
import androidx.core.content.edit
import org.ole.planet.myplanet.lite.auth.AuthService
import org.ole.planet.myplanet.lite.util.SecurePreferencesProvider

/**
 * Remembers the `login_activities` document of the current session so the logout can write its
 * `logoutTime`, as myPlanet does. Planet's usage reports read the time between both values.
 */
internal object LoginActivitySession {
    private const val KEY_OPEN_LOGIN_ACTIVITY = "open_login_activity_url"

    fun remember(context: Context, documentUrl: String?) {
        if (documentUrl.isNullOrBlank()) return
        SecurePreferencesProvider.getServerPreferences(context).edit { putString(KEY_OPEN_LOGIN_ACTIVITY, documentUrl) }
    }

    /** Call before the session is cleared: the update needs the session cookie. */
    suspend fun close(context: Context, authService: AuthService, repository: ServerConnectivityRepository) {
        val preferences = SecurePreferencesProvider.getServerPreferences(context)
        val documentUrl = preferences.getString(KEY_OPEN_LOGIN_ACTIVITY, null)?.takeIf { it.isNotBlank() } ?: return
        val cookie = runCatching { authService.getStoredToken() }.getOrNull()
        repository.recordLogoutTime(documentUrl, cookie)
        preferences.edit { remove(KEY_OPEN_LOGIN_ACTIVITY) }
    }
}
