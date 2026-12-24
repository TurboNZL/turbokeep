// What TurboKeep's data is and the rules the web client applies to it, ported from apps/web/src/lib. No Android and no screen code.
package nz.turbo.keep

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

data class Tag(val title: String, val emoji: String, val color: String, val count: Int)

enum class Scope(val label: String) { TASKS("Tasks"), ALL("All notes"), DUE("Due soon"), ARCHIVE("Archive") }

/** Pinned first, then the hand-made position, then the latest edit: the server's "my order". */
val manualOrder: Comparator<Note> = Comparator { a, b ->
    if (a.pinned != b.pinned) if (a.pinned) -1 else 1
    else a.position.compareTo(b.position).takeIf { it != 0 } ?: b.updatedAt.compareTo(a.updatedAt)
}

fun belongs(n: Note, scope: Scope) = !n.trashed && n.archived == (scope == Scope.ARCHIVE) && when (scope) {
    Scope.TASKS -> n.onList
    Scope.DUE -> n.dueDate != null
    else -> true
}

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

/** A `KEEP1-` code from the web app (Settings > This app > Pair a phone), or null if it is not one. Spaces and line breaks are ignored. */
fun readPairCode(raw: String): Pairing? {
    val code = raw.filterNot { it.isWhitespace() }
    if (!code.startsWith("KEEP1-")) return null
    return runCatching {
        val j = JSONObject(String(java.util.Base64.getUrlDecoder().decode(code.removePrefix("KEEP1-")), Charsets.UTF_8))
        val url = j.getString("u").trim().trimEnd('/')
        val token = j.getString("t")
        require(token.isNotEmpty() && Regex("^https?://[^\\s/]+.*", RegexOption.IGNORE_CASE).matches(url))
        Pairing(url, token, j.optString("i"), j.optString("s"))
    }.getOrNull()
}
