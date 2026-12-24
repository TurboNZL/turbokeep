// The server's JSON API (apps/server/src/app.ts), signed in with a token. Blocking calls made on the IO dispatcher.
package nz.turbo.keep

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** `status` 0: the server could not be reached. `theirs`: on a 409, the note as it is on the server. */
class ApiError(val status: Int, message: String, val theirs: Note? = null) : Exception(message)

class Api(val url: String, var token: String = "", private val cfId: String = "", private val cfSecret: String = "") {
    private val http = OkHttpClient.Builder().followRedirects(false).connectTimeout(15, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()

    private suspend fun call(method: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
        val address = (url.trimEnd('/') + path).toHttpUrlOrNull() ?: throw ApiError(0, "That is not a web address: $url")
        val request = Request.Builder().url(address).apply {
            if (token.isNotEmpty()) header("Authorization", "Bearer $token")
            if (cfId.isNotEmpty() && cfSecret.isNotEmpty()) { header("CF-Access-Client-Id", cfId); header("CF-Access-Client-Secret", cfSecret) }
            method(method, body?.toString()?.toRequestBody("application/json".toMediaType()) ?: if (method == "POST") "".toRequestBody() else null)
        }.build()
        val (status, text) = try {
            http.newCall(request).execute().use { it.code to (it.body?.string() ?: "") }
        } catch (e: IOException) {
            throw ApiError(0, "Cannot reach the server")
        }
        if (status in 300..399) throw ApiError(status, "The request was redirected. Behind Cloudflare Access that means the service token was not accepted.")
        if (status !in 200..299) {
            val o = runCatching { JSONObject(text) }.getOrNull()
            throw ApiError(status, o?.optString("error")?.ifEmpty { null } ?: "Server said $status", o?.optJSONObject("note")?.let(Note::read))
        }
        // a success that is not JSON is not TurboKeep (a sign-in page, a proxy's error page)
        if (!text.trimStart().startsWith("{") && !text.trimStart().startsWith("[")) throw ApiError(status, "The address answered, but not like TurboKeep")
        text
    }

    /** Signs in and keeps the token the server makes for this device. */
    suspend fun login(username: String, password: String, device: String) {
        token = JSONObject(call("POST", "/api/auth/login", JSONObject().put("username", username).put("password", password).put("device", device))).getString("token")
    }
    suspend fun me(): String = JSONObject(call("GET", "/api/auth/me")).getJSONObject("user").getString("username")
    suspend fun logout() { call("POST", "/api/auth/logout") }

    /** The list for a scope; texts are cut to a preview, the open note is fetched whole. */
    suspend fun notes(scope: Scope): List<Note> {
        val q = when (scope) { Scope.TASKS -> "&list=1"; Scope.DUE -> "&due=any"; Scope.ARCHIVE -> "&view=archived"; Scope.ALL -> "" }
        return Note.readList(JSONArray(call("GET", "/api/notes?excerpt=1$q")))
    }
    suspend fun note(id: String): Note = Note.read(JSONObject(call("GET", "/api/notes/$id")))
    suspend fun create(fields: JSONObject): Note = Note.read(JSONObject(call("POST", "/api/notes", fields)))
    /** `base`: the `updatedAt` last seen; a change of title or text made elsewhere since then is a 409 instead of being overwritten. */
    suspend fun update(id: String, patch: JSONObject, base: String? = null): Note {
        val body = JSONObject(patch.toString())
        if (base != null) body.put("base", base)
        return Note.read(JSONObject(call("PATCH", "/api/notes/$id", body)))
    }
    suspend fun tags(): List<Tag> = JSONArray(call("GET", "/api/tags?tasks=1")).let { a ->
        List(a.length()) { a.getJSONObject(it).run { Tag(getString("title"), optString("emoji"), optString("color"), optInt("count")) } }
    }
}
