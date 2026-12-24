package app.turbokeep.android.core

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** The connection behind a stand-in for Cloudflare Access: what the phone sends, and what it says when it is turned away. */
class ApiTest {
    private val gate = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val through = x.requestHeaders.getFirst("CF-Access-Client-Id") == "id.access" && x.requestHeaders.getFirst("CF-Access-Client-Secret") == "right"
            if (!through) { x.responseHeaders.add("Location", "https://t.cloudflareaccess.com/cdn-cgi/access/login"); x.sendResponseHeaders(302, -1) }
            else {
                val signedIn = x.requestHeaders.getFirst("Authorization") == "Bearer tk_good"
                val (code, body) = if (x.requestURI.path == "/api/health") 200 to """{"ok":true,"version":"v1"}""" else if (signedIn) 200 to """{"user":{"id":1,"username":"me"}}""" else 401 to """{"error":"Not signed in"}"""
                x.sendResponseHeaders(code, body.length.toLong()); x.responseBody.use { it.write(body.toByteArray()) }
            }
            x.close()
        }
        start()
    }
    private val url = "http://127.0.0.1:${gate.address.port}"
    @After fun stop() = gate.stop(0)

    private fun failure(api: Api) = runBlocking { runCatching { api.check() }.exceptionOrNull() as ApiError }

    @Test fun theServiceTokenGoesWithEveryRequest() = runBlocking { assertEquals("v1", Api(url, "tk_good", "id.access", "right").check()) }
    @Test fun withoutOneItSaysWhatIsMissing() = assertTrue(failure(Api(url, "tk_good")).message!!.contains("it has no service token"))
    @Test fun aWrongOneIsNamed() = assertTrue(failure(Api(url, "tk_good", "id.access", "old")).message!!.contains("the service token is wrong"))
    @Test fun aRevokedCodeIsNotBlamedOnCloudflare() = assertEquals(401, failure(Api(url, "tk_gone", "id.access", "right")).status)
    @Test fun nothingThereIsSaidPlainly() = assertTrue(failure(Api("http://127.0.0.1:1", "tk")).message!!.startsWith("Nothing answered"))
}
