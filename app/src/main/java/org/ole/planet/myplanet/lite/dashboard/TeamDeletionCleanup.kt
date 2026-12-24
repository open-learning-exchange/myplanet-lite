package org.ole.planet.myplanet.lite.dashboard

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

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

    private fun JSONObject.deletion() = JSONObject(toString()).put("_deleted", true)

    private companion object {
        const val PAGE_SIZE = 500
        const val MAX_ROUNDS = 200
    }
}

internal interface CouchRequests {
    fun find(db: String, selector: JSONObject, fields: JSONArray?, limit: Int): JSONArray

    fun bulk(db: String, docs: JSONArray)
}
