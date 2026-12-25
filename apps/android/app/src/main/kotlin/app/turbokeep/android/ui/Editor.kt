@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)

// One item, open: title, text, tags, date, progress. The title and text save by themselves (core/Saver.kt); everything else at once.
package app.turbokeep.android.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.turbokeep.android.R
import turbonzl.kit.*
import app.turbokeep.android.core.Save
import app.turbokeep.android.core.linkedNotes
import app.turbokeep.android.core.markdown
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/** A text box that keeps its own cursor while the store keeps the text. */
@Composable
private fun Typed(value: String, set: (String) -> Unit, hint: String, modifier: Modifier, enabled: Boolean, style: androidx.compose.ui.text.TextStyle, focus: FocusRequester? = null) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // the text changed from outside (a long title moved, "use theirs"): take it, and leave the cursor at its end
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    TextField(field, { val changed = it.text != field.text; field = it; if (changed) set(it.text) }, modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier), enabled = enabled, textStyle = style, colors = bareField(),
        placeholder = { Text(hint, style = style) }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
}

@Composable
fun Editor(store: Store, open: Open, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope) {
    val p = LocalPalette.current
    val behind = rememberLayerBackdrop()
    val menus = remember { Menus() }
    val layers = remember { Layers() }
    val density = LocalDensity.current
    var top by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf<Boolean?>(null) } // true: send to the tags chosen
    var dating by remember { mutableStateOf(false) }
    val more = remember { Spot() }
    var sure by remember { mutableStateOf(false) }
    val n = open.note
    val ready = open.saver != null // typing waits until the whole note is here, or a preview would be saved over it
    val md = n?.noteType == "markdown"
    var editing by remember(open.id) { mutableStateOf(false) } // a Markdown note shows its rendering until you tap it
    val title = remember { FocusRequester() }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        if (open.focus) title.requestFocus()
        // the widget's "Send to tags": an item that has tags goes straight to them, one without asks which
        if (open.pickTags) open.note?.let { if (it.tags.isEmpty()) picking = true else if (it.onList) store.setTags(it, it.tags, send = true) }
    }
    CompositionLocalProvider(LocalMenus provides menus, LocalLayers provides layers) { with(shared) {
        Box(Modifier.fillMaxSize().sharedBounds(rememberSharedContentState(open.id), visibility, boundsTransform = { _, _ -> spring(dampingRatio = 0.9f, stiffness = 900f) }, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds).background(p.bg)) {
            Box(Modifier.fillMaxSize().layerBackdrop(behind).wash()) {
                if (n == null) Loading(Modifier.align(Alignment.Center).size(40.dp))
                else Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 14.dp).padding(top = with(density) { top.toDp() } + 6.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    open.theirs?.let {
                        Section("Changed on another device") {
                            Text("This note was changed somewhere else after you opened it. Your edits are not saved yet.", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { KButton("Keep mine", strong = true) { store.keepMine() }; KButton("Use theirs") { store.useTheirs() } }
                        }
                    }
                    val can = ready && !n.trashed
                    Typed(n.title, { store.typed("title", it) }, "Title", Modifier, can, MaterialTheme.typography.headlineSmall, title)
                    val body = MaterialTheme.typography.bodyLarge.let { if (store.monoNotes) it.copy(fontFamily = FontFamily.Monospace) else it }
                    if (md && !editing && n.text.isNotBlank()) MarkdownText(remember(n.text) { markdown(n.text) }, Modifier.fillMaxWidth().heightIn(min = 140.dp).clickable(remember { MutableInteractionSource() }, null, enabled = can) { editing = true }.padding(16.dp), openNote = store::openNote)
                    else Typed(n.text, { store.typed("text", it) }, "Description, notes, anything…", Modifier.heightIn(min = 140.dp), can, body)
                    if (md && editing) KButton("Show the result") { editing = false }

                    val links = remember(n.text) { linkedNotes(n.text).filter { it != n.id } }
                    if (links.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Small("Links to")
                        for (id in links) Chip(store.nameOf(id) ?: "…", false) { store.openNote(id) }
                    }

                    if (n.trashed) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { KButton("Restore", strong = true) { store.restore(n) }; KButton("Delete forever", bad = true) { sure = true } }
                    else Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (t in n.tags) Chip("$t  ×", false) { store.setTags(n, n.tags - t) }
                            Chip("Add tags", false) { picking = false }
                        }
                        if (n.onList) {
                            Progress(n) { store.setProgress(n, it) }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { KButton(n.dueDate?.let { "Due ${dayLabel(it)}" } ?: "Set a due date") { dating = true }; KButton("Send to tags") { if (n.tags.isEmpty()) picking = true else store.setTags(n, n.tags, send = true) } }
                        } else KButton("Send to tasks") { store.toTasks(n) }
                        Toggle("Markdown", md) { on -> store.typed("noteType", if (on) "markdown" else "plain-text"); editing = !on }
                    }
                    Small("Created ${dayLabel(n.createdAt)} · ${n.text.length} characters")
                }
            }
            // Expressive and Liquid Glass: Back floats by itself, what can be done with the note is one group
            val l = LocalLook.current
            val apart = l.glass || l.expressive
            Row(Modifier.onSizeChanged { top = it.height }.statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().then(if (apart) Modifier else Modifier.bar(behind).padding(4.dp)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (apart) 10.dp else 0.dp)) {
                if (l.glass) Box(Modifier.glass(behind, 100.dp)) { IconKey(R.drawable.ic_l_arrow_left, "Back", size = 48.dp, bare = true, ink = p.fg) { store.close() } }
                else IconKey(R.drawable.ic_l_arrow_left, "Back", size = 48.dp, ink = if (l.expressive) null else p.fg) { store.close() }
                Text(open.status.label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = when (open.status) { Save.SAVED -> p.muted; Save.DIRTY, Save.SAVING -> p.warn; else -> p.bad })
                if (n != null) Row(if (l.glass) Modifier.glass(behind, 100.dp, pane = 2).padding(horizontal = 4.dp) else Modifier, horizontalArrangement = Arrangement.spacedBy(if (l.expressive) 3.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    val ends = RoundedCornerShape(24.dp, 8.dp, 8.dp, 24.dp); val inner = RoundedCornerShape(8.dp); val last = RoundedCornerShape(8.dp, 24.dp, 24.dp, 8.dp)
                    fun s(r: RoundedCornerShape) = r.takeIf { l.expressive }
                    val done = n.archived || n.id in store.finishing
                    if (!n.trashed) {
                        IconKey(if (n.pinned) R.drawable.ic_l_pin_off else R.drawable.ic_l_pin, if (n.pinned) "Unpin" else "Pin", size = 48.dp, on = n.pinned, bare = l.glass, ink = if (l.glass) (if (n.pinned) p.accent else p.fg) else null, shape = s(ends)) { store.pin(n) }
                        IconKey(R.drawable.ic_l_circle_check, if (n.archived) "Unarchive" else "Archive", size = 48.dp, on = done, bare = l.glass, ink = if (l.glass) (if (done) p.accent else p.fg) else null, shape = s(inner)) { store.toggleDone(n) }
                        IconKey(R.drawable.ic_l_trash_2, "Move to the bin", size = 48.dp, bare = l.glass, ink = if (l.glass) p.fg else null, shape = s(inner)) { store.bin(n) }
                    }
                    IconKey(R.drawable.ic_l_ellipsis, "More", Modifier.spot(more).lent("more"), size = 48.dp, bare = l.glass, ink = if (l.glass) p.fg else null, shape = s(if (n.trashed) RoundedCornerShape(24.dp) else last)) { menus.open = MenuSpec(more.rect, listOf(MenuItem("Copy link", icon = R.drawable.ic_l_link_2) { store.copyLink(n) }, MenuItem("Download", icon = R.drawable.ic_l_download) { store.download(n) }), key = "more", face = { Glyph(R.drawable.ic_l_ellipsis, null, Modifier.size(22.dp), p.fg) }) }
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(12.dp)) { NoticeBar(store, behind) }
            LayerHost(layers, behind)
            MenuHost(menus, behind)
        }
    }
    picking?.let { send -> n?.let { note -> TagPicker(store, note.tags, send, onDismiss = { picking = null }) { picking = null; store.setTags(note, it, send) } } }
    if (dating && n != null) DuePicker(n, { dating = false }) { store.setDue(n, it) }
    if (sure && n != null) Confirm("Delete “${n.name}” for good?", "Delete", { sure = false }) { store.deleteForever(n) }
    }
}
