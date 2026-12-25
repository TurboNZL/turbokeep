// What TurboKeep's data is and the rules the web client applies to it, ported from apps/web/src/lib. No Android and no screen code.
package app.turbokeep.android.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

data class Note(
    val id: String, val title: String = "", val text: String = "", val noteType: String = "plain-text",
    val pinned: Boolean = false, val archived: Boolean = false, val trashed: Boolean = false, val onList: Boolean = true,
    val dueDate: String? = null, val percentDone: Double = 0.0, val position: Double = 0.0, val tags: List<String> = emptyList(),
    val createdAt: String = "", val updatedAt: String = "", val autoTitle: Boolean = false,
) {
    /** the title you wrote: empty when there is none, or when it is only the date the app put there */
    val writtenTitle get() = if (autoTitle) "" else title.trim()
    /** a short name for menus and messages */
    val name get() = writtenTitle.lineSequence().first().ifEmpty { text.trim().lineSequence().first() }.take(80).ifEmpty { "Untitled" }

    fun json(): JSONObject = JSONObject().put("id", id).put("title", title).put("text", text).put("noteType", noteType).put("pinned", pinned)
        .put("archived", archived).put("trashed", trashed).put("onList", onList).put("dueDate", dueDate ?: JSONObject.NULL).put("percentDone", percentDone)
        .put("position", position).put("tags", JSONArray(tags)).put("createdAt", createdAt).put("updatedAt", updatedAt).put("autoTitle", autoTitle)

    companion object {
        fun read(o: JSONObject) = Note(
            id = o.getString("id"), title = o.optString("title"), text = o.optString("text"), noteType = o.optString("noteType", "plain-text"),
            pinned = o.optBoolean("pinned"), archived = o.optBoolean("archived"), trashed = o.optBoolean("trashed"), onList = o.optBoolean("onList"),
            dueDate = if (o.isNull("dueDate")) null else o.optString("dueDate"), percentDone = o.optDouble("percentDone", 0.0), position = o.optDouble("position", 0.0),
            tags = o.optJSONArray("tags").let { a -> List(a?.length() ?: 0) { a!!.getString(it) } },
            createdAt = o.optString("createdAt"), updatedAt = o.optString("updatedAt"), autoTitle = o.optBoolean("autoTitle"),
        )
        fun readList(a: JSONArray) = List(a.length()) { read(a.getJSONObject(it)) }
    }
}

data class Tag(val title: String, val emoji: String = "", val color: String = "", val count: Int = 0, val keepTasks: Boolean = false, val retired: Boolean = false)

enum class Page(val label: String) { HOME("Home"), ARCHIVE("Archive"), BIN("Bin"), SETTINGS("Settings") }
enum class Scope(val key: String, val label: String) { TASKS("list", "Tasks"), ALL("all", "All notes"), DUE("due", "Due soon") }
/** the keys are the web client's (lib/settings.ts) */
enum class Sort(val key: String) { MANUAL("manual"), MANUAL_BACK("manual-desc"), NEWEST("newest"), OLDEST("oldest"), EDITED("edited"), STALE("edited-asc"), DUE("due"), DUE_LAST("due-desc"), TITLE("title"), TITLE_BACK("title-desc") }
/** What a list can be sorted by, each both ways; `first` is the way you get when you pick it. */
enum class SortBy(val label: String, val first: Sort, val other: Sort, val firstWords: String, val otherWords: String) {
    MANUAL("My order", Sort.MANUAL, Sort.MANUAL_BACK, "Top to bottom", "Bottom to top"), ADDED("Date added", Sort.NEWEST, Sort.OLDEST, "Newest first", "Oldest first"), EDITED("Last edited", Sort.EDITED, Sort.STALE, "Latest first", "Longest ago first"),
    DUE("Due date", Sort.DUE, Sort.DUE_LAST, "Soonest first", "Latest first"), TITLE("Title", Sort.TITLE, Sort.TITLE_BACK, "A to Z", "Z to A");
    companion object { fun of(s: Sort) = entries.first { s == it.first || s == it.other } }
}
/** your own order, either way round */
val Sort.mine get() = this == Sort.MANUAL || this == Sort.MANUAL_BACK
/** is the arrow pointing up (small to large)? */
val Sort.up get() = this in setOf(Sort.MANUAL_BACK, Sort.OLDEST, Sort.STALE, Sort.DUE, Sort.TITLE)
/** What swiping an item sideways does (Settings > Items). */
enum class Swipe(val label: String) { NONE("Nothing"), ARCHIVE("Archive"), BIN("Move to the bin"), PIN("Pin"), EDIT("Edit"), TAGS("Tags"), DUE("Due date") }
/** where tasks that carry a tag also show under it (Settings > Items) */
enum class TasksInTags(val label: String) { NEVER("Nowhere (only notes sent to the tag)"), HOME("Just Home"), ARCHIVE("Just the Archive"), BOTH("Home and the Archive");
    fun on(p: Page) = this == BOTH || (this == HOME && p == Page.HOME) || (this == ARCHIVE && p == Page.ARCHIVE)
}

/** What a list shows (web: lib/views.ts). A search looks through the page it is on. */
data class Filter(val page: Page = Page.HOME, val scope: Scope = Scope.TASKS, val tag: String = "", val q: String = "") {
    /** each page and tab remembers its own order */
    val sortKey get() = (if (page == Page.ARCHIVE) "archive:" else "") + when { q.isNotEmpty() -> "search"; tag.isNotEmpty() -> "tag:$tag"; else -> scope.key }
    val dueSoon get() = page != Page.BIN && scope == Scope.DUE && tag.isEmpty() && q.isEmpty()
    fun canReorder(sort: Sort) = page != Page.BIN && sort.mine && q.isEmpty() && !dueSoon

    fun query(withTasks: Boolean): Map<String, String> = buildMap {
        put("excerpt", "1")
        when (page) { Page.ARCHIVE -> put("view", "archived"); Page.BIN -> put("view", "trashed"); else -> {} }
        if (q.isNotEmpty()) put("q", q)
        if (page == Page.BIN) return@buildMap
        if (tag.isNotEmpty()) { put("tag", tag); if (!withTasks) put("list", "0") }
        else if (q.isEmpty()) when (scope) { Scope.TASKS -> put("list", "1"); Scope.DUE -> put("due", "any"); Scope.ALL -> {} }
    }

    /** does a changed note still belong here? (the server chose the list; this keeps it right between answers) */
    fun matches(n: Note, withTasks: Boolean): Boolean {
        if (page == Page.BIN) return n.trashed
        if (n.trashed || n.archived != (page == Page.ARCHIVE)) return false
        val tagged = tag.isEmpty() || (n.hasTag(tag) && (withTasks || !n.onList))
        if (tag.isNotEmpty() || q.isNotEmpty()) return tagged
        return when (scope) { Scope.TASKS -> n.onList; Scope.DUE -> n.dueDate != null; Scope.ALL -> true }
    }

    fun order(list: List<Note>, sort: Sort): List<Note> = when {
        page == Page.BIN -> list.sortedByDescending { it.updatedAt }
        dueSoon -> dueSoon(list)
        else -> list.sortedWith(compareByDescending<Note> { it.pinned }.then(when (sort) {
            Sort.MANUAL -> manualOrder
            Sort.MANUAL_BACK -> manualOrder.reversed()
            Sort.NEWEST -> compareByDescending { it.createdAt }
            Sort.EDITED -> compareByDescending { it.updatedAt }
            Sort.OLDEST -> compareBy { it.createdAt }
            Sort.DUE -> compareBy { it.dueDate ?: "9999" }
            Sort.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title.ifEmpty { it.text } }
            Sort.STALE -> compareBy { it.updatedAt }
            Sort.DUE_LAST -> compareByDescending { it.dueDate ?: "" }
            Sort.TITLE_BACK -> compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title.ifEmpty { it.text } }
        }))
    }
}

fun Note.hasTag(tag: String) = tags.any { it == tag || it.startsWith("$tag.") }

/** Pinned first, then the hand-made position, then the latest edit: the server's "my order". */
val manualOrder: Comparator<Note> = Comparator { a, b ->
    if (a.pinned != b.pinned) if (a.pinned) -1 else 1
    else a.position.compareTo(b.position).takeIf { it != 0 } ?: b.updatedAt.compareTo(a.updatedAt)
}

/** The position a note dropped between two others gets; null when the server has to renumber. */
fun positionBetween(above: Double?, below: Double?): Double? = when {
    above != null && below != null -> if (below - above < 1e-7) null else (above + below) / 2
    above != null -> above + 1
    below != null -> below - 1
    else -> 0.0
}

/** A tag as the tag sheet shows it: `total` includes its sub-tags; `implied`: it only exists as the front of a sub-tag's name (web: lib/tagTree.ts). */
data class TreeTag(val tag: Tag, val total: Int, val implied: Boolean) {
    val depth get() = tag.title.count { it == '.' }
    val name get() = tag.title.substringAfterLast('.')
}

fun tagTree(tags: List<Tag>, looks: List<Tag> = tags, all: Boolean = false): List<TreeTag> {
    val own = tags.associateBy { it.title }
    val titles = tags.flatMap { t -> val p = t.title.split('.'); p.indices.map { p.take(it + 1).joinToString(".") } }.toSet()
    // a dot sorts before every other character, so that children follow their parent
    return titles.sortedBy { it.lowercase().replace('.', '\u0000') }.map { title ->
        val look = own[title] ?: looks.firstOrNull { it.title == title }
        TreeTag((look ?: Tag(title)).copy(title = title, count = own[title]?.count ?: 0), tags.filter { it.title == title || it.title.startsWith("$title.") }.sumOf { it.count }, title !in own)
    }.filter { all || it.total > 0 }
}

/** A tag's own colour, else its nearest parent's ("" when none). Colours are six hex digits without a #, as the server keeps them. */
fun colorOf(all: List<Tag>, title: String): String {
    val p = title.split('.')
    return p.indices.reversed().firstNotNullOfOrNull { i -> all.firstOrNull { it.title == p.take(i + 1).joinToString(".") }?.color?.ifEmpty { null } } ?: ""
}

private val NOTE_LINK = Regex("/home/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})", RegexOption.IGNORE_CASE)
/** the ids of the notes a text links to */
fun linkedNotes(text: String): List<String> = NOTE_LINK.findAll(text).map { it.groupValues[1].lowercase() }.distinct().toList()

fun day(iso: String, zone: ZoneId = ZoneId.systemDefault()): LocalDate? = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(zone).toLocalDate() }.getOrNull()

/** Overdue, then the five due next; when the fifth falls within a day, week, month or 3 months, everything else due in that frame stays too (views.ts). */
fun dueSoon(list: List<Note>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<Note> {
    val dated = list.mapNotNull { n -> n.dueDate?.let { day(it, zone) }?.let { n to it } }.sortedWith(compareBy<Pair<Note, LocalDate>> { it.first.dueDate }.thenComparing({ it.first }, manualOrder))
    val (overdue, coming) = dated.partition { it.second < today }
    if (coming.size <= 5) return (overdue + coming).map { it.first }
    val last = coming[4].second
    val end = listOf(today.plusDays(1), today.plusDays(7), today.plusMonths(1), today.plusMonths(3)).firstOrNull { last <= it } ?: last
    return (overdue + coming.filter { it.second <= end }).map { it.first }
}

const val TITLE_MAX = 150

/** A title that is too long moves into the description and the date becomes the title (title.ts). */
fun titleOverflow(title: String, text: String, dateTitle: String): Pair<String, String>? =
    if (title.length <= TITLE_MAX) null else dateTitle to if (text.isEmpty()) title else "$title\n\n$text"

fun cleanTag(t: String) = t.trim().trim('.').replace(Regex("\\s*\\.\\s*"), ".")

data class Pairing(val url: String, val token: String, val cfId: String = "", val cfSecret: String = "")

/** A `KEEP1-` code from the web app (Settings > This app > Pair a phone), or the link its QR code holds; null if it is neither. Spaces and line breaks are ignored. */
fun readPairCode(raw: String): Pairing? {
    val code = raw.filterNot { it.isWhitespace() }.removePrefix("turbokeep://pair?code=")
    if (!code.startsWith("KEEP1-")) return null
    return runCatching {
        val j = JSONObject(String(java.util.Base64.getUrlDecoder().decode(code.removePrefix("KEEP1-")), Charsets.UTF_8))
        val url = j.getString("u").trim().trimEnd('/')
        val token = j.getString("t")
        require(token.isNotEmpty() && Regex("^https?://[^\\s/]+.*", RegexOption.IGNORE_CASE).matches(url))
        Pairing(url, token, j.optString("i"), j.optString("s"))
    }.getOrNull()
}
