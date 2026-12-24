@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package nz.turbo.keep.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nz.turbo.keep.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

fun dayLabel(iso: String, today: LocalDate = LocalDate.now()): String {
    val d = day(iso) ?: return ""
    return when (d) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "d MMM yyyy").format(d)
    }
}

@Composable
fun Home(store: Store, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope) {
    val liquid = LocalStyle.current == Style.LIQUID
    val p = LocalPalette.current
    val behind = rememberGraphicsLayer()
    val list = rememberLazyListState()
    var settings by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Note?>(null) }
    var sendTags by remember { mutableStateOf<Note?>(null) }
    var bottom by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().behindGlass(behind).wash()) {
            LazyColumn(
                Modifier.fillMaxSize().statusBarsPadding(), state = list,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = with(density) { bottom.toDp() } + 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (liquid) 8.dp else 3.dp),
            ) {
                item(key = "head") {
                    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(store.scope.label, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                            IconButton(onClick = { store.refresh() }) { if (store.loading) LoadingIndicator(Modifier.size(28.dp)) else Icon(Icons.Filled.Refresh, "Refresh") }
                            IconButton(onClick = { settings = true }) { Icon(Icons.Filled.Settings, "Settings") }
                        }
                        Scopes(store)
                        store.error?.let { Text(it, color = p.bad, modifier = Modifier.padding(start = 8.dp)) }
                    }
                }
                itemsIndexed(store.notes, key = { _, n -> n.id }) { i, n ->
                    // Expressive groups a list: round at its ends, nearly square between
                    val top = if (liquid) 22.dp else if (i == 0) 24.dp else 6.dp
                    val end = if (liquid) 22.dp else if (i == store.notes.lastIndex) 24.dp else 6.dp
                    with(shared) {
                        Row2(store, n, RoundedCornerShape(top, top, end, end), Modifier.animateItem(placementSpec = spring(dampingRatio = 0.75f, stiffness = 380f))
                            .sharedBounds(rememberSharedContentState(n.id), visibility, boundsTransform = { _, _ -> spring(dampingRatio = 0.8f, stiffness = 380f) }, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds), onMenu = { menu = n })
                    }
                }
                if (store.notes.isEmpty() && !store.loading) item(key = "empty") {
                    Text(if (store.scope == Scope.TASKS) "Your list is empty. Type something below." else "Nothing here.", color = p.muted, modifier = Modifier.fillMaxWidth().padding(32.dp))
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).onSizeChanged { bottom = it.height }.imePadding().navigationBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Message(store)
            Composer(store, behind)
        }
    }

    menu?.let { n -> ItemMenu(store, n, onTags = { menu = null; sendTags = n }) { menu = null } }
    sendTags?.let { n -> TagDialog(store, n.tags, "Send to tags", onDismiss = { sendTags = null }) { store.setTags(n, it, send = true); sendTags = null } }
    if (settings) Settings(store) { settings = false }
}

@Composable
private fun Scopes(store: Store) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        Scope.entries.forEachIndexed { i, s ->
            ToggleButton(
                checked = store.scope == s, onCheckedChange = { store.show(s) },
                shapes = when (i) { 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes(); Scope.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes(); else -> ButtonGroupDefaults.connectedMiddleButtonShapes() },
            ) { Text(s.label, maxLines = 1) }
        }
    }
}

@Composable
private fun Row2(store: Store, n: Note, shape: RoundedCornerShape, modifier: Modifier, onMenu: () -> Unit) {
    val p = LocalPalette.current
    val liquid = LocalStyle.current == Style.LIQUID
    val source = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val done = n.archived || n.id in store.finishing
    val fade by animateFloatAsState(if (n.id in store.finishing) 0.45f else 1f, label = "fade")
    val tagColour = n.tags.firstNotNullOfOrNull { t -> store.tags.firstOrNull { it.title == t && it.color.isNotEmpty() }?.color }?.let(::hex)
    Row(
        modifier.fillMaxWidth().squeeze(source).graphicsLayer { alpha = fade }.clip(shape)
            .background(if (liquid) p.surface.copy(alpha = 0.72f) else p.surface)
            .then(if (liquid) Modifier.rim(p.dark, 22.dp) else Modifier)
            .combinedClickable(source, LocalIndication.current, onClick = { store.openNote(n.id) }, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onMenu() })
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(tagColour ?: Color.Transparent))
        if (n.onList) Tick(done, n.name) { haptic.performHapticFeedback(HapticFeedbackType.Confirm); store.toggleDone(n) } else Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 12.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val strike = if (done) TextDecoration.LineThrough else null
            val title = n.writtenTitle
            Text(title.ifEmpty { n.text.trim().ifEmpty { "Untitled" } }, style = MaterialTheme.typography.titleMedium, textDecoration = strike, maxLines = if (title.isEmpty()) 3 else 6, overflow = TextOverflow.Ellipsis)
            if (title.isNotEmpty() && n.text.isNotBlank()) Text(n.text.trim(), style = MaterialTheme.typography.bodyMedium, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                n.dueDate?.takeIf { n.onList }?.let { dayLabel(it) }, "${(n.percentDone * 100).toInt()}%".takeIf { n.onList && n.percentDone > 0 },
            ) + n.tags.take(3).map { "#" + it.substringAfterLast('.') }
            if (meta.isNotEmpty()) {
                val overdue = n.onList && !done && n.dueDate?.let { day(it)?.isBefore(LocalDate.now()) } == true
                Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.labelMedium, color = if (overdue) p.bad else p.muted)
            }
        }
        if (n.pinned) Icon(Icons.Filled.Star, "Pinned", tint = p.accent, modifier = Modifier.padding(end = 14.dp).size(18.dp))
    }
}

/** The round checkbox: fills and pops when ticked. */
@Composable
private fun Tick(done: Boolean, name: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val grow by animateFloatAsState(if (done) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "tick")
    val ring by animateDpAsState(if (done) 0.dp else 2.dp, label = "ring")
    Box(Modifier.padding(start = 3.dp).size(48.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = (if (done) "Unarchive: " else "Archive: ") + name }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).then(if (ring > 0.dp) Modifier.border(ring, p.muted, CircleShape) else Modifier))
        Box(Modifier.size(24.dp).graphicsLayer { scaleX = grow; scaleY = grow }.clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, tint = p.accentInk, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun Composer(store: Store, behind: androidx.compose.ui.graphics.layer.GraphicsLayer) {
    var text by remember { mutableStateOf("") }
    val liquid = LocalStyle.current == Style.LIQUID
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val add = { store.add(text); text = "" }
    Row(
        Modifier.fillMaxWidth().then(if (liquid) Modifier.glass(behind).rim(p.dark, 28.dp) else Modifier.clip(RoundedCornerShape(28.dp)).background(p.raised)).padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            text,
            // the box wraps long text, so a phone keyboard's Enter arrives as a new line: one typed by itself adds, ones in pasted text stay
            { typed -> if (typed.length == text.length + 1 && typed.count { it == '\n' } > text.count { it == '\n' }) add() else text = typed },
            Modifier.weight(1f), placeholder = { Text("Add something…") }, maxLines = 4,
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Sentences), keyboardActions = KeyboardActions(onDone = { add() }),
        )
        FilledIconButton(onClick = add, enabled = text.isNotBlank(), modifier = Modifier.size(48.dp).squeeze(source, 0.88f), interactionSource = source, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Filled.Add, "Add") }
    }
}

@Composable
fun Message(store: Store) {
    AnimatedContent(store.message, transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith fadeOut() }, label = "message") { m ->
        if (m == null) Spacer(Modifier.fillMaxWidth()) else Snackbar(action = m.undo?.let { undo -> { TextButton(onClick = { store.dismiss(); undo() }) { Text("Undo") } } }) { Text(m.message) }
    }
}

@Composable
private fun ItemMenu(store: Store, n: Note, onTags: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(n.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, modifier = Modifier.padding(12.dp))
            @Composable
            fun item(label: String, run: () -> Unit) = ListItem(headlineContent = { Text(label) }, modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { run() }, colors = ListItemDefaults.colors(containerColor = Color.Transparent))
            item(if (n.pinned) "Unpin" else "Pin to the top") { store.pin(n); onDismiss() }
            if (n.onList) item("Send to tags") { if (n.tags.isEmpty()) onTags() else { store.setTags(n, n.tags, send = true); onDismiss() } }
            else item("Send to tasks") { store.toTasks(n); onDismiss() }
            item(if (n.archived) "Unarchive" else "Archive") { store.toggleDone(n); onDismiss() }
            item("Move to the bin") { store.bin(n); onDismiss() }
        }
    }
}

/** Pick from the tags there are, or type a new one. */
@Composable
fun TagDialog(store: Store, initial: List<String>, title: String, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    var chosen by remember { mutableStateOf(initial) }
    var typed by remember { mutableStateOf("") }
    fun all() = (chosen + cleanTag(typed)).filter { it.isNotEmpty() }.distinct()
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("New tag") }, singleLine = true, keyboardActions = KeyboardActions(onDone = { chosen = all(); typed = "" }), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in (store.tags.map { it.title } + chosen).distinct()) FilterChip(selected = t in chosen, onClick = { chosen = if (t in chosen) chosen - t else chosen + t }, label = { Text(t) })
                }
            }
        },
        confirmButton = { Button(onClick = { onDone(all()) }) { Text("Done") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Settings(store: Store, onDismiss: () -> Unit) {
    val palettes = LocalPalettes.current
    val p = LocalPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Style", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (s in Style.entries) ToggleButton(checked = store.style == s, onCheckedChange = { store.choose(s) }) { Text(s.label) } }
            Text("Colours", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(selected = store.palette == "system", onClick = { store.choose("system") }, label = { Text("Follow phone") })
                for (q in palettes) Box(
                    Modifier.size(44.dp).clip(CircleShape).background(q.bg).border(if (store.palette == q.id) 3.dp else 1.dp, if (store.palette == q.id) p.fg else p.line, CircleShape)
                        .clickable { store.choose(q.id) }.semantics { contentDescription = q.label }.padding(10.dp).clip(CircleShape).background(q.accent),
                )
            }
            TextButton(onClick = { onDismiss(); store.signOut() }) { Text("Sign out", color = p.bad) }
        }
    }
}
