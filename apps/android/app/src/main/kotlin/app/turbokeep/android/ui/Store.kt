// The app's state and everything that can be done with it. Screens read it and call it; nothing is drawn here.
package app.turbokeep.android.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.turbokeep.android.ServerPrefs
import turbonzl.kit.*
import app.turbokeep.android.TasksWidgetProvider
import app.turbokeep.android.WidgetRefresh
import app.turbokeep.android.WidgetTheme
import app.turbokeep.android.core.*
import app.turbokeep.android.update.AppUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** A line at the bottom, with something to undo when it can be. */
class Notice(val message: String, val undo: (() -> Unit)? = null)

/** The open note: what the editor shows. `note` follows what is typed. */
class Open(val id: String, val pickTags: Boolean = false, val focus: Boolean = false) {
    var note by mutableStateOf<Note?>(null)
    var status by mutableStateOf(Save.SAVED)
    var theirs by mutableStateOf<Note?>(null)
    var saver by mutableStateOf<Saver?>(null)
}

fun dateTitle(at: LocalDateTime = LocalDateTime.now()): String = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy 'at' HH:mm", Locale.ENGLISH).format(at)

/** a phone's add box: longer than this and it becomes an item with its editor open */
const val LONG_ADD = 80

class Store(private val app: Application) : AndroidViewModel(app) {
    val prefs = ServerPrefs(app)
    val palettes = readPalettes(app.assets.open("palettes.json").bufferedReader().use { it.readText() })
    private var api: Api? = if (prefs.signedIn) Api(prefs.serverUrl, prefs.token, prefs.cfId, prefs.cfSecret) else null

    var connected by mutableStateOf(api != null); private set
    var busy by mutableStateOf(false); private set
    /** why connecting did not work, until it is put away */
    var failure by mutableStateOf<Failure?>(null); private set
    /** the first screen shows that it worked before the list opens (`enter`) */
    var joined by mutableStateOf(false); private set
    /** this phone had a connection and the server ended it */
    var turnedOut by mutableStateOf(false); private set
    private var again: () -> Unit = {}
    /** a pairing code that came in as a link, waiting for a yes */
    var pairing by mutableStateOf<Pairing?>(null)

    var style by mutableStateOf(prefs.style.ifEmpty { firstStyle() }); private set
    // "system" (before 2026.12.8) was purple in the phone's light or dark, whatever colour you had
    var follow by mutableStateOf(prefs.follow || prefs.palette == "system" || (prefs.palette.isEmpty() && firstPalette() == "system")); private set
    var palette by mutableStateOf(prefs.palette.ifEmpty { firstPalette() }.let { if (it == "system") "purple" else it }); private set
    var pages by mutableStateOf(readPages()); private set
    var tasksInTags by mutableStateOf(runCatching { TasksInTags.valueOf(prefs.tasksInTags) }.getOrDefault(TasksInTags.NEVER)); private set
    var swipeRight by mutableStateOf(runCatching { Swipe.valueOf(prefs.swipeRight) }.getOrDefault(Swipe.ARCHIVE)); private set
    var swipeLeft by mutableStateOf(runCatching { Swipe.valueOf(prefs.swipeLeft) }.getOrDefault(Swipe.BIN)); private set
    var monoNotes by mutableStateOf(prefs.monoNotes); private set
    private var sorts by mutableStateOf(runCatching { JSONObject(prefs.sorts).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrDefault(emptyMap()))

    var page by mutableStateOf(Page.HOME); private set
    var settingsTab by mutableStateOf(0)
    /** each page keeps its own scope, tag and search */
    private val filters = mutableStateMapOf<Page, Filter>()
    fun filter(p: Page) = filters[p] ?: Filter(p, if (p == Page.BIN) Scope.ALL else Scope.TASKS)
    val filter get() = filter(page)

    private val lists = mutableStateMapOf<String, List<Note>>()
    private val loaded = mutableStateMapOf<String, Boolean>()
    /** a list while something is being dragged through it: the ids in the order on screen */
    private var dragged by mutableStateOf<List<String>?>(null)
    var tags by mutableStateOf(cachedTags()); private set
    var archivedTags by mutableStateOf<List<Tag>>(emptyList()); private set
    /** how many results a search has on the other pages */
    var elsewhere by mutableStateOf<Map<Page, Int>>(emptyMap()); private set
    var error by mutableStateOf<String?>(null); private set
    var loading by mutableStateOf(false); private set
    var open by mutableStateOf<Open?>(null); private set
    var notice by mutableStateOf<Notice?>(null); private set
    /** ticked off, still on screen while the tick plays */
    var finishing by mutableStateOf<Set<String>>(emptySet()); private set
    /** what is typed in the add box; going up asks the box to take the keyboard */
    var draft by mutableStateOf("")
    var askFocus by mutableStateOf(0); private set
    /** which of those the box has answered: it may only come on screen after it was asked (New, from Settings) */
    var gaveFocus = 0
    val emoji = mutableStateMapOf<String, ImageBitmap>()
    var update by mutableStateOf(AppUpdater.state); private set

    private var noticeJob: Job? = null
    private var widgetJob: Job? = null
    private var listJob: Job? = null
    private var wholeJob: Job? = null
    private val whole = Whole({ File(app.filesDir, "whole") })

    init {
        AppUpdater.listener = { s -> viewModelScope.launch { update = s } }
        refresh()
    }
    override fun onCleared() { AppUpdater.listener = null }

    private fun go(whatFailed: String? = null, block: suspend (Api) -> Unit) {
        val a = api ?: return
        viewModelScope.launch {
            try { block(a) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (e is ApiError && e.status == 401) signedOut() else say(e.message ?: whatFailed ?: "That did not work")
            }
        }
    }

    // ---- the look ----
    // the app before this one was a web page that told the widgets what it was wearing: start in the same clothes
    private fun firstStyle() = runCatching { JSONObject(prefs.appLook).getString("ui") }.getOrNull()?.takeIf { id -> LOOKS.any { it.id == id } } ?: LOOKS.first().id
    private fun firstPalette(): String {
        val was = WidgetTheme.parseAppLook(prefs.appLook)?.palette ?: return "system"
        return palettes.firstOrNull { it.accent.hex() == "#%06x".format(was.accent and 0xFFFFFF) && it.bg.hex() == "#%06x".format(was.bg and 0xFFFFFF) }?.id?.takeIf { it != "purple" && it != "purple-light" } ?: "system"
    }
    fun chooseStyle(id: String) { style = id; prefs.style = id }
    fun choosePalette(id: String) { palette = id; prefs.palette = id }
    fun chooseFollow(on: Boolean) { follow = on; prefs.follow = on; prefs.palette = palette }
    /** the nearest style the widgets know (WidgetThemes) */
    private val WIDGET_STYLE = mapOf("groove" to "zune", "jam" to "spotify")
    /** widgets set to "Match the app" wear what the app wears */
    fun wear(p: Palette, look: Look) {
        val json = JSONObject().put("ui", WIDGET_STYLE[look.id] ?: look.id).put("bg", p.bg.hex()).put("surface", p.surface.hex()).put("line", p.line.hex()).put("fg", p.fg.hex()).put("muted", p.muted.hex()).put("accent", p.accent.hex()).put("bad", p.bad.hex()).toString()
        if (prefs.style.isEmpty()) { prefs.style = style; prefs.palette = palette; prefs.follow = follow }
        if (json != prefs.appLook) { prefs.appLook = json; WidgetRefresh.redrawAll(app) }
    }
    fun chooseSwipe(right: Boolean, s: Swipe) { if (right) { swipeRight = s; prefs.swipeRight = s.name } else { swipeLeft = s; prefs.swipeLeft = s.name } }
    fun chooseMono(on: Boolean) { monoNotes = on; prefs.monoNotes = on }
    fun chooseTasksInTags(t: TasksInTags) { tasksInTags = t; prefs.tasksInTags = t.name; refresh() }
    private fun readPages(): List<Page> { val saved = prefs.pages.split(',').mapNotNull { n -> Page.entries.firstOrNull { it.name == n } }.distinct(); return saved + (Page.entries - saved.toSet()) }
    fun movePage(p: Page, by: Int) {
        val i = pages.indexOf(p); val j = (i + by).coerceIn(pages.indices)
        pages = pages.toMutableList().apply { add(j, removeAt(i)) }
        prefs.pages = pages.joinToString(",") { it.name }
    }

    // ---- connecting ----
    fun askToPair(code: String) { readPairCode(code)?.let { pairing = it } ?: run { if (connected) say("That is not a TurboKeep pairing code") else badCode(code) } }
    /** what the camera read: whoever scans a code in the app itself has already said yes to it */
    fun scanned(text: String) { readPairCode(text)?.let(::pair) ?: badCode(text) }
    private fun badCode(text: String) { failure = Failure(codeProblem(text) ?: "This isn't a TurboKeep code.", Fix.SCAN) }
    fun startAgain() { failure = null }
    fun tryAgain() { failure = null; again() }
    fun pair(p: Pairing) { pairing = null; connect(true, { Api(p.url, p.token, p.cfId, p.cfSecret) }) { it.check() } }
    fun signIn(url: String, user: String, password: String, cfId: String, cfSecret: String) {
        val address = url.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        connect(false, { Api(address, "", cfId.trim(), cfSecret.trim()) }) { it.check(); it.login(user.trim(), password) }
    }
    private fun connect(code: Boolean, make: () -> Api, check: suspend (Api) -> Unit) {
        if (busy || joined) return
        busy = true; failure = null; again = { connect(code, make, check) }
        val next = make()
        viewModelScope.launch {
            try {
                check(next)
                val same = next.url == prefs.serverUrl
                prefs.serverUrl = next.url; prefs.token = next.token; prefs.cfId = next.cfId; prefs.cfSecret = next.cfSecret
                if (!same) forgetLists()
                api = next; again = {}; turnedOut = false
                if (connected) say("Connected") else joined = true
                refresh(); TasksWidgetProvider.refreshAll(app)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (connected) say(e.message ?: "Could not connect") else failure = failureOf(e, code) } finally { busy = false }
        }
    }
    /** From the first screen to the list, in the look it showed last when nobody has chosen one yet. */
    fun enter(shown: String) {
        if (prefs.style.isEmpty()) { chooseStyle(shown); prefs.palette = palette; prefs.follow = follow }
        connected = true; joined = false
    }
    /** Settings > This app > Test connection */
    fun test(done: (String) -> Unit) {
        val a = api ?: return
        viewModelScope.launch { done(try { "Connected as ${a.me().username}. Server ${a.check()}." } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "Could not connect" }) }
    }

    /** the server no longer knows this phone's token: the address and the service token stay, only the sign-in is asked for again */
    private fun signedOut() { if (!connected) return; prefs.token = ""; api = null; connected = false; open = null; failure = null; turnedOut = true }
    fun signOut() {
        val a = api
        viewModelScope.launch { runCatching { a?.logout() } }
        prefs.token = ""; api = null; connected = false; open = null; failure = null; turnedOut = false; page = Page.HOME
        forgetLists(); TasksWidgetProvider.refreshAll(app)
    }
    private fun forgetLists() { lists.clear(); loaded.clear(); filters.clear(); tags = emptyList(); archivedTags = emptyList(); emoji.clear(); dir.deleteRecursively(); wholeJob?.cancel(); whole.forget() }

    // ---- lists ----
    private val dir get() = File(app.filesDir, "lists")
    private fun file(key: String) = File(dir, key.hashCode().toUInt().toString(16) + ".json")
    private fun key(f: Filter) = f.query(tasksInTags.on(f.page)).toSortedMap().toString()
    private fun cachedTags(): List<Tag> = runCatching { JSONArray(file("tags").readText()).let { a -> List(a.length()) { a.getJSONObject(it).run { Tag(getString("t"), getString("e"), getString("c"), getInt("n"), getBoolean("k"), getBoolean("r")) } } } }.getOrDefault(emptyList())
    private fun write(name: String, text: () -> String) { viewModelScope.launch(Dispatchers.IO) { runCatching { dir.mkdirs(); file(name).writeText(text()) } } }

    /** the list for a filter as last seen (kept on the phone, so it is there before the server answers) */
    private fun raw(f: Filter): List<Note> {
        val k = key(f)
        return lists[k] ?: (if (f.q.isEmpty()) runCatching { Note.readList(JSONArray(file(k).readText())) }.getOrNull() else null).orEmpty()
    }
    private fun keep(f: Filter, list: List<Note>) { val k = key(f); lists[k] = list; if (f.q.isEmpty()) write(k) { JSONArray(list.map { it.json() }).toString() } }

    fun sort(f: Filter) = Sort.entries.firstOrNull { it.key == sorts[f.sortKey] } ?: Sort.MANUAL
    fun chooseSort(f: Filter, s: Sort) { sorts = sorts + (f.sortKey to s.key); prefs.sorts = JSONObject(sorts).toString() }

    private val shown by derivedStateOf {
        val f = filter
        val list = f.order(raw(f).filter { f.matches(it, tasksInTags.on(f.page)) }, sort(f))
        dragged?.let { ids -> val at = ids.withIndex().associate { it.value to it.index }; list.sortedBy { at[it.id] ?: Int.MAX_VALUE } } ?: list
    }
    /** what the page on screen lists */
    val notes: List<Note> get() = shown
    val known: Boolean get() = loaded[key(filter)] == true

    fun visit(p: Page) { if (p == page) { if (open != null) close(); return }; close(); page = p; if (p != Page.SETTINGS) refresh() }
    fun show(f: Filter) { filters[f.page] = f; if (f.page != page) page = f.page; dragged = null; refresh() }
    fun search(q: String) = show(filter(if (page == Page.SETTINGS) Page.HOME else page).copy(q = q.trim()))

    fun refresh() {
        val a = api ?: return
        if (page == Page.SETTINGS) return
        val f = filter
        listJob?.cancel()
        listJob = viewModelScope.launch {
            loading = true
            try {
                keep(f, a.notes(f.query(tasksInTags.on(f.page)))); loaded[key(f)] = true; error = null
                fetchAhead(a, raw(f))
                refreshTags(a)
                elsewhere = if (f.q.isEmpty()) emptyMap() else listOf(Page.HOME, Page.ARCHIVE, Page.BIN).filter { it != f.page }.associateWith { a.notes(Filter(it, Scope.ALL, q = f.q).query(true)).size }.filterValues { it > 0 }
            } catch (e: CancellationException) { throw e } catch (e: ApiError) { if (e.status == 401) signedOut() else error = e.message } catch (e: Exception) { error = e.message ?: "Could not load" } finally { loading = false }
        }
    }
    /** the rest of the long notes of a list, a few at a time behind the scenes: they are here before you open one */
    private fun fetchAhead(a: Api, list: List<Note>) {
        wholeJob?.cancel()
        wholeJob = viewModelScope.launch(Dispatchers.IO) {
            val todo = java.util.concurrent.ConcurrentLinkedQueue(list.filter { it.cut }.take(120))
            repeat(3) { launch { while (true) { val n = todo.poll() ?: break; if (whole.of(n) == null) try { whole.keep(a.note(n.id)) } catch (e: CancellationException) { throw e } catch (e: Exception) { if ((e as? ApiError)?.status != 404) break } } } }
        }
    }
    /** a finger is on a note: whatever comes next, its text will be here */
    fun warm(n: Note) {
        val a = api ?: return
        if (n.cut) viewModelScope.launch(Dispatchers.IO) { if (whole.of(n) == null) try { whole.keep(a.note(n.id)) } catch (e: CancellationException) { throw e } catch (e: Exception) { } }
    }
    /** which page last came up row by row */
    val entrance = Entrance()
    private suspend fun refreshTags(a: Api) {
        tags = a.tags(withTasks = tasksInTags.on(Page.HOME))
        write("tags") { JSONArray(tags.map { JSONObject().put("t", it.title).put("e", it.emoji).put("c", it.color).put("n", it.count).put("k", it.keepTasks).put("r", it.retired) }).toString() }
        if (page == Page.ARCHIVE) archivedTags = a.tags(archived = true, withTasks = tasksInTags.on(Page.ARCHIVE))
    }

    /** puts a changed note into every list that has it, and into the one on screen when it belongs there */
    private fun place(n: Note) {
        val short = n.copy(text = n.text.take(400))
        val f = filter
        if (page != Page.SETTINGS) { val now = raw(f); keep(f, if (now.any { it.id == n.id }) now.map { if (it.id == n.id) short else it } else if (f.matches(short, tasksInTags.on(f.page))) listOf(short) + now else now) }
        for ((k, list) in lists.toMap()) if (list.any { it.id == n.id }) lists[k] = list.map { if (it.id == n.id) short else it }
    }
    private fun drop(id: String) { for ((k, list) in lists.toMap()) if (list.any { it.id == id }) lists[k] = list.filterNot { it.id == id }; if (page != Page.SETTINGS) keep(filter, raw(filter).filterNot { it.id == id }) }

    private fun changed() { widgetJob?.cancel(); widgetJob = viewModelScope.launch { delay(800); TasksWidgetProvider.refreshAll(app) } }

    // ---- changing an item (not its text) ----
    fun change(n: Note, patch: JSONObject, local: (Note) -> Note, then: (Note) -> Unit = {}) {
        val a = api ?: return
        place(local(n))
        open?.takeIf { it.id == n.id }?.let { o -> o.note?.let { o.note = local(it) } }
        viewModelScope.launch {
            try {
                val saved = a.update(n.id, patch)
                withContext(Dispatchers.IO) { whole.keep(saved) }
                place(saved)
                open?.takeIf { it.id == n.id }?.let { o -> o.note?.let { o.note = saved.copy(title = it.title, text = it.text, noteType = it.noteType, autoTitle = it.autoTitle) } }
                if (patch.has("tags") || patch.has("archived") || patch.has("trashed") || patch.has("onList")) refreshTags(a)
                changed(); then(saved)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e is ApiError && e.status == 401) signedOut() else { say(e.message ?: "Could not save that"); place(n); refresh() } }
        }
    }

    fun toggleDone(n: Note) {
        if (n.archived) return change(n, JSONObject().put("archived", false), { it.copy(archived = false) })
        if (n.id in finishing) return
        finishing = finishing + n.id
        viewModelScope.launch {
            delay(460)
            if (open?.id == n.id) close()
            change(n, JSONObject().put("archived", true), { it.copy(archived = true) })
            finishing = finishing - n.id
            // a task that was sent to its tags by this comes back as a task
            say("Archived “${n.name}”") { change(n.copy(archived = true), JSONObject().put("archived", false).put("onList", n.onList), { it.copy(archived = false, onList = n.onList) }) }
        }
    }
    fun pin(n: Note) = change(n, JSONObject().put("pinned", !n.pinned), { it.copy(pinned = !n.pinned) })
    fun setTags(n: Note, tags: List<String>, send: Boolean = false) {
        val off = send && tags.isNotEmpty()
        change(n, JSONObject().put("tags", JSONArray(tags)).apply { if (off) put("onList", false) }, { it.copy(tags = tags, onList = if (off) false else it.onList) })
        if (off) say("Sent to ${tags.joinToString(", ") { it.substringAfterLast('.') }}") { change(n.copy(tags = tags, onList = false), JSONObject().put("onList", true), { it.copy(onList = true) }) }
    }
    fun toTasks(n: Note) { change(n, JSONObject().put("onList", true), { it.copy(onList = true) }); say("Sent “${n.name}” to your tasks") { change(n.copy(onList = true), JSONObject().put("onList", false), { it.copy(onList = false) }) } }
    fun setDue(n: Note, iso: String?) = change(n, JSONObject().put("dueDate", iso ?: JSONObject.NULL), { it.copy(dueDate = iso) })
    fun setProgress(n: Note, v: Double) = change(n, JSONObject().put("percentDone", v), { it.copy(percentDone = v) })
    fun bin(n: Note) {
        if (open?.id == n.id) close()
        change(n, JSONObject().put("trashed", true), { it.copy(trashed = true) })
        say("Moved “${n.name}” to the bin") { change(n.copy(trashed = true), JSONObject().put("trashed", false), { it.copy(trashed = false) }) }
    }
    fun restore(n: Note) = change(n, JSONObject().put("trashed", false), { it.copy(trashed = false) })
    fun deleteForever(n: Note) = go("Could not delete that") { a -> if (open?.id == n.id) open = null; a.delete(n.id); drop(n.id); refreshTags(a) }
    fun emptyBin() = go("Could not empty the bin") { a -> a.emptyBin(); keep(filter(Page.BIN), emptyList()); refresh() }

    // ---- your own order ----
    fun shift(id: String, past: String) {
        val ids = (dragged ?: notes.map { it.id }).toMutableList()
        val to = ids.indexOf(past)
        if (to < 0 || !ids.remove(id)) return
        ids.add(to, id); dragged = ids
    }
    fun drop(note: Note) {
        val ids = dragged ?: return
        val i = ids.indexOf(note.id)
        // turned round, what is above it on screen comes after it in your order
        val back = sort(filter) == Sort.MANUAL_BACK
        val at = raw(filter).associateBy { it.id }
        // pinned items have an order of their own
        fun near(k: Int) = ids.getOrNull(k)?.takeIf { at[it]?.pinned == note.pinned }
        val above = near(if (back) i + 1 else i - 1); val below = near(if (back) i - 1 else i + 1)
        val p = positionBetween(above?.let { at[it]?.position }, below?.let { at[it]?.position })
        if (p != null) place(note.copy(position = p))
        go("Could not move that") { a ->
            try { place(a.move(note.id, above, below)); if (p == null) refresh(); changed() } finally { dragged = null }
        }
        if (p != null) dragged = null
    }

    // ---- adding ----
    fun compose() { if (page != Page.HOME) visit(Page.HOME); if (open != null) close(); val f = filter(Page.HOME); if (f.q.isNotEmpty() || f.dueSoon) show(f.copy(q = "", scope = Scope.TASKS)); askFocus++ }

    private fun fields(shown: Note) = JSONObject().put("id", shown.id).put("title", shown.title).put("text", shown.text).put("autoTitle", shown.autoTitle).put("onList", shown.onList).put("tags", JSONArray(shown.tags))
    private fun fresh(typed: String, tags: List<String>, onList: Boolean): Note {
        val over = titleOverflow(typed, "", dateTitle())
        val now = java.time.Instant.now().toString()
        return Note(id = UUID.randomUUID().toString(), title = over?.first ?: typed, text = over?.second ?: "", autoTitle = over != null, onList = onList, tags = tags, position = (raw(filter).minOfOrNull { it.position } ?: 0.0) - 1, createdAt = now, updatedAt = now)
    }
    /** adds what is in the box: to the list, or under the tag on screen, or to the tags given */
    fun add(sendTo: List<String> = emptyList()) {
        val a = api ?: return
        val typed = draft.trim()
        if (typed.isEmpty()) return
        draft = ""
        val tag = filter.tag
        val shown = fresh(typed, (listOf(tag) + sendTo).filter { it.isNotEmpty() }.distinct(), tag.isEmpty() && sendTo.isEmpty())
        place(shown)
        viewModelScope.launch {
            try { place(a.create(fields(shown))); refreshTags(a); changed(); if (sendTo.isNotEmpty()) say("Sent to ${sendTo.joinToString(", ")}") }
            // what was typed goes back into the box: nothing is lost
            catch (e: CancellationException) { throw e } catch (e: Exception) { drop(shown.id); if (draft.isEmpty()) draft = typed; say(e.message ?: "Could not add that") }
        }
    }
    /** puts away what was typed without adding it */
    fun discard() { val was = draft; draft = ""; if (was.isNotBlank()) say("Not added") { draft = was; askFocus++ } }
    private var growing = false
    /** the add box's text; a long one becomes an item with its editor open, and what is typed meanwhile goes with it */
    fun typeDraft(text: String) {
        draft = text
        if (text.length <= LONG_ADD || growing) return
        val a = api ?: return
        growing = true
        val tag = filter.tag
        val shown = fresh(text, listOf(tag).filter { it.isNotEmpty() }, tag.isEmpty())
        viewModelScope.launch {
            try {
                val made = a.create(fields(shown))
                place(made); changed()
                val o = Open(made.id, focus = true).apply { note = made; saver = saverFor(this, a, made) }
                val all = draft; draft = ""; open = o
                if (all != text) if (made.autoTitle) typed("text", all) else typed("title", all)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.message ?: "Could not add that") } finally { growing = false }
        }
    }

    // ---- the open note ----
    fun openNote(id: String, pickTags: Boolean = false) {
        if (open?.id == id) return
        close()
        val a = api ?: return
        val o = Open(id, pickTags)
        val listed = notes.firstOrNull { it.id == id } ?: lists.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.id == id } }
        // the whole note is nearly always here already: open it ready to type in, and look on the server afterwards whether it has moved on
        val here = listed?.let(whole::of)
        o.note = here ?: listed
        if (here != null) o.saver = saverFor(o, a, here)
        open = o
        viewModelScope.launch {
            val from = o.saver?.base
            try {
                val full = a.note(id)
                withContext(Dispatchers.IO) { whole.keep(full) }
                if (from == null) { o.note = full; o.saver = saverFor(o, a, full) }
                else if (full.updatedAt != from && o.saver?.follow(from, full.updatedAt) == true) { o.note = full; place(full) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                val gone = e is ApiError && e.status == 404
                if (e is ApiError && e.status == 401) signedOut()
                // out of reach is no reason to close a note that is all here: what you type is sent when the server is back
                else if (gone || here == null) { say(if (gone) "That note no longer exists" else e.message ?: "Could not open that"); if (open === o) open = null }
            }
        }
    }
    private fun saverFor(o: Open, a: Api, full: Note) = Saver(viewModelScope, full.updatedAt, { patch, base -> a.update(o.id, patch, base) }, { status, saved, theirs ->
        o.status = status; o.theirs = theirs
        if (saved != null) { viewModelScope.launch(Dispatchers.IO) { whole.keep(saved) }; if (o.saver?.dirty == false) o.note = saved; place(saved); changed() }
        if (status == Save.GONE) { say("That note was deleted on another device"); drop(o.id); if (open === o) open = null }
    })

    fun typed(field: String, value: String) {
        val o = open ?: return
        val n = o.note ?: return
        val saver = o.saver ?: return
        when (field) {
            "title" -> {
                val over = titleOverflow(value, n.text, dateTitle())
                if (over != null) {
                    o.note = n.copy(title = over.first, text = over.second, autoTitle = true)
                    saver.typed("title", over.first); saver.typed("text", over.second); saver.typed("autoTitle", true)
                    return
                }
                o.note = n.copy(title = value, autoTitle = false)
            }
            "noteType" -> o.note = n.copy(noteType = value)
            else -> o.note = n.copy(text = value)
        }
        saver.typed(field, value)
    }
    fun keepMine() { open?.saver?.let { viewModelScope.launch { it.keepMine() } } }
    fun useTheirs() { open?.saver?.useTheirs() }
    /** save what is waiting (leaving the note, leaving the app) */
    fun flush() { open?.saver?.let { viewModelScope.launch { it.flush() } } }
    fun close() { flush(); open = null }

    // ---- links, files ----
    fun copyLink(n: Note) { copy("${prefs.serverUrl}/home/${n.id}"); say("Link copied. Paste it into another note to link them.") }
    fun copy(text: String) = app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("TurboKeep", text))
    private val names = mutableStateMapOf<String, String>()
    /** the name of a linked note, asked for once */
    fun nameOf(id: String): String? {
        lists.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.id == id } }?.let { return it.name }
        if (id !in names) { names[id] = "…"; api?.let { a -> viewModelScope.launch { names[id] = runCatching { a.note(id).name }.getOrDefault("missing note") } } }
        return names[id]
    }
    fun loadEmoji(id: String) { if (id !in emoji) api?.let { a -> viewModelScope.launch { runCatching { val b = a.emoji(id); withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(b, 0, b.size).asImageBitmap() } }.onSuccess { emoji[id] = it } } } }

    private suspend fun save(name: String, mime: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").ifBlank { "turbokeep" }
        val r = app.contentResolver
        val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, safe); put(MediaStore.Downloads.MIME_TYPE, mime); put(MediaStore.Downloads.IS_PENDING, 1) }
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw java.io.IOException("Could not write to Downloads")
        r.openOutputStream(uri)!!.use { it.write(bytes) }
        r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        safe
    }
    fun download(n: Note) = go("Could not save the file") { a ->
        val full = if (open?.id == n.id) open?.note ?: n else a.note(n.id)
        val md = full.noteType == "markdown"
        say("Saved to Downloads: ${save("${full.title.ifBlank { "note" }.take(80)}.${if (md) "md" else "txt"}", if (md) "text/markdown" else "text/plain", full.text.toByteArray())}")
    }
    fun export(path: String, fallback: String) = go("Could not export") { a ->
        val r = a.export(path)
        val name = save(r.name ?: fallback, "application/zip", r.bytes)
        say("Saved to Downloads: $name" + if (r.notExported > 0) ". ${r.notExported} not on your list were left out" else "")
    }
    /** reads the files and asks the server what they hold (`dry`) or brings them in */
    suspend fun import(kind: String, uris: List<Uri>, dry: Boolean): JSONObject {
        val a = api ?: throw ApiError(0, "Not connected")
        val files = withContext(Dispatchers.IO) {
            uris.map { u ->
                val name = app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "import"
                name to (app.contentResolver.openInputStream(u)?.use { it.readBytes() } ?: throw java.io.IOException("Could not read $name"))
            }
        }
        return a.import(kind, files, dry).also { if (!dry) { lists.clear(); loaded.clear(); refreshTags(a); changed() } }
    }

    // ---- settings that live on the server ----
    suspend fun <T> ask(f: suspend (Api) -> T): Result<T> { val a = api ?: return Result.failure(ApiError(0, "Not connected")); return try { Result.success(f(a)) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e is ApiError && e.status == 401) signedOut(); Result.failure(e) } }
    fun saveTag(was: String, t: Tag, done: () -> Unit) = go("Could not save the tag") { a -> a.saveTag(was, t); for (p in listOf(Page.HOME, Page.ARCHIVE)) if (filter(p).tag == was) filters[p] = filter(p).copy(tag = t.title); done(); refreshTags(a); refresh(); changed() }
    fun deleteTag(title: String, tree: Boolean, done: () -> Unit) = go("Could not delete the tag") { a -> a.deleteTag(title, tree); for (p in listOf(Page.HOME, Page.ARCHIVE)) if (filter(p).tag == title) filters[p] = filter(p).copy(tag = ""); done(); refreshTags(a); refresh(); changed() }

    /** where a widget or a link opens the app */
    fun route(path: String) {
        val u = Uri.parse(path)
        when (u.pathSegments.firstOrNull()) {
            "home" -> { page = Page.HOME; u.pathSegments.getOrNull(1)?.let { openNote(it, u.getQueryParameter("send") == "1") } }
            "settings" -> { close(); page = Page.SETTINGS; settingsTab = if (u.getQueryParameter("tab") == "app") 4 else 0 }
        }
    }

    fun say(text: String, undo: (() -> Unit)? = null) {
        val n = Notice(text, undo)
        notice = n
        noticeJob?.cancel()
        noticeJob = viewModelScope.launch { delay(if (undo != null) 7000 else 3500); if (notice === n) notice = null }
    }
    fun dismiss() { notice = null }
}
