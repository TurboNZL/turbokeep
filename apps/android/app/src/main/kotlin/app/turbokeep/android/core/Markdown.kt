// A small Markdown reader for notes: the same things the web client shows (apps/web/src/lib/markdown.ts), as blocks and spans a screen can draw.
package app.turbokeep.android.core

data class Span(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false, val link: String? = null)
sealed interface Block {
    data class Heading(val level: Int, val spans: List<Span>) : Block
    data class Paragraph(val spans: List<Span>) : Block
    data class Item(val depth: Int, val mark: String, val spans: List<Span>) : Block
    data class Quote(val spans: List<Span>) : Block
    /** code, and tables, which a phone shows best as they were typed */
    data class Code(val text: String) : Block
    data object Rule : Block
}

private val INLINE = Regex("`([^`]+)`|\\*\\*([^*]+)\\*\\*|(?<![\\w*])\\*([^*\\s][^*]*)\\*(?![\\w*])|(?<![\\w_])_([^_\\s][^_]*)_(?![\\w_])|\\[([^\\]]+)\\]\\(([^)\\s]+)[^)]*\\)|(https?://[^\\s<>)]+[^\\s<>).,;:!?])")

fun spans(s: String): List<Span> = buildList {
    var at = 0
    for (m in INLINE.findAll(s)) {
        if (m.range.first > at) add(Span(s.substring(at, m.range.first)))
        val g = m.groupValues
        add(when {
            g[1].isNotEmpty() -> Span(g[1], code = true)
            g[2].isNotEmpty() -> Span(g[2], bold = true)
            g[3].isNotEmpty() -> Span(g[3], italic = true)
            g[4].isNotEmpty() -> Span(g[4], italic = true)
            // only addresses a browser or a mail app opens become links
            g[5].isNotEmpty() -> Span(g[5], link = g[6].takeIf { it.matches(Regex("(https?://|mailto:).+", RegexOption.IGNORE_CASE)) })
            else -> Span(g[7], link = g[7])
        })
        at = m.range.last + 1
    }
    if (at < s.length) add(Span(s.substring(at)))
}

fun markdown(src: String): List<Block> = buildList {
    val lines = src.replace("\r\n", "\n").split('\n')
    val item = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
    val special = Regex("^\\s*(#{1,6}\\s|```|~~~|>|\\||([-*_])(\\s*\\2){2,}\\s*$)")
    var i = 0
    while (i < lines.size) {
        val l = lines[i]
        when {
            l.isBlank() -> i++
            l.trimStart().startsWith("```") || l.trimStart().startsWith("~~~") -> {
                val fence = l.trimStart().take(3)
                val end = (i + 1 until lines.size).firstOrNull { lines[it].trimStart().startsWith(fence) } ?: lines.size
                add(Block.Code(lines.subList(i + 1, end).joinToString("\n"))); i = end + 1
            }
            Regex("^\\s*#{1,6}\\s").containsMatchIn(l) -> { val t = l.trimStart(); val n = t.takeWhile { it == '#' }.length; add(Block.Heading(n, spans(t.drop(n).trim().trimEnd('#').trim()))); i++ }
            Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$").matches(l) -> { add(Block.Rule); i++ }
            l.trimStart().startsWith(">") -> { val q = lines.drop(i).takeWhile { it.trimStart().startsWith(">") }; add(Block.Quote(spans(q.joinToString("\n") { it.trimStart().drop(1).trimStart() }))); i += q.size }
            l.trimStart().startsWith("|") -> { val t = lines.drop(i).takeWhile { it.trimStart().startsWith("|") }; add(Block.Code(t.joinToString("\n") { it.trim() })); i += t.size }
            item.matches(l) -> { val (pad, mark, text) = item.find(l)!!.destructured; add(Block.Item((pad.replace("\t", "  ").length / 2).coerceAtMost(4), if (mark.first().isDigit()) mark else "•", spans(text))); i++ }
            else -> { val p = lines.drop(i).let { r -> r.take(1) + r.drop(1).takeWhile { it.isNotBlank() && !item.matches(it) && !special.containsMatchIn(it) } }; add(Block.Paragraph(spans(p.joinToString("\n") { it.trim() }))); i += p.size }
        }
    }
}

/** the first line of a note without its marks, for a preview */
fun firstLine(text: String, markdown: Boolean): String {
    val l = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return ""
    return if (!markdown) l else spans(l.replace(Regex("^(#{1,6}|>|[-*+]|\\d+[.)])\\s+"), "")).joinToString("") { it.text }
}
