package org.ole.planet.myplanet.lite.model

data class LanguageOption(
    val languageTag: String,
    val labelRes: Int,
    val levelArrayRes: Int = 0,
)
