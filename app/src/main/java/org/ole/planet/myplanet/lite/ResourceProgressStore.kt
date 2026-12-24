package org.ole.planet.myplanet.lite

import android.content.Context
import androidx.core.content.edit
import org.ole.planet.myplanet.lite.dashboard.DashboardServerPreferences
import org.ole.planet.myplanet.lite.profile.ProfileCredentialsStore

internal data class DocumentPosition(val chapter: Int, val fraction: Float)

internal class ResourceProgressStore(context: Context) {
    private val preferences =
        context.applicationContext.getSharedPreferences("resource_progress", Context.MODE_PRIVATE)

    var playbackSpeed: Float
        get() = preferences.getFloat(KEY_SPEED, 1f)
        set(value) = preferences.edit { putFloat(KEY_SPEED, value) }

    fun playbackPosition(key: String): Long = preferences.getLong("$PLAYBACK_PREFIX$key", 0L)

    fun savePlaybackPosition(key: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        val resumable = resumablePosition(positionMs, durationMs)
        preferences.edit {
            if (resumable > 0L) putLong("$PLAYBACK_PREFIX$key", resumable) else remove("$PLAYBACK_PREFIX$key")
        }
    }

    fun documentPosition(key: String): DocumentPosition =
        DocumentPosition(
            chapter = preferences.getInt("$CHAPTER_PREFIX$key", 0),
            fraction = preferences.getFloat("$FRACTION_PREFIX$key", 0f),
        )

    fun saveDocumentPosition(key: String, position: DocumentPosition) {
        preferences.edit {
            putInt("$CHAPTER_PREFIX$key", position.chapter)
            putFloat("$FRACTION_PREFIX$key", position.fraction.coerceIn(0f, 1f))
        }
    }

    companion object {
        private const val KEY_SPEED = "playback_speed"
        private const val PLAYBACK_PREFIX = "playback::"
        private const val CHAPTER_PREFIX = "chapter::"
        private const val FRACTION_PREFIX = "fraction::"
        private const val EDGE_MS = 5_000L

        fun resumablePosition(positionMs: Long, durationMs: Long): Long =
            if (positionMs < EDGE_MS || positionMs > durationMs - EDGE_MS) 0L else positionMs

        fun accountKey(context: Context): String {
            val username = ProfileCredentialsStore.getStoredCredentials(context.applicationContext)?.username.orEmpty()
            return "$username|${DashboardServerPreferences.getServerBaseUrl(context).orEmpty().trimEnd('/')}"
        }

        fun keyFor(context: Context, item: ResourceUi): String =
            "${accountKey(context)}|${item.id}|${item.filename}"
    }
}

internal object ResourceShelfCache {
    private const val PREFERENCES = "resource_shelf"

    fun load(context: Context): Set<String> =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getStringSet(ResourceProgressStore.accountKey(context), emptySet())
            .orEmpty()
            .toSet()

    fun save(context: Context, ids: Set<String>) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit { putStringSet(ResourceProgressStore.accountKey(context), ids) }
    }
}
