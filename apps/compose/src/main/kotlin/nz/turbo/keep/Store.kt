// The app's state and what can be done with it. Screens read it and call it; nothing is drawn here.
package nz.turbo.keep

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

enum class Style(val label: String) { LIQUID("Liquid Glass"), EXPRESSIVE("Expressive") }

/** A message at the bottom, with something to undo when it can be. */
data class Note2(val id: Long, val message: String, val undo: (() -> Unit)? = null)

/** The open note: what the editor shows. `note` follows what is typed. */
class Open(val id: String) {
    var note by mutableStateOf<Note?>(null)
    var status by mutableStateOf(Save.SAVED)
    var theirs by mutableStateOf<Note?>(null)
    var saver: Saver? = null
}

fun dateTitle(at: LocalDateTime = LocalDateTime.now()): String = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy 'at' HH:mm", Locale.ENGLISH).format(at)

class Store(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("keep", Context.MODE_PRIVATE)
    private var api: Api? = prefs.getString("url", null)?.let { Api(it, prefs.getString("token", "") ?: "", prefs.getString("cfId", "") ?: "", prefs.getString("cfSecret", "") ?: "") }

    var connected by mutableStateOf(api != null); private set
    var busy by mutableStateOf(false); private set
    var connectError by mutableStateOf<String?>(null); private set
    var style by mutableStateOf(Style.entries.getOrElse(prefs.getInt("style", 0)) { Style.LIQUID }); private set
    /** a palette id, or "system" for purple in the phone's light or dark */
    var palette by mutableStateOf(prefs.getString("palette", "system")!!); private set
    var scope by mutableStateOf(Scope.TASKS); private set
    var notes by mutableStateOf(cached(Scope.TASKS)); private set
    var tags by mutableStateOf<List<Tag>>(emptyList()); private set
    var error by mutableStateOf<String?>(null); private set
    var loading by mutableStateOf(false); private set
    var open by mutableStateOf<Open?>(null); private set
    var message by mutableStateOf<Note2?>(null); private set
    /** ticked off, still on screen while the tick plays */
    var finishing by mutableStateOf<Set<String>>(emptySet()); private set
    private var messageJob: Job? = null

    init { if (connected) refresh() }

    fun choose(s: Style) { style = s; prefs.edit().putInt("style", s.ordinal).apply() }
    fun choose(p: String) { palette = p; prefs.edit().putString("palette", p).apply() }

    // ---- connecting ----
    fun pair(code: String) {
        val p = readPairCode(code) ?: run { connectError = "That is not a TurboKeep pairing code (they start with KEEP1-)"; return }
        connect(Api(p.url, p.token, p.cfId, p.cfSecret), p.cfId, p.cfSecret) { it.me() }
    }

    fun signIn(url: String, user: String, password: String, cfId: String, cfSecret: String) {
        val address = url.trim().trimEnd('/').let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        connect(Api(address, "", cfId.trim(), cfSecret.trim()), cfId.trim(), cfSecret.trim()) { it.login(user.trim(), password, "Android (Compose test)") }
    }

    private fun connect(next: Api, cfId: String, cfSecret: String, check: suspend (Api) -> Unit) {
        if (busy) return
        busy = true; connectError = null
        viewModelScope.launch {
            try {
                check(next)
                api = next
                prefs.edit().putString("url", next.url).putString("token", next.token).putString("cfId", cfId).putString("cfSecret", cfSecret).apply()
                connected = true
                refresh()
            } catch (e: Exception) { connectError = e.message } finally { busy = false }
        }
    }

    fun signOut() {
        val old = api
        viewModelScope.launch { runCatching { old?.logout() } }
        val keep = style to palette
        prefs.edit().clear().putInt("style", keep.first.ordinal).putString("palette", keep.second).apply()
        api = null; connected = false; notes = emptyList(); tags = emptyList(); open = null; scope = Scope.TASKS
    }

    // ---- the list ----
    private fun cached(s: Scope): List<Note> = runCatching { Note.readList(JSONArray(prefs.getString("list.${s.name}", "[]"))) }.getOrDefault(emptyList())
    private fun keep(s: Scope, list: List<Note>) = prefs.edit().putString("list.${s.name}", JSONArray(list.map { it.json() }).toString()).apply()

    fun show(s: Scope) { if (s != scope) { scope = s; notes = cached(s); refresh() } }

    fun refresh() {
        val api = api ?: return
        val asked = scope
        loading = true
        viewModelScope.launch {
            try {
                val list = api.notes(asked)
                keep(asked, list)
                if (asked == scope) { notes = order(list); error = null }
                tags = api.tags()
            } catch (e: ApiError) {
                if (e.status == 401) signOut() else error = e.message
            } catch (e: Exception) { error = e.message } finally { loading = false }
        }
    }

    private fun order(list: List<Note>) = if (scope == Scope.DUE) dueSoon(list) else list.sortedWith(manualOrder)

    /** puts a changed note where it belongs in the list on screen */
    private fun place(n: Note) {
        val short = n.copy(text = n.text.take(400))
        val rest = notes.filterNot { it.id == n.id }
        notes = order(if (belongs(short, scope)) rest + short else rest)
        keep(scope, notes)
    }

    /** a change that is not typing: shown at once, then saved */
    fun change(n: Note, patch: JSONObject, local: (Note) -> Note, then: (Note) -> Unit = {}) {
        val api = api ?: return
        place(local(n))
        open?.takeIf { it.id == n.id }?.let { o -> o.note?.let { o.note = local(it) } }
        viewModelScope.launch {
            try {
                val saved = api.update(n.id, patch)
                place(saved)
                open?.takeIf { it.id == n.id }?.let { o -> o.note?.let { o.note = saved.copy(title = it.title, text = it.text) } }
                then(saved)
            } catch (e: Exception) { say(e.message ?: "Could not save that"); refresh() }
        }
    }

    fun toggleDone(n: Note) {
        if (n.archived) return change(n, JSONObject().put("archived", false), { it.copy(archived = false) })
        if (n.id in finishing) return
        finishing = finishing + n.id
        viewModelScope.launch {
            delay(480)
            finishing = finishing - n.id
            change(n, JSONObject().put("archived", true), { it.copy(archived = true) })
            say("Archived “${n.name}”") { change(n.copy(archived = true), JSONObject().put("archived", false).put("onList", n.onList), { it.copy(archived = false, onList = n.onList) }) }
        }
    }

    fun pin(n: Note) = change(n, JSONObject().put("pinned", !n.pinned), { it.copy(pinned = !n.pinned) })
    fun setTags(n: Note, tags: List<String>, send: Boolean = false) =
        change(n, JSONObject().put("tags", JSONArray(tags)).apply { if (send && tags.isNotEmpty()) put("onList", false) }, { it.copy(tags = tags, onList = if (send && tags.isNotEmpty()) false else it.onList) }) { refresh() }
    fun toTasks(n: Note) = change(n, JSONObject().put("onList", true), { it.copy(onList = true) })
    fun setDue(n: Note, iso: String?) = change(n, JSONObject().put("dueDate", iso ?: JSONObject.NULL), { it.copy(dueDate = iso) })
    fun setProgress(n: Note, v: Double) = change(n, JSONObject().put("percentDone", v), { it.copy(percentDone = v) })
    fun bin(n: Note) {
        if (open?.id == n.id) close()
        change(n, JSONObject().put("trashed", true), { it.copy(trashed = true) })
        say("Moved “${n.name}” to the bin") { change(n.copy(trashed = true), JSONObject().put("trashed", false), { it.copy(trashed = false) }) }
    }

    /** the box at the bottom: on the list, with a date for a title when what was typed is too long for one */
    fun add(typed: String) {
        val api = api ?: return
        val t = typed.trim()
        if (t.isEmpty()) return
        val over = titleOverflow(t, "", dateTitle())
        val shown = Note(id = UUID.randomUUID().toString(), title = over?.first ?: t, text = over?.second ?: "", autoTitle = over != null, position = (notes.minOfOrNull { it.position } ?: 0.0) - 1)
        if (scope == Scope.ARCHIVE || scope == Scope.DUE) show(Scope.TASKS)
        place(shown)
        viewModelScope.launch {
            try {
                place(api.create(JSONObject().put("id", shown.id).put("title", shown.title).put("text", shown.text).put("autoTitle", shown.autoTitle).put("onList", true)))
            } catch (e: Exception) { notes = notes.filterNot { it.id == shown.id }; say(e.message ?: "Could not add that: $t") }
        }
    }

    // ---- the open note ----
    fun openNote(id: String) {
        val api = api ?: return
        val o = Open(id)
        o.note = notes.firstOrNull { it.id == id }
        open = o
        viewModelScope.launch {
            try {
                val full = api.note(id)
                o.note = full
                o.saver = Saver(viewModelScope, full.updatedAt, { patch, base -> api.update(id, patch, base) }, { status, saved, theirs ->
                    o.status = status; o.theirs = theirs
                    if (saved != null) {
                        // after "use theirs" the text on screen changes too; after a save only what the server decided does
                        if (theirs == null && o.saver?.dirty == false) o.note = saved
                        place(saved)
                    }
                })
            } catch (e: Exception) { say(e.message ?: "Could not open that"); if (open === o) open = null }
        }
    }

    fun typed(field: String, value: String) {
        val o = open ?: return
        val n = o.note ?: return
        val saver = o.saver ?: return
        if (field == "title") {
            val over = titleOverflow(value, n.text, dateTitle())
            if (over != null) {
                o.note = n.copy(title = over.first, text = over.second, autoTitle = true)
                saver.typed("title", over.first); saver.typed("text", over.second); saver.typed("autoTitle", true)
                return
            }
            o.note = n.copy(title = value, autoTitle = false)
        } else o.note = n.copy(text = value)
        saver.typed(field, value)
    }

    fun keepMine() { open?.saver?.let { viewModelScope.launch { it.keepMine() } } }
    fun useTheirs() { open?.saver?.useTheirs() }
    /** save what is waiting (leaving the note, leaving the app) */
    fun flush() { open?.saver?.let { viewModelScope.launch { it.flush() } } }
    fun close() { flush(); open = null }

    fun say(text: String, undo: (() -> Unit)? = null) {
        val m = Note2(System.nanoTime(), text, undo)
        message = m
        messageJob?.cancel()
        messageJob = viewModelScope.launch { delay(if (undo != null) 6000 else 3500); if (message === m) message = null }
    }
    fun dismiss() { message = null }
    fun zone(): ZoneId = ZoneId.systemDefault()
}
