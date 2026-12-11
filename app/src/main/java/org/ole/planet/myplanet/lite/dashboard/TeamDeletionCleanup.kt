/*
 * Author: Walfre López Prado
 * Email: loppra@plataformasinformaticas.com
 * Creation date: 2026-12-11
 */

package org.ole.planet.myplanet.lite.dashboard

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Removes what belongs to a team before it is archived. Planet web only archives the team document;
 * this app also clears what hangs from it:
 * - calendar events (`meetups` linked to the team),
 * - the team's own surveys and their responses; adopted copies (`sourceSurveyId`) are kept, because
 *   the source survey's results still read their answers,
 * - voices posted in the team; a voice that was also shared elsewhere only loses the team,
 * - resources uploaded privately for the team.
 * Memberships, join requests and resource links are removed by [removeTeamRecords] once the team
 * itself is archived, so a failure halfway leaves the leader able to retry. Deleted documents keep
 * their fields so the deletions replicate like Planet's.
 */
internal class TeamDeletionCleanup(private val couch: CouchRequests) {
    fun removeContent(teamId: String) {
        deleteAll("meetups", JSONObject().put("link.teams", teamId))
        removeOwnSurveys(teamId)
        removeVoices(teamId)
        deleteAll("resources", JSONObject().put("privateFor.teams", teamId))
    }

    fun removeTeamRecords(teamId: String) {
        val docTypes = JSONArray().put("membership").put("request").put("resourceLink")
        deleteAll("teams", JSONObject().put("teamId", teamId).put("docType", JSONObject().put("\$in", docTypes)))
    }

    private fun removeOwnSurveys(teamId: String) {
        val selector = JSONObject().put("teamId", teamId).put("type", "survey")
            .put("sourceSurveyId", JSONObject().put("\$exists", false))
        repeatUntilEmpty("exams", selector) { surveys ->
            for (index in 0 until surveys.length()) {
                deleteAll("submissions", JSONObject().put("parentId", surveys.getJSONObject(index).getString("_id")))
            }
            couch.bulk("exams", surveys.toDeletions())
        }
    }

    private fun removeVoices(teamId: String) {
        val teamView = JSONObject().put("_id", teamId).put("section", "teams")
        val selector = JSONObject().put(
            "\$or",
            JSONArray()
                .put(JSONObject().put("viewableBy", "teams").put("viewableId", teamId))
                .put(JSONObject().put("viewIn", JSONObject().put("\$elemMatch", teamView))),
        )
        repeatUntilEmpty("news", selector, fields = null) { posts ->
            val changes = JSONArray()
            for (index in 0 until posts.length()) changes.put(withoutTeam(posts.getJSONObject(index), teamId))
            couch.bulk("news", changes)
        }
    }

    private fun withoutTeam(post: JSONObject, teamId: String): JSONObject {
        val views = post.optJSONArray("viewIn") ?: JSONArray()
        val remaining = JSONArray()
        for (index in 0 until views.length()) {
            val view = views.optJSONObject(index) ?: continue
            if (!(view.optString("_id") == teamId && view.optString("section") == "teams")) remaining.put(view)
        }
        if (remaining.length() == 0) return post.deletion()
        if (post.optString("viewableId") == teamId) {
            post.remove("viewableBy")
            post.remove("viewableId")
        }
        return post.put("viewIn", remaining)
    }

    private fun deleteAll(db: String, selector: JSONObject) =
        repeatUntilEmpty(db, selector) { docs -> couch.bulk(db, docs.toDeletions()) }

    /** Deleted or changed documents stop matching, so the same query is repeated until it is empty. */
    private fun repeatUntilEmpty(
        db: String,
        selector: JSONObject,
        fields: JSONArray? = null,
        handle: (JSONArray) -> Unit,
    ) {
        repeat(MAX_ROUNDS) {
            val docs = couch.find(db, selector, fields, PAGE_SIZE)
            if (docs.length() == 0) return
            handle(docs)
        }
        throw IOException("Too many documents left in $db")
    }

    private fun JSONArray.toDeletions() = JSONArray().also { out ->
        for (index in 0 until length()) out.put(getJSONObject(index).deletion())
    }

    /**
     * Keeps the document's fields, as Planet does, so the deletion still matches the replication
     * selectors (teamId, docType, link, sync…) and reaches the parent or child planet.
     */
    private fun JSONObject.deletion() = JSONObject(toString()).put("_deleted", true)

    private companion object {
        const val PAGE_SIZE = 500
        const val MAX_ROUNDS = 200
    }
}

/** The CouchDB calls the cleanup needs, so it stays independent of the HTTP plumbing. */
internal interface CouchRequests {
    fun find(db: String, selector: JSONObject, fields: JSONArray?, limit: Int): JSONArray

    /** Writes the documents with `_bulk_docs` and fails if any of them was rejected. */
    fun bulk(db: String, docs: JSONArray)
}
