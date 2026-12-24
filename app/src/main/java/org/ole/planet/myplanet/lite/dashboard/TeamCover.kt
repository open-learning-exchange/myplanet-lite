package org.ole.planet.myplanet.lite.dashboard

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class TeamCoverImage(
    val fileName: String,
    val bytes: ByteArray,
    val contentType: String = "image/jpeg",
)

fun TeamDocument.coverImagePath(): String? {
    val teamId = id?.takeIf(String::isNotBlank) ?: return null
    val fileName = coverFileName?.takeIf(String::isNotBlank) ?: return null
    return "teams/${teamId.encodeCoverSegment()}/${fileName.encodeCoverSegment()}"
}

private fun String.encodeCoverSegment(): String =
    URLEncoder.encode(this, StandardCharsets.UTF_8.name()).replace("+", "%20")
