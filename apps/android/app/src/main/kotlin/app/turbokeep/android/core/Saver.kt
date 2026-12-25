// Saving what is typed, as the web editor does it (components/NoteEditor.tsx): after a pause, at least every few seconds, never over a newer change.
package app.turbokeep.android.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

enum class Save(val label: String) { SAVED("Saved"), DIRTY("Typing…"), SAVING("Saving…"), OFFLINE("Offline: will retry"), CONFLICT("Changed elsewhere"), GONE("Deleted elsewhere") }

/** One open note. [send] is the server's update; [report] gets every change of state, the saved note, and on a conflict the server's note. */
class Saver(
    private val scope: CoroutineScope,
    base: String,
    private val send: suspend (patch: JSONObject, base: String?) -> Note,
    private val report: (Save, saved: Note?, theirs: Note?) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** the `updatedAt` of the text this started from */
    var base = base; private set
    private var pending: JSONObject? = null
    private var firstTyped = 0L
    private var timer: Job? = null
    private var sending = false
    private var theirs: Note? = null

    val dirty get() = pending != null

    /** The server turned out to have a newer text than [from]: go on from that one, unless something was typed or saved meanwhile. */
    fun follow(from: String, newer: String): Boolean {
        if (pending != null || sending || theirs != null || base != from) return false
        base = newer
        return true
    }

    fun typed(field: String, value: Any) {
        if (pending == null) firstTyped = now()
        pending = (pending ?: JSONObject()).put(field, value)
        if (theirs != null) return
        report(Save.DIRTY, null, null)
        later((firstTyped + 4000 - now()).coerceIn(0, 700))
    }

    private fun later(ms: Long) {
        timer?.cancel()
        timer = scope.launch { delay(ms); scope.launch { flush() } }
    }

    suspend fun flush(force: Boolean = false) {
        if (sending) return
        val patch = pending ?: return
        if (theirs != null && !force) return
        pending = null; sending = true; theirs = null
        report(Save.SAVING, null, null)
        try {
            val saved = send(patch, if (force) null else base)
            base = saved.updatedAt
            report(if (pending == null) Save.SAVED else Save.DIRTY, saved, null)
        } catch (e: ApiError) {
            // what was typed while this was on its way wins
            val newer = pending
            pending = patch.also { p -> newer?.keys()?.forEach { p.put(it, newer.get(it)) } }
            when {
                e.status == 409 && e.theirs != null -> { theirs = e.theirs; report(Save.CONFLICT, null, e.theirs) }
                e.status == 404 -> { pending = null; report(Save.GONE, null, null) }
                else -> { report(Save.OFFLINE, null, null); later(5000) }
            }
            return
        } finally {
            sending = false
        }
        if (pending != null) later(300)
    }

    /** the conflict: save mine over theirs */
    suspend fun keepMine() { val t = theirs ?: return; base = t.updatedAt; theirs = null; flush() }
    /** the conflict: drop what was typed */
    fun useTheirs() { val t = theirs ?: return; base = t.updatedAt; theirs = null; pending = null; report(Save.SAVED, t, null) }
}
