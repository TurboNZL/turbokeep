// The server's JSON API (apps/server/src/app.ts), signed in with a token. Blocking calls made on the IO dispatcher.
package app.turbokeep.android.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** `status` 0: the server could not be reached. `theirs`: on a 409, the note as it is on the server. */
class ApiError(val status: Int, message: String, val theirs: Note? = null) : Exception(message)

class Api(address: String, var token: String = "", val cfId: String = "", val cfSecret: String = "") {
    val url = address.trim().trimEnd('/')
    val hasAccess get() = cfId.isNotEmpty() && cfSecret.isNotEmpty()
    class Reply(val status: Int, val bytes: ByteArray, val location: String, val name: String?, val notExported: Int) { val text get() = bytes.toString(Charsets.UTF_8) }

    private suspend fun send(method: String, path: String, body: RequestBody? = null): Reply = withContext(Dispatchers.IO) {
        val address = (url + path).toHttpUrlOrNull() ?: throw ApiError(0, "That is not a web address: $url")
        val request = Request.Builder().url(address).apply {
            if (token.isNotEmpty()) header("Authorization", "Bearer $token")
            if (hasAccess) { header("CF-Access-Client-Id", cfId); header("CF-Access-Client-Secret", cfSecret) }
            method(method, body ?: if (method in setOf("POST", "PUT", "PATCH")) "".toRequestBody() else null)
        }.build()
        try {
            http.newCall(request).execute().use { r ->
                Reply(r.code, r.body?.bytes() ?: ByteArray(0), r.header("Location") ?: "", Regex("filename=\"([^\"]+)\"").find(r.header("Content-Disposition") ?: "")?.groupValues?.get(1), r.header("X-Not-Exported")?.toIntOrNull() ?: 0)
            }
        } catch (e: IOException) {
            throw ApiError(0, "Cannot reach the server")
        } catch (e: IllegalArgumentException) {
            throw ApiError(0, "The address or the service token has characters that cannot be sent")
        }
    }

    private fun json(body: JSONObject) = body.toString().toRequestBody("application/json".toMediaType())
    private fun isJson(t: String) = t.trimStart().let { it.startsWith("{") || it.startsWith("[") }

    private fun checked(r: Reply): Reply {
        if (r.status in 200..299) return r
        val o = runCatching { JSONObject(r.text) }.getOrNull()
        if (r.status in 300..399 || (o == null && r.status in setOf(401, 403))) throw ApiError(403, accessRefused())
        throw ApiError(r.status, o?.optString("error")?.ifEmpty { null } ?: "Server said ${r.status}", o?.optJSONObject("note")?.let(Note::read))
    }

    private suspend fun call(method: String, path: String, body: RequestBody? = null): String {
        val t = checked(send(method, path, body)).text
        // a success that is not JSON is not TurboKeep (a sign-in page, a proxy's error page)
        if (!isJson(t)) throw ApiError(502, "The address answered, but not like TurboKeep. ${if (hasAccess) "" else accessRefused()}".trim())
        return t
    }

    private fun accessRefused() = if (hasAccess) "Cloudflare Access turned this phone away: the service token is wrong, was replaced, or no Service Auth policy lets it in. Save a new one in TurboKeep on your computer (Settings > This app > Pair a phone) and pair again."
        else "Cloudflare Access turned this phone away, and it has no service token. In TurboKeep on your computer, open Settings > This app > Pair a phone, save the service token there and make a new code."

    /** Tries the connection step by step and says which step failed. Returns the server's version. */
    suspend fun check(): String {
        val r = try { send("GET", "/api/health") } catch (e: ApiError) { throw ApiError(0, "Nothing answered at $url. Check the address, and that this phone can reach it from where it is.") }
        val version = JSONObject(call("GET", "/api/health").takeIf { r.status == 200 } ?: checked(r).text).optString("version")
        if (token.isNotEmpty()) try { me() } catch (e: ApiError) { throw if (e.status == 401) ApiError(401, "The server answers, but this code's sign-in is no longer valid. Make a new code.") else e }
        return version
    }

    /** Signs in and keeps the token the server makes for this device. */
    suspend fun login(username: String, password: String) {
        token = JSONObject(call("POST", "/api/auth/login", json(JSONObject().put("username", username).put("password", password).put("device", "Android app")))).getString("token")
    }
    class Me(val username: String, val owner: Boolean)
    suspend fun me(): Me = JSONObject(call("GET", "/api/auth/me")).getJSONObject("user").run { Me(getString("username"), optBoolean("owner")) }
    suspend fun logout() { call("POST", "/api/auth/logout") }
    suspend fun changePassword(current: String, next: String) { call("POST", "/api/auth/password", json(JSONObject().put("current", current).put("next", next))) }

    data class Token(val id: String, val name: String, val createdAt: String, val lastUsed: String?)
    suspend fun tokens() = JSONArray(call("GET", "/api/tokens")).objects { Token(it.getString("id"), it.getString("name"), it.optString("createdAt"), if (it.isNull("lastUsed")) null else it.optString("lastUsed")) }
    suspend fun createToken(name: String): String = JSONObject(call("POST", "/api/tokens", json(JSONObject().put("name", name)))).getString("token")
    suspend fun deleteToken(id: String) { call("DELETE", "/api/tokens/$id") }

    /** The list for a filter; texts are cut to a preview, the open note is fetched whole. */
    suspend fun notes(query: Map<String, String>): List<Note> =
        Note.readList(JSONArray(call("GET", "/api/notes?" + query.entries.joinToString("&") { "${it.key}=${enc(it.value)}" })))
    suspend fun note(id: String): Note = Note.read(JSONObject(call("GET", "/api/notes/$id")))
    suspend fun create(fields: JSONObject): Note = Note.read(JSONObject(call("POST", "/api/notes", json(fields))))
    /** `base`: the `updatedAt` last seen; a change of title or text made elsewhere since then is a 409 instead of being overwritten. */
    suspend fun update(id: String, patch: JSONObject, base: String? = null): Note {
        val body = JSONObject(patch.toString())
        if (base != null) body.put("base", base)
        return Note.read(JSONObject(call("PATCH", "/api/notes/$id", json(body))))
    }
    suspend fun move(id: String, above: String?, below: String?): Note =
        Note.read(JSONObject(call("POST", "/api/notes/$id/move", json(JSONObject().put("above", above ?: JSONObject.NULL).put("below", below ?: JSONObject.NULL)))))
    suspend fun delete(id: String) { call("DELETE", "/api/notes/$id") }
    suspend fun emptyBin() { call("POST", "/api/notes/empty-trash") }

    private fun tag(o: JSONObject, count: Int) = Tag(o.getString("title"), o.optString("emoji"), o.optString("color"), count, o.optBoolean("keepTasks"), o.optBoolean("retired"))
    suspend fun tags(archived: Boolean = false, withTasks: Boolean = false): List<Tag> =
        JSONArray(call("GET", "/api/tags?view=${if (archived) "archived" else "live"}${if (withTasks) "&tasks=1" else ""}")).objects { tag(it, it.optInt("count")) }
    class TagCounts(val tag: Tag, val notes: Int, val tasks: Int, val archived: Int, val trashed: Int)
    suspend fun allTags(): List<TagCounts> = JSONArray(call("GET", "/api/tags?view=all")).objects { TagCounts(tag(it, it.optInt("notes")), it.optInt("notes"), it.optInt("tasks"), it.optInt("archived"), it.optInt("trashed")) }
    suspend fun saveTag(was: String, t: Tag) {
        val body = JSONObject().put("title", t.title).put("emoji", t.emoji).put("color", t.color).put("keepTasks", t.keepTasks).put("retired", t.retired)
        if (was != t.title) body.put("from", was).put("to", t.title)
        call("PATCH", "/api/tags", json(body))
    }
    suspend fun deleteTag(title: String, tree: Boolean) { call("DELETE", "/api/tags?title=${enc(title)}${if (tree) "&tree=1" else ""}") }
    /** an imported emoji's picture (a tag names it `:<12 hex digits>:`) */
    suspend fun emoji(id: String): ByteArray = checked(send("GET", "/api/emoji/$id")).bytes

    suspend fun export(path: String): Reply = checked(send("GET", path))
    suspend fun import(kind: String, files: List<Pair<String, ByteArray>>, dry: Boolean): JSONObject {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
        for ((name, data) in files) form.addFormDataPart("file", name, data.toRequestBody("application/octet-stream".toMediaType()))
        return JSONObject(call("POST", "/api/import/$kind${if (dry) "?dry=1" else ""}", form.build()))
    }

    suspend fun serverUpdate(): JSONObject = JSONObject(call("GET", "/api/admin/update"))
    suspend fun startServerUpdate() { call("POST", "/api/admin/update") }

    companion object {
        private val http = OkHttpClient.Builder().followRedirects(false).connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        fun enc(v: String): String = java.net.URLEncoder.encode(v, "UTF-8")
        private fun <T> JSONArray.objects(f: (JSONObject) -> T) = List(length()) { f(getJSONObject(it)) }
    }
}
