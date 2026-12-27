package app.turbokeep.android.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun aBadCodeSaysWhatIsWrongWithIt() {
        val code = "KEEP1-" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"u":"http://10.0.0.2:47901","t":"tk_a"}""".toByteArray())
        assertNull(codeProblem(code))
        assertNull(codeProblem("turbokeep://pair?code=$code"))
        assertEquals("Part of this code is missing. Copy all of it.", codeProblem(code.dropLast(9)))
        assertEquals("This isn't a TurboKeep code. They start with KEEP1.", codeProblem("https://example.com"))
    }

    @Test fun aFailureIsSaidInPlainWords() {
        for (code in listOf(true, false)) for (status in listOf(0, 401, 403, 429, 500, 502)) {
            val f = failureOf(ApiError(status, "Cloudflare Access: the service token is wrong"), code)
            for (hard in listOf("token", "server", "cloudflare", "address")) assertFalse("$status: ${f.why}", hard in f.why.lowercase())
            assertEquals("Cloudflare Access: the service token is wrong", f.detail)
        }
        assertEquals(Fix.SCAN, failureOf(ApiError(401, "no"), code = true).fix)
        assertEquals(Fix.START, failureOf(ApiError(401, "no"), code = false).fix)
        assertEquals(Fix.AGAIN, failureOf(ApiError(0, "no"), code = true).fix)
    }

    @Test fun aQrCodeHoldsTheSameCode() {
        val code = "KEEP1-" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"u":"http://10.0.0.2:47901","t":"tk_a"}""".toByteArray())
        assertEquals(Pairing("http://10.0.0.2:47901", "tk_a"), readPairCode("turbokeep://pair?code=$code"))
    }

    @Test fun filtersAskForWhatTheWebAsksFor() {
        assertEquals(mapOf("excerpt" to "1", "list" to "1"), Filter().query(false))
        assertEquals(mapOf("excerpt" to "1", "tag" to "work", "list" to "0"), Filter(tag = "work").query(false))
        assertEquals(mapOf("excerpt" to "1", "tag" to "work"), Filter(tag = "work").query(true))
        assertEquals(mapOf("excerpt" to "1", "view" to "archived", "q" to "milk"), Filter(Page.ARCHIVE, q = "milk").query(false))
        assertEquals(mapOf("excerpt" to "1", "view" to "trashed"), Filter(Page.BIN).query(false))
    }

    @Test fun aTagHoldsNotesSentToItAndItsSubTags() {
        val f = Filter(tag = "work")
        assertEquals(true, f.matches(Note("a", onList = false, tags = listOf("work.reports")), false))
        assertEquals(false, f.matches(Note("a", onList = true, tags = listOf("work")), false))
        assertEquals(true, f.matches(Note("a", onList = true, tags = listOf("work")), true))
        assertEquals(false, f.matches(Note("a", onList = false, tags = listOf("workshop")), false))
    }

    @Test fun theTagTreeHasParentsCountsAndColours() {
        val tags = listOf(Tag("work.reports", count = 2), Tag("home", color = "ff0000", count = 1), Tag("home.garden", count = 3), Tag("empty"))
        val tree = tagTree(tags)
        assertEquals(listOf("home" to 4, "home.garden" to 3, "work" to 2, "work.reports" to 2), tree.map { it.tag.title to it.total })
        assertEquals(listOf(false, false, true, false), tree.map { it.implied })
        assertEquals("ff0000", colorOf(tags, "home.garden"))
        assertEquals(5, tagTree(tags, all = true).size)
    }

    @Test fun markdownBlocksAndLinks() {
        val b = markdown("# Title\n\nSome **bold** and `code`,\nsame paragraph.\n- one\n  - two\n1. three\n\n> quoted\n\n---\n```\n**raw**\n```\n[ok](https://a.b/c) [no](javascript:alert(1))")
        assertEquals(listOf("Heading", "Paragraph", "Item", "Item", "Item", "Quote", "Rule", "Code", "Paragraph"), b.map { it::class.simpleName })
        assertEquals(listOf(Span("Some "), Span("bold", bold = true), Span(" and "), Span("code", code = true), Span(",\nsame paragraph.")), (b[1] as Block.Paragraph).spans)
        assertEquals(listOf(0, 1, 0), b.filterIsInstance<Block.Item>().map { it.depth })
        assertEquals("**raw**", (b[7] as Block.Code).text)
        assertEquals(listOf("https://a.b/c", null), (b[8] as Block.Paragraph).spans.filter { it.text == "ok" || it.text == "no" }.map { it.link })
        assertEquals("Buy milk", firstLine("\n- Buy **milk**", true))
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

    @Test fun `the saver follows a newer text only while nothing was typed`() = runTest {
        val bases = mutableListOf<String?>()
        val saver = Saver(this, "v1", { _, base -> bases += base; Note("a", updatedAt = "v5") }, { _, _, _ -> }, { testScheduler.currentTime })
        assertEquals(true, saver.follow("v1", "v2"))
        assertEquals(false, saver.follow("v1", "v3")) // an answer from before the last one
        saver.typed("title", "x")
        assertEquals(false, saver.follow("v2", "v4"))
        advanceUntilIdle()
        assertEquals(listOf<String?>("v2"), bases)
        assertEquals("v5", saver.base)
    }

    @Test fun `whole notes are kept on the phone and only used for the same text`() {
        val dir = java.nio.file.Files.createTempDirectory("whole").toFile()
        val long = Note("a-1", text = "x".repeat(900), updatedAt = "v1"); val listed = long.copy(text = long.text.take(EXCERPT), pinned = true)
        val whole = Whole({ dir }, most = 2)
        assertEquals(null, whole.of(listed))
        whole.keep(long)
        assertEquals(900, Whole({ dir }).of(listed)?.text?.length) // from the disk, with the list's own pin
        assertEquals(true, whole.of(listed)?.pinned)
        assertEquals(null, whole.of(listed.copy(updatedAt = "v2")))
        assertEquals("short", whole.of(Note("b", text = "short"))?.text)
        for (i in 2..5) whole.keep(long.copy(id = "a-$i"))
        assertEquals(2, dir.listFiles()!!.size)
        whole.forget(); assertEquals(null, whole.of(listed))
    }

    @Test fun `every order can be turned round`() {
        val l = listOf(Note("b", "b", dueDate = "2026-02-01", updatedAt = "3"), Note("a", "a", updatedAt = "2"), Note("c", "c", dueDate = "2026-05-01", updatedAt = "1"), Note("z", "z", pinned = true, updatedAt = "0"))
        fun t(s: Sort) = Filter().order(l, s).joinToString("") { it.id }
        assertEquals(listOf("zabc", "zcba", "zbca", "zcba", "zcab"), listOf(Sort.TITLE, Sort.TITLE_BACK, Sort.DUE, Sort.DUE_LAST, Sort.STALE).map(::t))
        // your own order the other way round: what is pinned stays on top, and it can still be dragged
        val mine = listOf(Note("a", "a", position = 1.0), Note("b", "b", position = 2.0), Note("z", "z", pinned = true, position = 9.0))
        assertEquals("zab" to "zba", Filter().order(mine, Sort.MANUAL).joinToString("") { it.id } to Filter().order(mine, Sort.MANUAL_BACK).joinToString("") { it.id })
        assertEquals(true, Filter().canReorder(Sort.MANUAL_BACK))
        for (s in Sort.entries) assertEquals(true, SortBy.of(s).let { it.first == s || it.other == s })
    }
}
