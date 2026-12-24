@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

// Home, the Archive and the Bin: the scopes and the tags, the list, and what can be done with an item.
package app.turbokeep.android.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.turbokeep.android.R
import app.turbokeep.android.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

fun dayLabel(iso: String, today: LocalDate = LocalDate.now()): String {
    val d = day(iso) ?: return ""
    return when (d) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "d MMM yyyy").format(d)
    }
}
private fun shortDay(iso: String) = day(iso)?.let { DateTimeFormatter.ofPattern(if (it.year == LocalDate.now().year) "d MMM" else "d MMM yyyy").format(it) } ?: ""

/** Dragging by the grip: which item is held, and how far it is from its place in the list. */
private class Drag(val list: LazyListState, val store: Store) {
    var id by mutableStateOf<String?>(null)
    var by by mutableFloatStateOf(0f)

    /** trades places with the item the held one is over */
    fun settle() {
        val held = id ?: return
        val seen = list.layoutInfo.visibleItemsInfo
        val me = seen.firstOrNull { it.key == held } ?: return
        val middle = me.offset + by + me.size / 2
        val notes = store.notes
        val mine = notes.firstOrNull { it.id == held } ?: return
        val over = seen.firstOrNull { it.key != held && middle >= it.offset && middle < it.offset + it.size } ?: return
        val other = notes.firstOrNull { it.id == over.key } ?: return
        if (other.pinned != mine.pinned) return // pinned items stay on top in every order
        // the list keeps its place by its first item: hold it still when that item is the one that moves
        if (over.index == list.firstVisibleItemIndex || me.index == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        by += me.offset - if (over.index > me.index) over.offset + over.size - me.size else over.offset
        store.shift(held, other.id)
    }
}

@Composable
fun ListPage(store: Store, page: Page, room: PaddingValues, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val f = store.filter(page)
    val notes = if (page == store.page) store.notes else emptyList()
    val sort = store.sort(f)
    val list = rememberLazyListState()
    val drag = remember { Drag(list, store) }
    var expanded by remember(page) { mutableStateOf(emptySet<String>()) }
    var menu by remember { mutableStateOf<Note?>(null) }
    var picking by remember { mutableStateOf<Pair<Note, Boolean>?>(null) } // true: send to the tags chosen
    var dating by remember { mutableStateOf<Note?>(null) }
    var tagSheet by remember { mutableStateOf(false) }
    var editTag by remember { mutableStateOf<TreeTag?>(null) }
    var emptying by remember { mutableStateOf(false) }
    val movable = f.canReorder(sort) && notes.size > 1

    LaunchedEffect(f) { list.scrollToItem(0) }
    // near the top or the bottom, the list moves along under a held item
    LaunchedEffect(drag.id) {
        while (drag.id != null) withFrameNanos {}.also {
            val info = list.layoutInfo
            val me = info.visibleItemsInfo.firstOrNull { it.key == drag.id }
            if (me != null) {
                val top = me.offset + drag.by; val end = top + me.size
                val step = if (top < info.viewportStartOffset + info.beforeContentPadding) -14f else if (end > info.viewportEndOffset - info.afterContentPadding) 14f else 0f
                if (step != 0f) { drag.by += list.scrollBy(step); drag.settle() }
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = room, verticalArrangement = Arrangement.spacedBy(l.gap)) {
        item(key = "head") {
            Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (page != Page.BIN) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in Scope.entries) if (page != Page.ARCHIVE || s != Scope.DUE) {
                        val on = f.tag.isEmpty() && f.scope == s
                        val n = if (on && s == Scope.TASKS && page == Page.HOME && f.q.isEmpty()) " ${notes.size}" else ""
                        Chip((if (page == Page.ARCHIVE && s == Scope.TASKS) "Old Tasks" else s.label) + n, on, Modifier.weight(if (s == Scope.TASKS) 1f else 1.15f)) { store.show(f.copy(scope = s, tag = "", q = "")) }
                    }
                    Chip(if (f.tag.isEmpty()) "Tags" else f.tag.substringAfterLast('.'), f.tag.isNotEmpty(), Modifier.weight(1f), onClick = { tagSheet = true })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val look = store.tags.firstOrNull { it.title == f.tag }
                    if (look != null && look.emoji.isNotEmpty()) { Emoji(store, look.emoji, 24.sp, 28.dp); Spacer(Modifier.width(8.dp)) }
                    val name = when { f.q.isNotEmpty() -> "Search"; page == Page.BIN -> "Bin"; f.tag.isNotEmpty() -> f.tag.substringAfterLast('.'); page == Page.ARCHIVE -> if (f.scope == Scope.TASKS) "Old Tasks" else "Archive"; else -> f.scope.label }
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (store.loading && !store.known) LoadingIndicator(Modifier.size(30.dp))
                    if (page == Page.BIN) { if (notes.isNotEmpty()) KButton("Empty the bin", bad = true) { emptying = true } }
                    else if (f.dueSoon) Small("Closest first") else SortMenu(sort) { store.chooseSort(f, it) }
                }
                if (f.q.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Small("Results for “${f.q}”"); TextButton(onClick = { store.search("") }) { Text("Clear") } }
                    for ((other, n) in store.elsewhere) Row(Modifier.fillMaxWidth().card().clickable { store.show(store.filter(other).copy(scope = if (other == Page.BIN) Scope.ALL else Scope.TASKS, tag = "", q = f.q)) }.padding(12.dp)) {
                        Text("$n result${if (n == 1) "" else "s"} ${if (other == Page.HOME) "on Home" else "in the ${other.label}"}. ", style = MaterialTheme.typography.bodyMedium); Text("Switch?", color = p.accent, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                store.error?.let { Text(it, color = p.bad) }
            }
        }
        itemsIndexed(notes, key = { _, n -> n.id }) { i, n ->
            val held = drag.id == n.id
            // Expressive groups a list: round at its ends, nearly square between
            val top = if (l.grouped && i > 0) 6.dp else l.card
            val end = if (l.grouped && i < notes.lastIndex) 6.dp else l.card
            with(shared) {
                ItemRow(
                    store, n, page, n.id in expanded,
                    Modifier.then(if (held) Modifier.zIndex(1f).graphicsLayer { translationY = drag.by; scaleX = 1.02f; scaleY = 1.02f } else Modifier.animateItem(placementSpec = spring(dampingRatio = 0.75f, stiffness = 380f)))
                        .sharedBounds(rememberSharedContentState(n.id), visibility, boundsTransform = { _, _ -> spring(dampingRatio = 0.8f, stiffness = 380f) }, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds),
                    RoundedCornerShape(top, top, end, end), if (movable) drag else null,
                    onExpand = { expanded = if (n.id in expanded) expanded - n.id else expanded + n.id }, onMenu = { menu = n }, onDate = { dating = n }, onTags = { send -> picking = n to send },
                )
            }
        }
        if (notes.isEmpty() && (store.known || !store.loading)) item(key = "empty") {
            Text(when { f.q.isNotEmpty() -> "Nothing matches."; page == Page.BIN -> "The bin is empty."; page == Page.ARCHIVE -> "Nothing archived here."; f.tag.isNotEmpty() -> "Nothing under this tag yet. Send a note to it."; f.scope == Scope.TASKS -> "Your list is empty. Type something below."; f.scope == Scope.DUE -> "Nothing has a date yet."; else -> "Nothing here." },
                Modifier.fillMaxWidth().padding(28.dp), color = p.muted)
        }
    }

    menu?.let { n -> ItemMenu(store, n, page, onTags = { menu = null; picking = n to true }) { menu = null } }
    picking?.let { (n, send) -> TagPicker(store, n.tags, send, onDismiss = { picking = null }) { picking = null; store.setTags(n, it, send) } }
    dating?.let { n -> DuePicker(n, { dating = null }) { store.setDue(n, it) } }
    if (tagSheet) TagSheet(store, page, onEdit = { tagSheet = false; editTag = it }) { tagSheet = false }
    editTag?.let { t -> TagEditor(store, t) { editTag = null } }
    if (emptying) Confirm("Delete ${notes.size} item${if (notes.size == 1) "" else "s"} for good?", "Delete", { emptying = false }) { store.emptyBin() }
}

@Composable
private fun SortMenu(sort: Sort, choose: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { open = true }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Text(sort.label.substringBefore(" ("), style = MaterialTheme.typography.labelLarge, color = LocalPalette.current.muted); Icon(Icons.Filled.ArrowDropDown, "Change the order", tint = LocalPalette.current.muted) }
        DropdownMenu(open, { open = false }) { for (s in Sort.entries) DropdownMenuItem({ Text(s.label, color = if (s == sort) LocalPalette.current.accent else LocalPalette.current.fg) }, { open = false; choose(s) }) }
    }
}

/**
 * One item. A tap reads it in place, the pencil edits it, the dots (or holding it) open the menu, the grip drags it. Its tags colour it: a bar down the left and
 * a soft wash.
 */
@Composable
private fun ItemRow(store: Store, n: Note, page: Page, open: Boolean, modifier: Modifier, shape: RoundedCornerShape, drag: Drag?, onExpand: () -> Unit, onMenu: () -> Unit, onDate: () -> Unit, onTags: (Boolean) -> Unit) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val leaving = n.id in store.finishing
    val done = n.archived || leaving
    val fade by animateFloatAsState(if (leaving) 0.45f else 1f, label = "fade")
    val colours = n.tags.mapNotNull { hex(colorOf(store.tags, it)) }.distinct().take(4)
    val md = n.noteType == "markdown"
    val own = n.writtenTitle
    val text = n.text.trim()
    val strike = if (done && page != Page.BIN) TextDecoration.LineThrough else null
    Column(
        modifier.fillMaxWidth().squeeze(source, 0.98f).graphicsLayer { alpha = fade }.card(shape)
            .drawBehind {
                if (colours.isEmpty()) return@drawBehind
                drawRect(Brush.linearGradient(colours.map { it.copy(alpha = 0.20f) } + Color.Transparent, Offset.Zero, Offset(size.width * 0.78f, size.height)))
                val h = size.height / colours.size
                colours.forEachIndexed { i, c -> drawRect(c, Offset(0f, i * h), Size(5.dp.toPx(), h)) }
            }
            .combinedClickable(source, LocalIndication.current, onClick = onExpand, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onMenu() })
            .animateContentSize(spring(dampingRatio = 0.8f, stiffness = 500f)),
    ) {
        Row(Modifier.padding(start = 7.dp)) {
            if (drag != null) Icon(ImageVector.vectorResource(R.drawable.ic_grip), "Move ${n.name}", tint = p.muted, modifier = Modifier.padding(top = 12.dp).size(26.dp).pointerInput(n.id) {
                // the grip takes the finger at once: holding it still must not open the item's menu
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    drag.by = 0f; drag.id = n.id; haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    try { drag(down.id) { change -> drag.by += change.positionChange().y; change.consume(); drag.settle() } } finally { drag.id = null; store.drop(n) }
                }
            })
            if (n.onList && page != Page.BIN) Box(Modifier.padding(top = 3.dp)) { Tick(done, n.name) { haptic.performHapticFeedback(HapticFeedbackType.Confirm); store.toggleDone(n) } } else Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f).padding(top = 14.dp, bottom = 12.dp, start = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val head = own.ifEmpty { if (md && !open) text.lineSequence().filter { it.isNotBlank() }.take(3).joinToString("\n") { firstLine(it, true) } else text }.ifEmpty { "Untitled" }
                if (own.isEmpty() && md && open) MarkdownText(remember(text) { markdown(text) }, openNote = store::openNote)
                else Text(head, style = MaterialTheme.typography.titleMedium, textDecoration = strike, maxLines = if (own.isEmpty() && !open) 3 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                if (!open && own.isNotEmpty() && text.isNotEmpty()) Text(firstLine(text, md), style = MaterialTheme.typography.bodyMedium, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!open) Meta(store, n, done, 3)
            }
            Column(Modifier.padding(end = 4.dp), horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (n.pinned) Icon(Icons.Filled.Star, "Pinned", tint = p.accent, modifier = Modifier.size(16.dp))
                    Icon(Icons.Filled.MoreVert, "More for ${n.name}", tint = p.muted, modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onMenu).padding(8.dp).size(20.dp))
                }
                Icon(Icons.Filled.Edit, "Edit ${n.name}", tint = p.muted, modifier = Modifier.clip(RoundedCornerShape(24.dp)).clickable { store.openNote(n.id) }.padding(9.dp).size(18.dp))
            }
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HorizontalDivider(color = p.line)
            if (own.isNotEmpty()) {
                if (text.isEmpty()) Small("No description.")
                else if (md) MarkdownText(remember(text) { markdown(text) }, openNote = store::openNote)
                else Text(text + if (n.text.length >= 400) "…" else "", color = p.muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (page != Page.BIN) {
                if (n.onList) {
                    Progress(n) { store.setProgress(n, it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { KButton(n.dueDate?.let { "Due ${dayLabel(it)}" } ?: "Set a date", onClick = onDate); KButton("Send to tags") { if (n.tags.isEmpty()) onTags(true) else store.setTags(n, n.tags, send = true) } }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { KButton("Send to tasks") { store.toTasks(n) }; KButton(if (n.tags.isEmpty()) "Add tags" else "Change tags") { onTags(false) } }
            } else KButton("Restore") { store.restore(n) }
            Meta(store, n, done, 12)
        }
    }
}

@Composable
fun Progress(n: Note, set: (Double) -> Unit) {
    var v by remember(n.id, n.percentDone) { mutableFloatStateOf(n.percentDone.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(v, { v = (it * 20).roundToInt() / 20f }, Modifier.weight(1f).semantics { contentDescription = "Progress" }, onValueChangeFinished = { set(v.toDouble()) })
        Text("${(v * 100).roundToInt()}%", Modifier.width(50.dp).padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Meta(store: Store, n: Note, done: Boolean, most: Int) {
    val p = LocalPalette.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        val small = MaterialTheme.typography.labelMedium
        n.dueDate?.takeIf { n.onList }?.let { Text(dayLabel(it), style = small, color = if (!done && day(it)?.isBefore(LocalDate.now()) == true) p.bad else p.accent) }
        Text(shortDay(n.createdAt), style = small, color = p.muted)
        if (n.onList && n.percentDone > 0) Text("${(n.percentDone * 100).roundToInt()}%", style = small, color = p.muted)
        for (t in n.tags.take(most)) {
            val c = hex(colorOf(store.tags, t))
            Row(Modifier.clip(RoundedCornerShape(minOf(LocalLook.current.control, 10.dp))).background((c ?: p.fg).copy(alpha = if (c == null) 0.09f else 0.26f)).padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                store.tags.firstOrNull { it.title == t }?.emoji?.takeIf { it.isNotEmpty() }?.let { Emoji(store, it, 12.sp, 14.dp) }
                Text(t.substringAfterLast('.'), style = small, color = p.fg, maxLines = 1)
            }
        }
        if (n.tags.size > most) Text("+${n.tags.size - most}", style = small, color = p.muted)
    }
}

@Composable
private fun ItemMenu(store: Store, n: Note, page: Page, onTags: () -> Unit, onDismiss: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = LocalPalette.current.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 20.dp)) {
            Text(n.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, modifier = Modifier.padding(12.dp))
            @Composable
            fun item(label: String, bad: Boolean = false, run: () -> Unit) =
                Text(label, Modifier.fillMaxWidth().clip(RoundedCornerShape(minOf(LocalLook.current.card, 14.dp))).clickable(onClick = run).padding(14.dp), color = if (bad) LocalPalette.current.bad else LocalPalette.current.fg)
            fun then(f: () -> Unit) = { onDismiss(); f() }
            if (page == Page.BIN) {
                item("Restore", run = then { store.restore(n) }); item("Copy link", run = then { store.copyLink(n) }); item("Delete forever", bad = true) { sure = true }
            } else {
                item(if (n.pinned) "Unpin" else "Pin to the top", run = then { store.pin(n) })
                if (n.onList) item("Send to tags") { if (n.tags.isEmpty()) onTags() else { onDismiss(); store.setTags(n, n.tags, send = true) } } else item("Send to tasks", run = then { store.toTasks(n) })
                item("Download", run = then { store.download(n) })
                item(if (n.archived) "Unarchive" else "Archive", run = then { store.toggleDone(n) })
                item("Copy link", run = then { store.copyLink(n) })
                item("Move to the bin", bad = true, run = then { store.bin(n) })
            }
        }
    }
    if (sure) Confirm("Delete “${n.name}” for good?", "Delete", { sure = false; onDismiss() }) { store.deleteForever(n) }
}

/** the picker speaks midnight UTC; a day with no time is stored at local noon, as the web client does */
@Composable
fun DuePicker(n: Note, onDismiss: () -> Unit, set: (String?) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = n.dueDate?.let { day(it) }?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
    DatePickerDialog(onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onDismiss(); state.selectedDateMillis?.let { set(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toString()) } }) { Text("Set") } },
        dismissButton = { if (n.dueDate != null) TextButton(onClick = { onDismiss(); set(null) }) { Text("No date") } }) { DatePicker(state) }
}

/** Every tag as a big button, from the bottom of the screen. */
@Composable
private fun TagSheet(store: Store, page: Page, onEdit: (TreeTag) -> Unit, onDismiss: () -> Unit) {
    var all by remember { mutableStateOf(false) }
    val f = store.filter(page)
    val tree = tagTree(if (page == Page.ARCHIVE) store.archivedTags else store.tags, store.tags, all)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = LocalPalette.current.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Tags", Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleLarge); Chip("Show all", all) { all = !all } }
            if (f.tag.isNotEmpty()) KButton("Stop filtering by ${f.tag.substringAfterLast('.')}", Modifier.fillMaxWidth()) { onDismiss(); store.show(f.copy(tag = "")) }
            for (pair in tree.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in pair) TagTile(store, t.tag, "  ".repeat(t.depth) + (if (t.depth > 0) "– " else "") + t.name, f.tag == t.tag.title, Modifier.weight(1f), t.total, onEdit = { onEdit(t) }) { onDismiss(); store.show(f.copy(tag = if (f.tag == t.tag.title) "" else t.tag.title, q = "")) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
            if (tree.isEmpty()) Small(if (page == Page.ARCHIVE) "Nothing archived is filed under a tag." else "Notes you send to tags show up here.")
        }
    }
}

@Composable
private fun TagTile(store: Store, t: Tag, label: String, on: Boolean, modifier: Modifier, count: Int? = null, onEdit: (() -> Unit)? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val colour = hex(t.color)
    Row(modifier.height(52.dp).clip(RoundedCornerShape(minOf(l.card, 16.dp))).background(if (on) l.strong(p) else p.raised).drawBehind { if (colour != null && !on) drawRect(colour, size = Size(5.dp.toPx(), size.height)) }.clickable(onClick = onClick).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        val ink = if (on) l.strongInk(p) else p.fg
        if (t.emoji.isNotEmpty()) Emoji(store, t.emoji, 18.sp, 22.dp)
        Text(label, Modifier.weight(1f), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        if (count != null) Text("$count", color = ink.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
        if (onEdit != null) Icon(Icons.Filled.Edit, "Edit tag ${t.title}", tint = ink.copy(alpha = 0.6f), modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onEdit).padding(10.dp).size(16.dp)) else Spacer(Modifier.width(8.dp))
    }
}

/** "Send to tags": every tag is a big button, or type a new one. Sending takes the item off the task list. */
@Composable
fun TagPicker(store: Store, initial: List<String>, send: Boolean, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    var chosen by remember { mutableStateOf(initial) }
    var typed by remember { mutableStateOf("") }
    fun take() { val t = cleanTag(typed); if (t.isNotEmpty() && t !in chosen) chosen = chosen + t; typed = "" }
    val shown = store.tags.filter { (!it.retired || it.title in chosen) && (typed.isBlank() || typed.trim().lowercase() in it.title.lowercase()) }
    val extra = chosen.filter { c -> store.tags.none { it.title == c } }.map { Tag(it) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = LocalPalette.current.surface) {
        Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (send) "Send to tags" else "Tags", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.titleLarge)
            KField(typed, { typed = it }, "Type a new tag", keys = KeyboardOptions(imeAction = ImeAction.Done), actions = KeyboardActions(onDone = { take() }))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (pair in (extra + shown).chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in pair) TagTile(store, t, t.title, t.title in chosen, Modifier.weight(1f)) { chosen = if (t.title in chosen) chosen - t.title else chosen + t.title }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            val n = (chosen + cleanTag(typed)).filter { it.isNotEmpty() }.distinct().size
            KButton(if (n == 0) "Done" else "${if (send) "Send to" else "Save"} $n tag${if (n == 1) "" else "s"}", Modifier.fillMaxWidth(), strong = true) { take(); onDone(chosen) }
        }
    }
}

private val COLOURS = listOf("e10600", "ff6a00", "ffb020", "f2dc3d", "7ac943", "2fb344", "12b5a5", "2fb8e8", "2f80ed", "5b5bf0", "8b5cf6", "d63fa6", "f43f5e", "8a8f98")

/** Name, emoji and colour of one tag. */
@Composable
fun TagEditor(store: Store, t: TreeTag, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    var tag by remember { mutableStateOf(t.tag) }
    var sure by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Tag: ${t.tag.title}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KField(tag.title, { tag = tag.copy(title = it) }, "Name")
                Small("A dot makes a sub-tag: work.reports sits under work. Renaming a tag renames the tags under it too.")
                if (tag.emoji.startsWith(":")) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Emoji(store, tag.emoji, box = 32.dp); KButton("Remove the picture") { tag = tag.copy(emoji = "") } }
                else KField(tag.emoji, { tag = tag.copy(emoji = it.trim().take(16)) }, "Emoji")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in COLOURS) Box(Modifier.size(36.dp).clip(RoundedCornerShape(18.dp)).background(hex(c)!!).then(if (tag.color == c) Modifier.border(3.dp, p.fg, RoundedCornerShape(18.dp)) else Modifier).clickable { tag = tag.copy(color = c) }.semantics { contentDescription = "Colour $c" })
                    if (tag.color.isNotEmpty()) TextButton(onClick = { tag = tag.copy(color = "") }) { Text("No colour") }
                }
                Toggle("Archived tasks stay tasks", tag.keepTasks) { tag = tag.copy(keepTasks = it) }
                Toggle("Don't offer this tag when adding tags", tag.retired) { tag = tag.copy(retired = it) }
                TextButton(onClick = { sure = true }) { Text("Delete tag", color = p.bad) }
            }
        },
        confirmButton = { KButton("Save", strong = true, enabled = cleanTag(tag.title).isNotEmpty()) { store.saveTag(t.tag.title, tag.copy(title = cleanTag(tag.title)), onDismiss) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (sure) Confirm(if (t.implied) "Remove “${t.tag.title}” and every tag under it from all their notes?" else "Remove the tag “${t.tag.title}” from all its notes? Tags under it stay.", "Remove", { sure = false }) { store.deleteTag(t.tag.title, t.implied, onDismiss) }
}
