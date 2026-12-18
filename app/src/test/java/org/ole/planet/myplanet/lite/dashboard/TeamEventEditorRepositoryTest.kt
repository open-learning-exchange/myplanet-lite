package org.ole.planet.myplanet.lite.dashboard

import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.ole.planet.myplanet.lite.profile.StoredCredentials

class TeamEventEditorRepositoryTest {
    private val credentials = StoredCredentials("ana", "password")
    private val date = LocalDate.of(2026, 10, 12)
    private val draft = TeamEventDraft("Updated", "New **description**", date.plusDays(2), date.plusDays(3), "10:00", "11:30")
    private fun event(rev: String = "1-abc", creator: String = "ana") = JSONObject()
        .put("_id", "event-1").put("_rev", rev).put("title", "Original").put("description", "Agenda")
        .put("startDate", date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        .put("startTime", "09:00").put("endTime", "10:00").put("recurring", "none")
        .put("createdBy", creator).put("createdDate", 12345).put("sourcePlanet", "source-planet")
        .put("link", JSONObject().put("teams", "team-1").put("extra", "preserve"))
        .put("sync", JSONObject().put("type", "sync").put("planetCode", "owner-planet"))
        .put("otherField", JSONObject().put("preserve", true))
    private fun MockWebServer.body(value: Any) = enqueue(MockResponse().setBody(value.toString()))
    private fun user(roles: List<String> = emptyList(), admin: Boolean = false) = JSONObject()
        .put("name", "ana").put("roles", JSONArray(roles)).put("isUserAdmin", admin)

    @Test fun `community author leader and admin can manage events while unrelated learners cannot`() = runTest {
        for (kind in listOf("author", "leader", "admin", "learner")) {
            MockWebServer().use { server ->
                server.start()
                val document = event(creator = if (kind == "author") "ana" else "juan")
                    .put("link", JSONObject().put("teams", "planet-a@nation-a"))
                val account = user(if (kind == "leader") listOf("leader") else listOf("learner"), kind == "admin")
                val repository = TeamEventEditorRepository()
                server.body(document); server.body(account)
                val permissions = repository.permissions(server.url("/").toString(), credentials, "cookie",
                    "planet-a@nation-a", "event-1").getOrThrow()
                assertEquals(kind, kind != "learner", permissions.canEdit)
                assertEquals(kind, kind != "learner", permissions.canDelete)
                server.body(document); server.body(account)
                if (kind != "learner") server.body("""{"ok":true,"id":"event-1","rev":"2-new"}""")
                val saved = repository.save(server.url("/").toString(), credentials, "cookie",
                    "planet-a@nation-a", "event-1", "1-abc", draft)
                assertEquals(kind, kind != "learner", saved.isSuccess)
                if (kind == "learner") assertTrue(saved.exceptionOrNull() is CalendarAccessDeniedException)
                assertEquals(if (kind == "learner") 4 else 5, server.requestCount)
            }
        }
    }

    @Test fun `creator edit sends full latest document preserving immutable and unknown fields`() = runTest {
        MockWebServer().use { server ->
            server.start(); val original = event()
            server.body(original); server.body(user())
            server.body("""{"ok":true,"id":"event-1","rev":"2-def"}""")
            val result = TeamEventEditorRepository().save(server.url("/").toString(), credentials, "cookie",
                "team-1", "event-1", "1-abc", draft).getOrThrow()
            assertEquals("2-def", result.revision)
            assertEquals("Updated", result.title)
            assertEquals("/db/meetups/event-1", server.takeRequest().path)
            assertTrue(server.takeRequest().path!!.startsWith("/db/_users/"))
            val request = server.takeRequest()
            assertEquals("/db/meetups", request.path); assertEquals("POST", request.method)
            val sent = JSONObject(request.body.readUtf8())
            for (key in listOf("_id", "_rev", "createdBy", "createdDate", "sourcePlanet", "link", "sync", "otherField")) {
                assertEquals(key, original.get(key).toString(), sent.get(key).toString())
            }
            assertEquals("New **description**", sent.getString("description"))
            assertEquals("cookie", request.getHeader("Cookie"))
        }
    }

    @Test fun `normal member cannot edit someone elses event`() = runTest {
        MockWebServer().use { server ->
            server.start(); server.body(event(creator = "juan")); server.body(user())
            val result = TeamEventEditorRepository().save(server.url("/").toString(), credentials, null,
                "team-1", "event-1", "1-abc", draft)
            assertTrue(result.exceptionOrNull() is CalendarAccessDeniedException)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `leaders and admins cannot open or save someone elses event`() = runTest {
        for (kind in listOf("community", "admin", "team", "couchdb-admin")) {
            MockWebServer().use { server ->
                server.start()
                val roles = when (kind) {
                    "community" -> listOf("leader")
                    "couchdb-admin" -> listOf("_admin")
                    else -> emptyList()
                }
                val repository = TeamEventEditorRepository()
                repeat(2) { server.body(event(creator = "juan")); server.body(user(roles, kind == "admin")) }
                assertTrue(repository.load(server.url("/").toString(), credentials, null,
                    "team-1", "event-1").exceptionOrNull() is CalendarAccessDeniedException)
                assertTrue(repository.save(server.url("/").toString(), credentials, null,
                    "team-1", "event-1", "1-abc", draft).exceptionOrNull() is CalendarAccessDeniedException)
                assertEquals(4, server.requestCount)
                repeat(4) { assertEquals("GET", server.takeRequest().method) }
            }
        }
    }

    @Test fun `permissions and team association are checked again when saving`() = runTest {
        MockWebServer().use { server ->
            server.start(); server.body(event().put("link", JSONObject().put("teams", "another-team")))
            assertTrue(TeamEventEditorRepository().load(server.url("/").toString(), credentials, null,
                "team-1", "event-1").exceptionOrNull() is CalendarAccessDeniedException)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun `changed revision returns latest document before posting instead of overwriting`() = runTest {
        MockWebServer().use { server ->
            server.start(); server.body(event("2-new")); server.body(user())
            val failure = TeamEventEditorRepository().save(server.url("/").toString(), credentials, null,
                "team-1", "event-1", "1-abc", draft).exceptionOrNull() as CalendarEditConflictException
            assertEquals("2-new", failure.latest.meetup.revision)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `409 downloads latest revision and requires explicit retry`() = runTest {
        MockWebServer().use { server ->
            server.start(); server.body(event()); server.body(user())
            server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"conflict"}"""))
            server.body(event("3-new")); server.body(user())
            val failure = TeamEventEditorRepository().save(server.url("/").toString(), credentials, null,
                "team-1", "event-1", "1-abc", draft).exceptionOrNull() as CalendarEditConflictException
            assertEquals("3-new", failure.latest.meetup.revision)
            assertEquals(5, server.requestCount)
            val paths = (0 until 5).map { server.takeRequest().path }
            assertEquals("/db/meetups/event-1", paths[3])
        }
    }
    @Test fun `deletion keeps the event fields and checks each bulk result`() = runTest {
        MockWebServer().use { server ->
            server.start(); server.body(event()); server.body(user())
            server.body("""[{"ok":true,"id":"event-1","rev":"2-deleted"}]""")
            assertEquals("2-deleted", TeamEventEditorRepository().delete(server.url("/").toString(), credentials,
                "cookie", "team-1", "event-1", "1-abc").getOrThrow())
            server.takeRequest(); server.takeRequest()
            val request = server.takeRequest()
            assertEquals("/db/meetups/_bulk_docs", request.path)
            val docs = JSONObject(request.body.readUtf8()).getJSONArray("docs")
            val tombstone = docs.getJSONObject(0)
            assertEquals(1, docs.length())
            // The deletion keeps the event's fields so it replicates like Planet's
            assertEquals("team-1", tombstone.getJSONObject("link").getString("teams"))
            assertEquals("owner-planet", tombstone.getJSONObject("sync").getString("planetCode"))
            assertEquals("event-1", tombstone.getString("_id"))
            assertEquals("1-abc", tombstone.getString("_rev"))
            assertTrue(tombstone.getBoolean("_deleted"))
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun `deletion rejects unauthorized users and HTTP 200 bulk errors`() = runTest {
        for (otherCreator in listOf(true, false)) {
            MockWebServer().use { server ->
                server.start(); server.body(event(creator = if (otherCreator) "juan" else "ana")); server.body(user())
                if (!otherCreator) server.body("""[{"id":"event-1","error":"forbidden","reason":"denied"}]""")
                else server.body("""{"_id":"team-1","createdBy":"org.couchdb.user:juan"}""")
                assertTrue(TeamEventEditorRepository().delete(server.url("/").toString(), credentials, null,
                    "team-1", "event-1", "1-abc").exceptionOrNull() is CalendarAccessDeniedException)
                assertEquals(3, server.requestCount)
            }
        }
    }

    @Test fun `bulk deletion conflict reloads latest event without deleting again`() = runTest {
        MockWebServer().use { server ->
            server.start(); server.body(event()); server.body(user())
            server.body("""[{"id":"event-1","error":"conflict"}]""")
            server.body(event("2-new")); server.body(user())
            val failure = TeamEventEditorRepository().delete(server.url("/").toString(), credentials, null,
                "team-1", "event-1", "1-abc").exceptionOrNull() as CalendarEditConflictException
            assertEquals("2-new", failure.latest.meetup.revision)
            assertEquals(5, server.requestCount)
        }
    }

    @Test fun `admins and team owners can delete but still cannot edit others events`() = runTest {
        for (kind in listOf("admin", "owner", "couchdb-admin")) {
            MockWebServer().use { server ->
                server.start(); server.body(event(creator = "juan"))
                server.body(user(if (kind == "couchdb-admin") listOf("_admin") else emptyList(), kind == "admin"))
                if (kind == "owner") server.body("""{"_id":"team-1","createdBy":"org.couchdb.user:ana"}""")
                server.body("""[{"ok":true,"id":"event-1","rev":"2-deleted"}]""")
                assertEquals("2-deleted", TeamEventEditorRepository().delete(server.url("/").toString(), credentials,
                    null, "team-1", "event-1", "1-abc").getOrThrow())
            }
        }
    }

    @Test fun `team leader is not automatically team owner for deletion`() = runTest {
        MockWebServer().use { server ->
            server.start(); server.body(event(creator = "juan")); server.body(user(listOf("leader")))
            server.body("""{"_id":"team-1","createdBy":"org.couchdb.user:juan"}""")
            assertTrue(TeamEventEditorRepository().delete(server.url("/").toString(), credentials, null,
                "team-1", "event-1", "1-abc").exceptionOrNull() is CalendarAccessDeniedException)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun `menu permissions separate editing from deletion privileges`() = runTest {
        for (kind in listOf("creator", "admin", "owner", "member")) {
            MockWebServer().use { server ->
                server.start(); server.body(event(creator = if (kind == "creator") "ana" else "juan"))
                server.body(user(admin = kind == "admin"))
                if (kind in listOf("owner", "member")) {
                    server.body(JSONObject().put("_id", "team-1").put("createdBy",
                        if (kind == "owner") "org.couchdb.user:ana" else "org.couchdb.user:juan"))
                }
                val permissions = TeamEventEditorRepository().permissions(server.url("/").toString(), credentials,
                    null, "team-1", "event-1").getOrThrow()
                assertEquals(kind == "creator", permissions.canEdit)
                assertEquals(kind != "member", permissions.canDelete)
            }
        }
    }

}
