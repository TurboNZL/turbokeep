@file:OptIn(ExperimentalLayoutApi::class)

package app.turbokeep.android.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import app.turbokeep.android.R
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.turbokeep.android.BuildConfig
import app.turbokeep.android.WidgetSettingsActivity
import app.turbokeep.android.core.*
import app.turbokeep.android.update.AppUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private val TABS = listOf("Appearance", "Items", "Import & export", "Account", "This app")

@Composable
fun SettingsPage(store: Store, room: PaddingValues) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(room), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 4.dp))
        val along = rememberScrollState()
        // the chosen tab is in sight, also when a widget opened the app on the last one
        LaunchedEffect(store.settingsTab, along.maxValue) { if (along.maxValue in 1..<Int.MAX_VALUE) along.animateScrollTo(along.maxValue * store.settingsTab / (TABS.size - 1)) }
        Row(Modifier.horizontalScroll(along), horizontalArrangement = Arrangement.spacedBy(6.dp)) { TABS.forEachIndexed { i, t -> Chip(t, store.settingsTab == i) { store.settingsTab = i } } }
        when (store.settingsTab) { 0 -> Appearance(store); 1 -> Items(store); 2 -> ImportExport(store); 3 -> Account(store); else -> ThisApp(store) }
    }
}

/** The engine's appearance panel (its AppearanceCard): a live preview, then Look and Colours. The choices keep one shape whatever look is worn. */
@Composable
private fun Appearance(store: Store) {
    val p = LocalPalette.current
    val phone = isSystemInDarkTheme()
    val worn = wornPalette(store.palettes, store.palette, store.follow, phone)
    var picked by remember { mutableStateOf(worn.dark) }
    val dark = if (store.follow) phone else picked
    Section("Appearance") {
        Preview()
        Column { Text("Look", style = MaterialTheme.typography.titleSmall); Small("The shape, type and motion of everything.") }
        for (pair in LOOKS.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in pair) {
                val on = store.style == l.id
                Row(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp)).background(p.raised.copy(alpha = 0.4f)).border(if (on) 2.dp else 1.dp, if (on) p.accent else p.line, RoundedCornerShape(8.dp)).selectable(on, role = Role.RadioButton) { store.chooseStyle(l.id) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(l.label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    if (on) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = p.accent)
                }
            }
        }
        Column { Text("Colours", style = MaterialTheme.typography.titleSmall); Small("Any colour works with any look.") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, p.line, RoundedCornerShape(18.dp)).padding(2.dp)) {
                for ((name, d) in listOf("Dark" to true, "Light" to false)) {
                    val fill by animateColorAsState(if (dark == d) p.accent else p.accent.copy(alpha = 0f), label = "tone")
                    // the twin of the colour you wear comes along; choosing for yourself stops following the phone
                    Box(Modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(fill).clickable { picked = d; store.choosePalette(wornPalette(store.palettes, worn.id, true, d).id); store.chooseFollow(false) }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(name, color = if (dark == d) p.accentInk else p.muted, style = MaterialTheme.typography.labelMedium) }
                }
            }
            val follows = store.follow
            Box(Modifier.height(36.dp).clip(RoundedCornerShape(8.dp)).background(if (follows) p.accent else p.raised.copy(alpha = 0.4f)).border(1.dp, if (follows) p.accent else p.line, RoundedCornerShape(8.dp)).clickable { if (follows) { picked = dark; store.choosePalette(worn.id) }; store.chooseFollow(!follows) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text("Follow my phone's light or dark", color = if (follows) p.accentInk else p.fg, style = MaterialTheme.typography.labelMedium) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (q in store.palettes.filter { it.dark == dark }) {
                val on = worn.id == q.id
                // half its background, half its accent
                Canvas(Modifier.size(42.dp).clip(RoundedCornerShape(21.dp)).selectable(on, role = Role.RadioButton) { store.choosePalette(q.id) }.semantics { contentDescription = q.label }) {
                    val r = size.minDimension / 2
                    if (on) drawCircle(p.accent, r)
                    if (on) drawCircle(p.bg, r - 2.dp.toPx())
                    val inner = r - 4.dp.toPx()
                    drawCircle(if (on) p.fg else p.line, inner + 1.5.dp.toPx())
                    drawCircle(q.bg, inner)
                    drawArc(q.accent, -90f, 180f, true, Offset(center.x - inner, center.y - inner), Size(inner * 2, inner * 2))
                }
            }
        }
        Small("Widgets set to “Match the app” change with it. Style packs from the engine's extras are for the browser only.")
    }
    Section("Order of the pages") {
        PageOrder(store)
        Small("Hold a page, then drag it. The first one is where Back takes you.")
    }
}

/** A small picture of the app in the look being worn: the engine's preview. */
@Composable
private fun Preview() {
    val p = LocalPalette.current
    val l = LocalLook.current
    fun r(d: Dp) = RoundedCornerShape(d * 0.6f)
    val tiny = MaterialTheme.typography.labelSmall
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp)).wash().padding(10.dp).clearAndSetSemantics { contentDescription = "Preview of the look" }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clip(r(l.bar)).background(l.barFill(p)).padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f).clip(r(minOf(l.control, 22.dp))).background(p.fg.copy(alpha = 0.08f)).padding(horizontal = 8.dp, vertical = 5.dp)) { Text("Search", style = tiny, color = p.muted) }
            Box(Modifier.clip(r(minOf(l.control, 22.dp))).background(l.strong(p)).padding(horizontal = 9.dp, vertical = 5.dp)) { Text("Add", style = tiny, color = l.strongInk(p)) }
        }
        Text("Tasks", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(l.gap * 0.6f)) {
                for ((t, m) in listOf("Pay rent" to "Today", "Book flights" to "Fri", "Water plants" to "Daily")) Row(Modifier.fillMaxWidth().card(r(l.card)).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(12.dp).border(1.5.dp, p.muted, r(l.tick))); Text(t, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium); Text(m, style = tiny, color = p.accent)
                }
            }
            Column(Modifier.width(96.dp).clip(r(l.menu)).background(l.menuFill(p)).border(1.dp, l.menuLine(p) ?: p.line, r(l.menu)).padding(4.dp)) { for ((i, t) in listOf("Edit", "Archive", "Bin").withIndex()) Box(Modifier.fillMaxWidth().clip(r(l.menu)).background(if (i == 0) p.accent.copy(alpha = 0.22f) else Color.Transparent).padding(horizontal = 8.dp, vertical = 5.dp)) { Text(t, style = tiny) } }
        }
    }
}

/** The pages in a list to drag. */
@Composable
private fun PageOrder(store: Store) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val haptic = LocalHapticFeedback.current
    val high = 52.dp
    val step = with(LocalDensity.current) { high.toPx() }
    var held by remember { mutableStateOf<Page?>(null) }
    var by by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxWidth().height(high * store.pages.size)) {
        for (page in Page.entries) key(page) {
            val i = store.pages.indexOf(page)
            val rest by animateFloatAsState(i * step, spring(dampingRatio = 0.75f, stiffness = 500f), label = "place")
            val mine = held == page
            Row(Modifier.fillMaxWidth().height(high).zIndex(if (mine) 1f else 0f).graphicsLayer { translationY = if (mine) i * step + by else rest; if (mine) { scaleX = 1.02f; scaleY = 1.02f } }.padding(vertical = 3.dp).clip(RoundedCornerShape(minOf(l.card, 14.dp))).background(if (mine) p.raised else p.fg.copy(alpha = 0.06f))
                .pointerInput(page) {
                    // only after holding it: a finger that scrolls past must not move anything
                    detectDragGesturesAfterLongPress(onDragStart = { held = page; by = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, onDragEnd = { held = null }, onDragCancel = { held = null }) { change, d ->
                        change.consume(); by += d.y
                        val at = store.pages.indexOf(page)
                        val to = ((at * step + by) / step).roundToInt().coerceIn(store.pages.indices)
                        if (to != at) { store.movePage(page, to - at); by -= (to - at) * step }
                    }
                }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(ImageVector.vectorResource(R.drawable.ic_grip), "Move ${page.label}", tint = p.muted); Icon(iconOf(page), null, Modifier.size(20.dp)); Text(page.label)
            }
        }
    }
}

@Composable
private fun Items(store: Store) {
    var rows by remember { mutableStateOf<List<Api.TagCounts>?>(null) }
    var editing by remember { mutableStateOf<TreeTag?>(null) }
    LaunchedEffect(editing, store.tags) { store.ask { it.allTags() }.onSuccess { rows = it } }
    Section("Editor") { Toggle("Monospace font for descriptions", store.monoNotes) { store.chooseMono(it) } }
    Section("Swiping an item") {
        Small("What happens when you swipe an item sideways on Home or in the Archive. Archiving and the bin can be undone.")
        Pick("To the right", Swipe.entries, store.swipeRight, { it.label }, ::swipeIcon) { store.chooseSwipe(true, it) }
        Pick("To the left", Swipe.entries, store.swipeLeft, { it.label }, ::swipeIcon) { store.chooseSwipe(false, it) }
    }
    Section("Tasks in tags") {
        Small("By default a tag lists only the notes you sent to it, not the tasks that carry it. Choose where those tasks also show under the tag.")
        Choices(TasksInTags.entries, store.tasksInTags, { it.label }) { store.chooseTasksInTags(it) }
    }
    Section("Tags") {
        Small("Every tag, wherever its notes are. Tap one to change its name, emoji or colour, or to delete it. A tag with nothing under it goes by itself.")
        val all = rows
        if (all != null && all.isEmpty()) Small("No tags yet.")
        for (t in tagTree(all.orEmpty().map { it.tag }, all = true)) {
            val c = all?.firstOrNull { it.tag.title == t.tag.title }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(minOf(LocalLook.current.card, 10.dp))).clickable { editing = t }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(5.dp).height(26.dp).background(hex(t.tag.color) ?: LocalPalette.current.line))
                Spacer(Modifier.width((t.depth * 14).dp))
                if (t.tag.emoji.isNotEmpty()) Emoji(store, t.tag.emoji)
                Text(t.name, Modifier.weight(1f), maxLines = 1)
                Small(if (c == null) "parent" else listOf(c.notes to "notes", c.tasks to "tasks", c.archived to "archived", c.trashed to "binned").filter { it.first > 0 }.joinToString(" · ") { "${it.first} ${it.second}" })
            }
        }
    }
    editing?.let { TagEditor(store, it) { editing = null } }
}

private class Kind(val id: String, val title: String, val about: String, val exports: List<Triple<String, String, String>>, val hint: String, val many: Boolean)
private val KINDS = listOf(
    Kind("turbokeep", "TurboKeep backup", "Everything: items, tags with their looks, dates, progress, your order, the archive and the bin.", listOf(Triple("Export a backup", "/api/export/turbokeep", "turbokeep.zip")), "A zip made by TurboKeep's export. What is already here is skipped, so importing twice is safe.", false),
    Kind("standardnotes", "Standard Notes", "Its decrypted backup zip, or plain text files.", listOf(Triple("Export a backup", "/api/export/standardnotes", "standard-notes.zip"), Triple("Text files only", "/api/export/standardnotes?plain=1", "notes-plaintext.zip")), "The decrypted zip, its JSON file, or .txt and .md files.", true),
    Kind("vikunja", "Vikunja", "Its data export zip: your task list, with tags as labels.", listOf(Triple("Export tasks", "/api/export/vikunja", "vikunja.zip")), "The zip from Vikunja's Settings > Export your data.", false),
)

@Composable
private fun ImportExport(store: Store) {
    Small("Exports are saved to this phone's Downloads folder.")
    for (k in KINDS) Section(k.title) {
        val scope = rememberCoroutineScope()
        var files by remember { mutableStateOf<List<Uri>>(emptyList()) }
        var report by remember { mutableStateOf<JSONObject?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        fun run(dry: Boolean) { busy = true; error = null; scope.launch { try { report = store.import(k.id, files, dry); if (!dry) files = emptyList() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.message; report = null } finally { busy = false } } }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) { files = if (k.many) it else it.take(1); report = null; run(true) } }
        Small(k.about)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, path, name) in k.exports) KButton(label) { store.export(path, name) }
            KButton("Import…", enabled = !busy) { pick.launch(arrayOf("*/*")) }
        }
        Small(k.hint)
        error?.let { Text(it, color = LocalPalette.current.bad, style = MaterialTheme.typography.bodyMedium) }
        report?.let { r ->
            val counts = listOf("notes" to "items", "skipped" to "already here", "tags" to "new tags").filter { r.has(it.first) }.joinToString(", ") { "${r.getInt(it.first)} ${it.second}" }
            Text((if (r.optBoolean("dry")) "Would import: " else "Imported: ") + counts, style = MaterialTheme.typography.bodyMedium)
            r.optJSONArray("warnings")?.let { w -> for (i in 0 until w.length()) Small(w.getString(i), LocalPalette.current.warn) }
            if (r.optBoolean("dry")) KButton("Import", strong = true, enabled = !busy) { run(false) }
        }
    }
}

@Composable
private fun Account(store: Store) {
    val scope = rememberCoroutineScope()
    var me by remember { mutableStateOf("") }
    var tokens by remember { mutableStateOf<List<Api.Token>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var made by remember { mutableStateOf<String?>(null) }
    var revoke by remember { mutableStateOf<Api.Token?>(null) }
    suspend fun load() { store.ask { it.tokens() }.onSuccess { tokens = it } }
    LaunchedEffect(Unit) { store.ask { it.me() }.onSuccess { me = it.username }; load() }
    Section("Account") { Text("Signed in as $me"); KButton("Sign out", bad = true) { store.signOut() } }
    Section("Change password") {
        var current by remember { mutableStateOf("") }
        var next by remember { mutableStateOf("") }
        val keys = KeyboardOptions(keyboardType = KeyboardType.Password)
        KField(current, { current = it }, "Current password", hide = PasswordVisualTransformation(), keys = keys)
        KField(next, { next = it }, "New password (at least 10 characters)", hide = PasswordVisualTransformation(), keys = keys)
        KButton("Change password", enabled = current.isNotEmpty() && next.length >= 10) { scope.launch { store.ask { it.changePassword(current, next) }.fold({ current = ""; next = ""; store.say("Password changed. Browsers that were signed in are signed out.") }, { store.say(it.message ?: "Could not change it") }) } }
    }
    Section("API tokens") {
        Small("One for each paired phone, and for scripts. A token can do everything you can, so treat it like a password.")
        KField(name, { name = it }, "What is it for?")
        KButton("Create", enabled = name.isNotBlank()) { scope.launch { store.ask { it.createToken(name.trim()) }.fold({ made = it; name = ""; load() }, { store.say(it.message ?: "Could not create it") }) } }
        made?.let { Small("Copy it now. It is not shown again."); SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall) }; KButton("Copy") { store.copy(it) } }
        for (t in tokens) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(t.name); Small("Made ${dayLabel(t.createdAt)} · ${t.lastUsed?.let { "used ${dayLabel(it)}" } ?: "never used"}") }
            TextButton(onClick = { revoke = t }) { Text("Revoke", color = LocalPalette.current.bad) }
        }
    }
    revoke?.let { t -> Confirm("Revoke “${t.name}”? Whatever uses it is signed out. If it is this phone's, that is this app.", "Revoke", { revoke = null }) { scope.launch { store.ask { it.deleteToken(t.id) }; load() } } }
}

@Composable
private fun ThisApp(store: Store) {
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    val u = store.update
    Section("App") {
        Text("Version ${BuildConfig.VERSION_NAME}")
        when (u.status) {
            "checking" -> Small("Looking for a new version…")
            "downloading" -> { Small("Downloading ${u.version} ${u.percent ?: 0}%"); Along((u.percent ?: 0) / 100f) }
            "ready" -> Text("Version ${u.version} is downloaded and ready to install.")
            "none" -> Small(u.message ?: "You have the newest version."); "error" -> Small("Could not check: ${u.message}", LocalPalette.current.bad)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (u.status == "ready") KButton("Install ${u.version}", strong = true) { AppUpdater.install(context) } else KButton("Check for updates", enabled = u.status != "checking" && u.status != "downloading") { AppUpdater.check(context) }
            KButton("Widget settings") { context.startActivity(Intent(context, WidgetSettingsActivity::class.java)) }
        }
    }
    Section("Server") {
        var result by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        Text(store.prefs.serverUrl)
        Small(if (store.prefs.cfId.isEmpty()) "No Cloudflare Access service token" else "With a Cloudflare Access service token")
        KButton("Test connection") { result = "Checking…"; store.test { result = it } }
        if (result.isNotEmpty()) Small(result)
        KField(code, { code = it }, "Pair again with a new code", single = false)
        if (code.isNotBlank()) KButton("Pair", strong = true) { store.askToPair(code); code = "" }
    }
    ServerUpdate(store)
    Section("Guides") { Small("The guides open in your browser."); KButton("Open the guides") { runCatching { browser.openUri("${store.prefs.serverUrl}/settings?tab=guides") } } }
}

/** For the first account only: brings the server to the newest version, as the button in the browser does. */
@Composable
private fun ServerUpdate(store: Store) {
    var state by remember { mutableStateOf<JSONObject?>(null) }
    var asked by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(asked) {
        if (asked == 0 && store.ask { it.me() }.getOrNull()?.owner != true) return@LaunchedEffect
        // it restarts while it updates: a missed answer is part of it
        do { store.ask { it.serverUpdate() }.onSuccess { state = it }; delay(2500) } while (state?.optString("status") == "running" || state?.optBoolean("restarting") == true)
    }
    val s = state ?: return
    if (!s.optBoolean("available")) return
    Section("Server update") {
        val status = s.optString("status")
        val last = s.optJSONArray("log")?.let { if (it.length() > 0) it.getString(it.length() - 1) else null }
        Small(when { s.optBoolean("restarting") -> "Restarting…"; status == "running" -> last ?: "Updating…"; status == "done" -> "Updated."; status == "error" -> "The update failed: ${last ?: "see the server's log"}"; else -> "Brings your server to the newest version. It restarts, which takes a moment." })
        KButton("Update server", enabled = status != "running" && !s.optBoolean("restarting")) { scope.launch { store.ask { it.startServerUpdate() }.fold({ asked++ }, { store.say(it.message ?: "Could not start it") }) } }
    }
}
