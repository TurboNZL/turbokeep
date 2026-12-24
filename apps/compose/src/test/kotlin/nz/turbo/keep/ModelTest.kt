package nz.turbo.keep

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ModelTest {
    @Test fun pairCodes() {
        val code = "KEEP1-" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"u":"https://keep.example.com/","t":"tk_a","i":"id","s":"sec"}""".toByteArray())
        assertEquals(Pairing("https://keep.example.com", "tk_a", "id", "sec"), readPairCode(" ${code.take(12)}\n${code.drop(12)} "))
        assertNull(readPairCode(code.replace("KEEP1-", "CUR1-")))
        assertNull(readPairCode("KEEP1-not base64"))
    }

    @Test fun dueSoonKeepsTheWholeFrameOfTheFifth() {
        val today = LocalDate.of(2026, 1, 10)
        fun n(d: Int) = Note(id = "$d", dueDate = "2026-01-${"%02d".format(d)}T12:00:00.000Z")
        val got = dueSoon(listOf(9, 11, 12, 13, 14, 15, 17, 25).map(::n), today, ZoneOffset.UTC).map { it.id }
        assertEquals(listOf("9", "11", "12", "13", "14", "15", "17"), got)
    }

    @Test fun savesAfterAPauseAndAsksOnAConflict() = runTest {
        val sent = mutableListOf<Pair<String, String?>>()
        val states = mutableListOf<Save>()
        var conflict = false
        val saver = Saver(this, "v1", { patch, base ->
            if (conflict && base != null && base != "v9") throw ApiError(409, "changed", Note("a", title = "theirs", updatedAt = "v9"))
            sent += patch.getString("title") to base
            Note("a", updatedAt = "v${sent.size + 1}")
        }, { s, _, _ -> states += s }, { testScheduler.currentTime })
        saver.typed("title", "a"); advanceTimeBy(300); saver.typed("title", "ab"); advanceUntilIdle()
        assertEquals(listOf("ab" to "v1"), sent)
        conflict = true
        saver.typed("title", "abc"); advanceUntilIdle()
        assertEquals(Save.CONFLICT, states.last())
        saver.typed("title", "abcd"); advanceUntilIdle()
        assertEquals(1, sent.size)
        launch { saver.keepMine() }; advanceUntilIdle()
        assertEquals("abcd" to "v9", sent.last())
        assertEquals(Save.SAVED, states.last())
    }
}
