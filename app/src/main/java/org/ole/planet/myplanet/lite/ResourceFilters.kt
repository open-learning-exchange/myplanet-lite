package org.ole.planet.myplanet.lite

internal data class ResourceFilters(
    val subject: String? = null,
    val level: String? = null,
    val shelfIds: Set<String>? = null,
) {
    fun matches(item: ResourceUi): Boolean =
        (subject == null || item.subjects.any { it.equals(subject, ignoreCase = true) }) &&
            (level == null || item.levels.any { it.equals(level, ignoreCase = true) }) &&
            (shelfIds == null || item.id in shelfIds)
}

internal object ResourceCatalog {
    val SUBJECTS =
        listOf(
            "Agriculture",
            "Arts",
            "Business and Finance",
            "Environment",
            "Food and Nutrition",
            "Geography",
            "Health and Medicine",
            "History",
            "Human Development",
            "Languages",
            "Law",
            "Learning",
            "Literature",
            "Math",
            "Music",
            "Politics and Government",
            "Reference",
            "Religion",
            "Science",
            "Social Sciences",
            "Sports",
            "Technology",
        )

    val LEVELS =
        listOf(
            "Early Education",
            "Lower Primary",
            "Upper Primary",
            "Lower Secondary",
            "Upper Secondary",
            "Undergraduate",
            "Graduate",
            "Professional",
        )

    fun parseValues(raw: Any?): List<String> =
        when (raw) {
            is List<*> -> raw.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
            is String -> listOf(raw.trim()).filter { it.isNotEmpty() }
            else -> emptyList()
        }
}
