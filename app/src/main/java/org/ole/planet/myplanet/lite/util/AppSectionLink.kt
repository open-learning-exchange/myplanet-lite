package org.ole.planet.myplanet.lite.util

import android.content.Intent
import android.os.Bundle

data class AppSectionLink(
    val section: Section,
    val id: String,
) {
    enum class Section(val path: String) {
        COURSES("courses"),
        RESOURCES("resources"),
        TEAMS("teams"),
        ;

        val resultKey: String
            get() = "deep_link_open_$path"

        companion object {
            fun fromPath(path: String?): Section? = entries.firstOrNull { it.path.equals(path, ignoreCase = true) }
        }
    }

    fun putInto(intent: Intent) {
        intent.putExtra(EXTRA_SECTION, section.path)
        intent.putExtra(EXTRA_ID, id)
    }

    fun toResult(): Bundle = Bundle().apply { putString(EXTRA_ID, id) }

    companion object {
        private const val EXTRA_SECTION = "extra_deep_link_section"
        private const val EXTRA_ID = "extra_deep_link_item_id"

        fun fromExtras(intent: Intent?): AppSectionLink? {
            val section = Section.fromPath(intent?.getStringExtra(EXTRA_SECTION)) ?: return null
            val id = intent?.getStringExtra(EXTRA_ID)?.takeIf { it.isNotBlank() } ?: return null
            return AppSectionLink(section, id)
        }

        fun idFromResult(result: Bundle): String? = result.getString(EXTRA_ID)?.takeIf { it.isNotBlank() }
    }
}
