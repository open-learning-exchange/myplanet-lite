package org.ole.planet.myplanet.lite.dashboard

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Cover image picked while creating a team. It is sent inline as a CouchDB attachment and
 * referenced through the team document's `coverFileName`, the same contract used by Planet
 * web and myPlanet.
 */
class TeamCoverImage(
    val fileName: String,
    val bytes: ByteArray,
    val contentType: String = "image/jpeg",
)

/** Relative `teams/{id}/{file}` path for [DashboardPostImageLoader], or null without a cover. */
fun TeamDocument.coverImagePath(): String? {
    val teamId = id?.takeIf(String::isNotBlank) ?: return null
    val fileName = coverFileName?.takeIf(String::isNotBlank) ?: return null
    return "teams/${teamId.encodeCoverSegment()}/${fileName.encodeCoverSegment()}"
}

private fun String.encodeCoverSegment(): String =
    URLEncoder.encode(this, StandardCharsets.UTF_8.name()).replace("+", "%20")
