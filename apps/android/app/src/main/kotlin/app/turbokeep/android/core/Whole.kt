// Whole notes kept on the phone. A list only carries the start of a long text; this has the rest, fetched ahead, so that a note opens without waiting.
package app.turbokeep.android.core

import org.json.JSONObject
import java.io.File

/** the server cuts the texts of a list here */
const val EXCERPT = 400
/** is this copy, from a list, possibly missing the end of its text? */
val Note.cut get() = text.length >= EXCERPT

class Whole(private val dir: () -> File, private val most: Int = 300) {
    private val seen = HashMap<String, Note>()
    private fun file(id: String) = File(dir(), id.filter { it.isLetterOrDigit() || it == '-' } + ".json")

    /** The whole of a note from a list, when it is here and still the same text. Only a change of the text moves `updatedAt`, so the same stamp is the same text. */
    @Synchronized fun of(n: Note): Note? {
        if (!n.cut) return n
        val w = seen[n.id] ?: runCatching { Note.read(JSONObject(file(n.id).readText())) }.getOrNull()?.also { seen[n.id] = it } ?: return null
        return if (w.updatedAt == n.updatedAt) n.copy(text = w.text) else null
    }

    /** Keeps a note that came whole from the server. */
    @Synchronized fun keep(n: Note) {
        if (!n.cut) return
        seen[n.id] = n
        runCatching {
            val d = dir(); d.mkdirs(); file(n.id).writeText(n.json().toString())
            val all = d.listFiles().orEmpty()
            if (all.size > most) for (f in all.sortedBy { it.lastModified() }.take(all.size - most)) f.delete()
        }
    }

    @Synchronized fun forget() { seen.clear(); dir().deleteRecursively() }
}
