@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package nz.turbo.keep.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import nz.turbo.keep.*
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.roundToInt

@Composable
fun Editor(store: Store, open: Open, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope) {
    val p = LocalPalette.current
    val liquid = LocalStyle.current == Style.LIQUID
    val behind = rememberGraphicsLayer()
    var tagging by remember { mutableStateOf<Boolean?>(null) } // true: send to the tags chosen
    var dating by remember { mutableStateOf(false) }
    var top by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val n = open.note
    with(shared) {
        Box(Modifier.fillMaxSize().sharedBounds(rememberSharedContentState(open.id), visibility, boundsTransform = { _, _ -> spring(dampingRatio = 0.85f, stiffness = 380f) }, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds).background(p.bg)) {
            Box(Modifier.fillMaxSize().behindGlass(behind).wash()) {
                if (n == null) LoadingIndicator(Modifier.align(Alignment.Center))
                else Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 16.dp).padding(top = with(density) { top.toDp() } + 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    open.theirs?.let {
                        Card(colors = CardDefaults.cardColors(containerColor = p.raised)) {
                            Column(Modifier.padding(16.dp)) {
                                Text("This note was changed on another device after you opened it. Your edits are not saved yet.")
                                Row { TextButton(onClick = { store.keepMine() }) { Text("Keep mine") }; TextButton(onClick = { store.useTheirs() }) { Text("Use theirs") } }
                            }
                        }
                    }
                    val plain = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent)
                    // typing waits until the whole note is here, or a preview would be saved over it
                    val ready = open.saver != null
                    TextField(n.title, { store.typed("title", it) }, Modifier.fillMaxWidth(), enabled = ready, textStyle = MaterialTheme.typography.headlineSmall, placeholder = { Text("Title", style = MaterialTheme.typography.headlineSmall) }, colors = plain, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                    TextField(n.text, { store.typed("text", it) }, Modifier.fillMaxWidth().heightIn(min = 160.dp), enabled = ready, placeholder = { Text("Description, notes, anything…") }, colors = plain, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))

                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(if (liquid) p.surface.copy(alpha = 0.72f) else p.surface).then(if (liquid) Modifier.rim(p.dark, 24.dp) else Modifier).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (t in n.tags) InputChip(selected = false, onClick = { store.setTags(n, n.tags - t) }, label = { Text("$t  ×") })
                            AssistChip(onClick = { tagging = false }, label = { Text("Add tag") })
                        }
                        if (n.onList) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { dating = true }, shapes = ButtonDefaults.shapes()) { Text(n.dueDate?.let { "Due ${dayLabel(it)}" } ?: "Set a due date") }
                                if (n.dueDate != null) TextButton(onClick = { store.setDue(n, null) }) { Text("Clear") }
                            }
                            var progress by remember(n.id, n.percentDone) { mutableFloatStateOf(n.percentDone.toFloat()) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Slider(progress, { progress = (it * 20).roundToInt() / 20f }, Modifier.weight(1f), onValueChangeFinished = { store.setProgress(n, progress.toDouble()) })
                                Text("${(progress * 100).toInt()}%", Modifier.width(48.dp).padding(start = 8.dp))
                            }
                            Button(onClick = { if (n.tags.isEmpty()) tagging = true else store.setTags(n, n.tags, send = true) }, shapes = ButtonDefaults.shapes()) { Text("Send to tags") }
                        } else Button(onClick = { store.toTasks(n) }, shapes = ButtonDefaults.shapes()) { Text("Send to tasks") }
                    }
                }
            }
            val bar = if (liquid) Modifier.glass(behind).rim(p.dark, 28.dp) else Modifier.clip(RoundedCornerShape(28.dp)).background(p.raised)
            Row(Modifier.onSizeChanged { top = it.height }.statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().then(bar).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { store.close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text(open.status.label, style = MaterialTheme.typography.labelLarge, color = when (open.status) { Save.SAVED -> p.muted; Save.DIRTY, Save.SAVING -> p.warn; else -> p.bad }, modifier = Modifier.weight(1f))
                if (n != null) {
                    IconToggleButton(checked = n.pinned, onCheckedChange = { store.pin(n) }) { Icon(Icons.Filled.Star, "Pin", tint = if (n.pinned) p.accent else p.muted) }
                    IconButton(onClick = { val archiving = !n.archived; if (archiving) store.close(); store.toggleDone(n) }) { Icon(Icons.Filled.Check, if (n.archived) "Unarchive" else "Archive", tint = if (n.archived) p.accent else p.fg) }
                    IconButton(onClick = { store.bin(n) }) { Icon(Icons.Filled.Delete, "Move to the bin") }
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(12.dp)) { Message(store) }
        }
    }
    tagging?.let { send -> n?.let { note -> TagDialog(store, note.tags, if (send) "Send to tags" else "Tags", onDismiss = { tagging = null }) { store.setTags(note, it, send); tagging = null } } }
    if (dating && n != null) {
        // the picker speaks midnight UTC; a day with no time is stored at local noon, as the web client does
        val state = rememberDatePickerState(initialSelectedDateMillis = n.dueDate?.let { day(it) }?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
        DatePickerDialog(onDismissRequest = { dating = false }, confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { ms -> val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate(); store.setDue(n, d.atTime(LocalTime.NOON).atZone(store.zone()).toInstant().toString()) }
                dating = false
            }) { Text("Set") }
        }) { DatePicker(state) }
    }
}
