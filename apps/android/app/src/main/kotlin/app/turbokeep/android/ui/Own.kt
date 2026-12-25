// What only TurboKeep draws: the tick of a task, the emoji of a tag, a note's Markdown, the orders of a list. Everything else is the shared kit (apps/android/kit).
package app.turbokeep.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.turbokeep.android.core.Block
import app.turbokeep.android.core.Sort
import app.turbokeep.android.core.SortBy
import app.turbokeep.android.core.Span
import app.turbokeep.android.core.linkedNotes
import app.turbokeep.android.core.up
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import com.kyant.backdrop.backdrops.LayerBackdrop
import turbonzl.kit.*

/** The checkbox: fills and pops when ticked. */
@Composable
fun Tick(done: Boolean, name: String, onClick: () -> Unit) {
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(100.dp)).clickable(onClick = onClick).semantics { contentDescription = (if (done) "Unarchive: " else "Archive: ") + name }, contentAlignment = Alignment.Center) { Mark(done) }
}

private val CUSTOM = Regex("^:([0-9a-f]{12}):$")

/** A tag's emoji: a character, or a picture imported in the browser. */
@Composable
fun Emoji(store: Store, value: String, size: TextUnit = 16.sp, box: Dp = 20.dp) {
    val id = CUSTOM.find(value)?.groupValues?.get(1)
    if (id == null) Text(value, fontSize = size, maxLines = 1)
    else {
        LaunchedEffect(id) { store.loadEmoji(id) }
        val image = store.emoji[id]
        if (image != null) Image(image, null, Modifier.size(box)) else Spacer(Modifier.size(box))
    }
}

/** Markdown as a note shows it. A link to another note of this server opens it here. */
@Composable
fun MarkdownText(blocks: List<Block>, modifier: Modifier = Modifier, size: TextUnit = 15.sp, openNote: (String) -> Unit) {
    val p = LocalPalette.current
    @Composable
    fun line(spans: List<Span>, m: Modifier = Modifier, scale: Float = 1f, weight: FontWeight? = null, color: Color = p.fg) {
        val text = buildAnnotatedString {
            for (s in spans) {
                val look = SpanStyle(fontWeight = if (s.bold) FontWeight.Bold else null, fontStyle = if (s.italic) FontStyle.Italic else null, fontFamily = if (s.code) FontFamily.Monospace else null, background = if (s.code) p.raised else Color.Unspecified)
                val link = s.link
                if (link == null) withStyle(look) { append(s.text) }
                else {
                    val styles = TextLinkStyles(SpanStyle(color = p.accent, textDecoration = TextDecoration.Underline))
                    val note = linkedNotes(link).firstOrNull()
                    withLink(if (note != null) LinkAnnotation.Clickable(note, styles) { openNote(note) } else LinkAnnotation.Url(link, styles)) { withStyle(look) { append(s.text) } }
                }
            }
        }
        Text(text, m, color = color, fontSize = size * scale, lineHeight = size * scale * 1.45f, fontWeight = weight)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for (b in blocks) when (b) {
            is Block.Heading -> line(b.spans, scale = when (b.level) { 1 -> 1.5f; 2 -> 1.3f; 3 -> 1.15f; else -> 1.05f }, weight = FontWeight.Bold)
            is Block.Paragraph -> line(b.spans)
            is Block.Item -> Row(Modifier.padding(start = (b.depth * 16).dp)) { Text(b.mark, Modifier.width(22.dp), color = p.accent, fontSize = size, lineHeight = size * 1.45f); line(b.spans) }
            is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) { Box(Modifier.width(3.dp).fillMaxHeight().background(p.accent)); line(b.spans, Modifier.padding(start = 10.dp), color = p.muted) }
            is Block.Code -> Text(b.text, Modifier.fillMaxWidth().clip(RoundedCornerShape(minOf(LocalLook.current.card, 10.dp))).background(p.raised).padding(10.dp), fontFamily = FontFamily.Monospace, fontSize = size * 0.85f)
            Block.Rule -> HorizontalDivider(color = p.line)
        }
    }
}

@Composable
fun SortControl(sort: Sort, choose: (Sort) -> Unit) {
    val by = SortBy.of(sort)
    val first = sort == by.first
    OrderPill(by.label, sort.up, SortBy.entries.map { s -> MenuItem(s.label, on = s == by) { if (s != by) choose(s.first) } }, "Change the order", "${if (first) by.firstWords else by.otherWords}: turn round") { choose(if (first) by.other else by.first) }
}

@Composable
fun NoticeBar(store: Store, behind: LayerBackdrop) { val n = store.notice; Notice(n?.message, behind, "Undo", n?.undo?.let { undo -> { store.dismiss(); undo() } }) { store.dismiss() } }
