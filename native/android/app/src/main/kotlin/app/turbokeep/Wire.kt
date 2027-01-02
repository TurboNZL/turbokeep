package app.turbokeep

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Carries what the core wants sent. No address and no header is decided here. */
object Wire {
    // a redirect is never followed: the sign-in would go along to wherever it points (Cloudflare Access sends strangers to its own page)
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).followRedirects(false).build()

    /** Status and text; 0 when there was no answer. */
    suspend fun send(method: String, url: String, headers: JSONObject, body: String?): Pair<Int, String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url)
            for (k in headers.keys()) request.header(k, headers.getString(k))
            // the type is in the headers; a POST without anything to say still needs a body
            request.method(method, (body ?: if (method == "POST" || method == "PATCH" || method == "PUT") "" else null)?.toByteArray()?.toRequestBody(if (body != null) "application/json".toMediaType() else null))
            client.newCall(request.build()).execute().use { it.code to (it.body?.string().orEmpty()) }
        } catch (e: java.io.IOException) { 0 to "" } catch (e: IllegalArgumentException) { 0 to "" }
    }
}
