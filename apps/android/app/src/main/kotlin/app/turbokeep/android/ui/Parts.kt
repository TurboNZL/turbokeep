@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

// The controls every screen uses, wearing whichever of the six styles is chosen.
package app.turbokeep.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import app.turbokeep.android.core.Span
import app.turbokeep.android.core.linkedNotes

/** A card in the style's shape, fill and outline. */
@Composable
fun Modifier.card(shape: RoundedCornerShape = RoundedCornerShape(LocalLook.current.card)): Modifier {
    val p = LocalPalette.current
    val l = LocalLook.current
    val line = l.cardLine(p)
    return clip(shape).background(l.cardFill(p)).then(if (l.glass) Modifier.rim(p.dark, shape) else if (line != null) Modifier.border(1.dp, line, shape) else Modifier)
}

@Composable
fun KButton(label: String, modifier: Modifier = Modifier, strong: Boolean = false, enabled: Boolean = true, bad: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val colors = ButtonDefaults.buttonColors(containerColor = if (strong) l.strong(p) else l.tonal(p), contentColor = if (bad) p.bad else if (strong) l.strongInk(p) else p.fg)
    val line = (if (strong) l.strongLine(p) else l.tonalLine(p))?.let { BorderStroke(if (l.id == "groove") 2.dp else 1.dp, if (enabled) it else it.copy(alpha = 0.3f)) }
    if (l.id == "expressive") Button(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled, colors = colors) { Text(label, maxLines = 1) }
    else {
        val source = remember { MutableInteractionSource() }
        Button(onClick = onClick, modifier = modifier.squeeze(source, if (l.glass) 0.93f else 0.97f), enabled = enabled, shape = RoundedCornerShape(l.control), colors = colors, border = line, interactionSource = source) { Text(label, maxLines = 1) }
    }
}

/** A choice that can be on: the scopes, the settings tabs, styles. */
@Composable
fun Chip(label: String, on: Boolean, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val source = remember { MutableInteractionSource() }
    // Expressive squares off what is on
    val r by animateFloatAsState(if (l.id == "expressive" && on) 12f else minOf(l.control, 20.dp).value, spring(dampingRatio = 0.6f, stiffness = 800f), label = "chip")
    val shape = RoundedCornerShape(r.coerceAtLeast(0f).dp) // the spring overshoots, and there is nothing squarer than square
    val fill = if (on) l.strong(p) else l.tonal(p)
    val line = if (on) l.strongLine(p) else l.tonalLine(p)
    Row(
        modifier.squeeze(source).heightIn(min = 38.dp).clip(shape).background(fill).then(if (line != null) Modifier.border(1.dp, line, shape) else Modifier).clickable(source, null, onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        leading?.invoke()
        Text(label, color = if (on) l.strongInk(p) else p.fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** The checkbox: fills and pops when ticked. */
@Composable
fun Tick(done: Boolean, name: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val grow by animateFloatAsState(if (done) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "tick")
    val shape = RoundedCornerShape(l.tick)
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(100.dp)).clickable(onClick = onClick).semantics { contentDescription = (if (done) "Unarchive: " else "Archive: ") + name }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(22.dp).border(2.dp, if (done) l.tickInk(p).takeIf { l.id == "wired" } ?: l.tickFill(p) else p.muted, shape))
        Box(Modifier.size(22.dp).graphicsLayer { scaleX = grow; scaleY = grow; alpha = grow.coerceIn(0f, 1f) }.clip(shape).background(l.tickFill(p)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, tint = l.tickInk(p), modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
fun KField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, single: Boolean = true, hide: VisualTransformation = VisualTransformation.None, keys: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, style: TextStyle = LocalTextStyle.current, enabled: Boolean = true) {
    val p = LocalPalette.current
    val l = LocalLook.current
    TextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = single, visualTransformation = hide, keyboardOptions = keys, keyboardActions = actions, textStyle = style, enabled = enabled,
        shape = RoundedCornerShape(minOf(l.card, 16.dp)),
        colors = TextFieldDefaults.colors(focusedContainerColor = p.raised.copy(alpha = 0.7f), unfocusedContainerColor = p.raised.copy(alpha = 0.7f), disabledContainerColor = p.raised.copy(alpha = 0.4f),
            focusedIndicatorColor = if (l.tab == Tab.UNDERLINE) p.accent else Color.Transparent, unfocusedIndicatorColor = if (l.tab == Tab.UNDERLINE) p.muted else Color.Transparent, disabledIndicatorColor = Color.Transparent))
}

/** a text box with nothing round it */
@Composable
fun bareField() = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent)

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

/** One settings topic. */
@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().card().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = if (LocalLook.current.id in setOf("wired", "groove")) LocalPalette.current.accent else LocalPalette.current.fg)
        content()
    }
}
@Composable
fun Small(text: String, color: Color = LocalPalette.current.muted) = Text(text, style = MaterialTheme.typography.bodySmall, color = color)

@Composable
fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(on, set)
    }
}

/** A question before something that cannot be undone. */
@Composable
fun Confirm(text: String, yes: String, onDismiss: () -> Unit, onYes: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, text = { Text(text) }, confirmButton = { KButton(yes, bad = true) { onDismiss(); onYes() } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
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
