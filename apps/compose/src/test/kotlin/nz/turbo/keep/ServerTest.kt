package nz.turbo.keep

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
        api.login(System.getenv("TK_USER")!!, System.getenv("TK_PASSWORD")!!, "test")
        assertEquals(System.getenv("TK_USER"), api.me())

        val made = api.create(JSONObject().put("title", "Unit test item").put("onList", true))
        assertTrue(api.notes(Scope.TASKS).any { it.id == made.id })
        val saved = api.update(made.id, JSONObject().put("text", "x".repeat(900)), made.updatedAt)
        assertEquals(400, api.notes(Scope.TASKS).first { it.id == made.id }.text.length)
        assertEquals(900, api.note(made.id).text.length)

        val conflict = runCatching { api.update(made.id, JSONObject().put("title", "stale"), made.updatedAt) }.exceptionOrNull() as ApiError
        assertEquals(409 to saved.updatedAt, conflict.status to conflict.theirs?.updatedAt)

        // archiving a task with a tag sends it to the tag; undoing brings it back as a task
        api.update(made.id, JSONObject().put("tags", JSONArray(listOf("testing"))))
        val done = api.update(made.id, JSONObject().put("archived", true))
        assertEquals(true to false, done.archived to done.onList)
        assertTrue(api.notes(Scope.ARCHIVE).any { it.id == made.id })
        val back = api.update(made.id, JSONObject().put("archived", false).put("onList", true))
        assertEquals(false to true, back.archived to back.onList)
        assertTrue(api.tags().any { it.title == "testing" })

        api.update(made.id, JSONObject().put("trashed", true))
        assertTrue(api.notes(Scope.ALL).none { it.id == made.id })
        api.logout()
        assertEquals(401, (runCatching { api.me() }.exceptionOrNull() as ApiError).status)
    }
}
