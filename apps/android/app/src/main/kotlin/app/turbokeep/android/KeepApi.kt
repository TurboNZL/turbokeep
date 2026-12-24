package app.turbokeep.android

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** The calls the native parts make to the server (the widget, quick add). Blocking: call from a background thread. */
object KeepApi {
    class Result(val code: Int, val body: String) { val ok get() = code in 200..299 }

    // redirects are not followed: Cloudflare Access answers with one to its sign-in page, and that page is not an answer
    private val client = OkHttpClient.Builder().followRedirects(false).connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val JSON = "application/json; charset=utf-8".toMediaType()

    fun call(ctx: Context, method: String, path: String, json: String? = null): Result {
        val prefs = ServerPrefs(ctx)
        if (!prefs.signedIn) return Result(401, "Not signed in")
        val b = Request.Builder().url(prefs.serverUrl + path).header("Authorization", "Bearer ${prefs.token}").header("Accept", "application/json")
        if (prefs.cfId.isNotEmpty() && prefs.cfSecret.isNotEmpty()) b.header("CF-Access-Client-Id", prefs.cfId).header("CF-Access-Client-Secret", prefs.cfSecret)
        val body = when {
            json != null -> json.toRequestBody(JSON)
            method == "POST" || method == "PUT" || method == "PATCH" -> "".toRequestBody(JSON)
            else -> null
        }
        b.method(method, body)
        client.newCall(b.build()).execute().use { r ->
            // a token the server no longer knows (revoked, or a new server): forget it, the app asks for a sign-in the next time it is opened
            if (r.code == 401) prefs.token = ""
            return Result(r.code, r.body?.string() ?: "")
        }
    }
}
