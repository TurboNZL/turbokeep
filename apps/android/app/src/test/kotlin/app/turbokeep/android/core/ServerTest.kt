package app.turbokeep.android.core

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Against a real TurboKeep server (CI starts one): TK_SERVER, TK_USER, TK_PASSWORD. */
class ServerTest {
    @Test fun theAppsCallsDoWhatItExpects() = runBlocking {
        val server = System.getenv("TK_SERVER")
        assumeTrue("no server given", server != null)
        val api = Api(server!!)
        api.login(System.getenv("TK_USER")!!, System.getenv("TK_PASSWORD")!!)
        assertEquals(System.getenv("TK_USER"), api.me().username)

        val made = api.create(JSONObject().put("title", "Unit test item").put("onList", true))
        assertTrue(api.notes(Filter().query(false)).any { it.id == made.id })
        val saved = api.update(made.id, JSONObject().put("text", "x".repeat(900)), made.updatedAt)
        assertEquals(400, api.notes(Filter().query(false)).first { it.id == made.id }.text.length)
        assertEquals(900, api.note(made.id).text.length)

        val conflict = runCatching { api.update(made.id, JSONObject().put("title", "stale"), made.updatedAt) }.exceptionOrNull() as ApiError
        assertEquals(409 to saved.updatedAt, conflict.status to conflict.theirs?.updatedAt)

        // archiving a task with a tag sends it to the tag; undoing brings it back as a task
        api.update(made.id, JSONObject().put("tags", JSONArray(listOf("testing"))))
        val done = api.update(made.id, JSONObject().put("archived", true))
        assertEquals(true to false, done.archived to done.onList)
        assertTrue(api.notes(Filter(Page.ARCHIVE, Scope.ALL).query(false)).any { it.id == made.id })
        val back = api.update(made.id, JSONObject().put("archived", false).put("onList", true))
        assertEquals(false to true, back.archived to back.onList)
        assertTrue(api.tags(withTasks = true).any { it.title == "testing" && it.count == 1 })

        // the tag manager, search, order, the bin, a backup
        api.saveTag("testing", Tag("testing.deep", "🧪", "2fb344"))
        assertEquals("2fb344", api.allTags().first { it.tag.title == "testing.deep" }.tag.color)
        assertTrue(api.notes(Filter(q = "tag:testing").query(false)).any { it.id == made.id })
        assertTrue(api.notes(Filter(q = "-tag:testing").query(false)).none { it.id == made.id })
        val other = api.create(JSONObject().put("title", "Second").put("onList", true))
        api.move(made.id, null, other.id)
        assertEquals(listOf(made.id, other.id), api.notes(Filter().query(false)).sortedWith(manualOrder).map { it.id }.filter { it == made.id || it == other.id })
        val zip = api.export("/api/export/turbokeep")
        assertTrue(zip.name!!.endsWith(".zip"))
        assertEquals(0, api.import("turbokeep", listOf("b.zip" to zip.bytes), dry = true).getInt("notes"))
        api.delete(other.id)

        api.update(made.id, JSONObject().put("trashed", true))
        assertTrue(api.notes(Filter(scope = Scope.ALL).query(false)).none { it.id == made.id })
        assertTrue(api.notes(Filter(Page.BIN).query(false)).any { it.id == made.id })
        assertTrue(api.check().isNotEmpty())
        api.logout()
        assertEquals(401, (runCatching { api.check() }.exceptionOrNull() as ApiError).status)
        assertEquals(401, (runCatching { api.me() }.exceptionOrNull() as ApiError).status)
    }
}
