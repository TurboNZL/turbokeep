package app.turbokeep

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import turbonzl.kit.paint.Words
import turbonzl.kit.readPalettes
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.Executors

fun json(vararg of: Pair<String, Any?>) = JSONObject().apply { for ((k, v) in of) put(k, JSONObject.wrap(v) ?: JSONObject.NULL) }

/** The host of the core: tells it what happened, does its deeds and holds the screen it describes. No words and no rules here. */
class Model(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) // as long as the app lives
    // one thread for the core, so that everything happens in the order it was done
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val folder = File(app.noBackupFilesDir, "kept").apply { mkdirs() }

    private val hello = JSONObject(Rust.core("hello", "{}"))
    val words = Words(hello.getJSONObject("words"))
    /** The look while nobody has chosen one. */
    private val plain = hello.getJSONObject("look")
    private var settings by mutableStateOf(JSONObject())
    val style get() = settings.optString("style")
    val palette get() = settings.optString("palette").ifEmpty { plain.getString("palette") }
    val follow get() = settings.optBoolean("follow", plain.getBoolean("follow"))
    val firstStyle: String = plain.getString("style")
    val palettes = readPalettes(app.assets.open("palettes.json").bufferedReader().use { it.readText() })

    /** What is to be seen; null until the core has answered the first time. */
    var window by mutableStateOf<JSONObject?>(null); private set
    var said by mutableStateOf<JSONObject?>(null); private set
    var activity: MainActivity? = null
    private var waiting: Job? = null
    private var hush: Job? = null

    init {
        val kept = JSONObject()
        for (f in folder.listFiles().orEmpty()) if (f.extension == "json") runCatching { kept.put(URLDecoder.decode(f.nameWithoutExtension, "UTF-8"), JSONTokener(f.readText()).nextValue()) }
        kept.optJSONObject("settings")?.let { settings = it }
        ask("start", json("kept" to kept))
    }

    /** Asks the core, does what it answers, and draws again. */
    fun ask(name: String, args: JSONObject = JSONObject()) { scope.launch { now(name, args) } }
    private suspend fun now(name: String, args: JSONObject = JSONObject()) {
        val at = System.currentTimeMillis()
        val (answer, screen) = withContext(thread) {
            val r = JSONObject(Rust.core(name, args.put("now", at).put("offset", TimeZone.getDefault().getOffset(at) / 60_000).toString()))
            r to JSONObject(Rust.core("screen", "{}"))
        }
        val deeds = answer.optJSONArray("deeds")
        if (deeds != null) for (i in 0 until deeds.length()) run(deeds.getJSONObject(i))
        window = screen
        waiting?.cancel()
        if (screen.has("again")) waiting = scope.launch { delay(screen.getDouble("again").toLong().coerceIn(20, 60_000)); waiting = null; now("tick") }
    }
    /** What was pressed. The new id is for whatever the press may make. */
    fun use(act: JSONObject, value: Any?, fields: Map<String, String>) =
        ask("act", json("act" to act.getString("act"), "of" to act.opt("of"), "value" to value, "fields" to JSONObject(fields as Map<*, *>), "id" to UUID.randomUUID().toString()))
    fun act(name: String, value: Any? = null) = use(json("act" to name), value, emptyMap())
    /** What is wrong with a code somebody typed, or null. The core answers this at once and changes nothing. */
    fun wrong(code: String): String? = JSONObject(Rust.core("code", json("text" to code).toString())).let { if (it.isNull("wrong")) null else it.getString("wrong") }
    fun hush() { said = null }

    private fun run(d: JSONObject) {
        when (d.getString("do")) {
            "request" -> scope.launch {
                val (status, body) = Wire.send(d.getString("method"), d.getString("url"), d.getJSONObject("headers"), if (d.isNull("body")) null else d.getString("body"))
                now("answer", json("id" to d.getLong("id"), "status" to status, "body" to body))
            }
            "keep" -> keep(d.getString("key"), if (d.isNull("value")) null else d.get("value"))
            "say" -> {
                said = d
                hush?.cancel(); hush = scope.launch { delay(d.getLong("ms")); said = null }
            }
            "copy" -> app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("TurboKeep", d.getString("text")))
            "open" -> try { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(d.getString("url"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: android.content.ActivityNotFoundException) { /* nothing opens those */ }
            "scan" -> activity?.scan()
            "leave" -> activity?.moveTaskToBack(true)
            // there are no widgets on the try-out yet
            "widgets" -> {}
        }
    }
    private fun keep(key: String, value: Any?) {
        if (key == "settings") settings = value as? JSONObject ?: JSONObject()
        scope.launch(thread) {
            val name = URLEncoder.encode(key, "UTF-8")
            val file = File(folder, "$name.json")
            // whole or not at all
            if (value == null) file.delete() else { val next = File(folder, "$name.new"); next.writeText(JSONObject.wrap(value).let { if (it is String) JSONObject.quote(it) else it.toString() }); next.renameTo(file) }
        }
    }
}
