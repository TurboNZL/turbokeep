@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)

// The window: search and New along the top, the page, the add box and the four pages along the bottom, and the open note growing out of its card.
package app.turbokeep.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import app.turbokeep.android.R
import app.turbokeep.android.core.Page
import app.turbokeep.android.core.Tag
import app.turbokeep.android.core.readPairCode

@Composable
fun App(store: Store) {
    KeepTheme(store.style, store.palette, store.palettes, store::wear) {
        Box(Modifier.fillMaxSize().background(LocalPalette.current.bg)) {
            if (!store.connected) Connect(store) else Main(store)
            store.pairing?.let { p ->
                AlertDialog(
                    onDismissRequest = { store.pairing = null }, title = { Text("Pair this phone?") },
                    text = { Text("It will connect to ${p.url}${if (p.cfId.isEmpty()) "" else ", with a Cloudflare Access service token"}. Only say yes if you made this code yourself." + if (store.connected) " It replaces the connection this phone has now." else "") },
                    confirmButton = { KButton("Connect", strong = true) { store.pair(p) } }, dismissButton = { TextButton(onClick = { store.pairing = null }) { Text("Cancel") } },
                )
            }
        }
    }
}

/** A soft wash of the accent, so that glass has something to bend. */
@Composable
fun Modifier.wash(): Modifier {
    val p = LocalPalette.current
    val strength = when (LocalLook.current.id) { "liquid" -> 0.30f; "expressive" -> 0.08f; else -> 0f }
    return background(p.bg).then(if (strength == 0f) Modifier else Modifier.background(Brush.radialGradient(listOf(p.accent.copy(alpha = strength), p.accent.copy(alpha = 0f)), radius = 1300f)))
}

@Composable
private fun Main(store: Store) {
    BackHandler(store.open != null || store.filter.q.isNotEmpty() || store.filter.tag.isNotEmpty() || store.page != store.pages.first()) {
        when {
            store.open != null -> store.close()
            store.filter.q.isNotEmpty() -> store.search("")
            store.filter.tag.isNotEmpty() -> store.show(store.filter.copy(tag = ""))
            else -> store.visit(store.pages.first())
        }
    }
    SharedTransitionLayout {
        AnimatedContent(store.open, contentKey = { it?.id }, label = "open", transitionSpec = { fadeIn(spring(stiffness = 500f)) togetherWith fadeOut(spring(stiffness = 500f)) }) { open ->
            if (open == null) Shell(store, this@SharedTransitionLayout, this@AnimatedContent) else Editor(store, open, this@SharedTransitionLayout, this@AnimatedContent)
        }
    }
}

@Composable
private fun Shell(store: Store, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope) {
    val behind = rememberGraphicsLayer()
    val density = LocalDensity.current
    var top by remember { mutableIntStateOf(0) }
    var bottom by remember { mutableIntStateOf(0) }
    val typing = WindowInsets.isImeVisible
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().behindGlass(behind).wash()) {
            val room = with(density) { PaddingValues(start = 12.dp, end = 12.dp, top = top.toDp() + 8.dp, bottom = bottom.toDp() + 12.dp) }
            // a page slides in from the side it sits on in the bar below
            AnimatedContent(store.page, label = "page", transitionSpec = {
                val right = store.pages.indexOf(targetState) > store.pages.indexOf(initialState)
                (slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 500f)) { if (right) it / 5 else -it / 5 } + fadeIn()) togetherWith fadeOut(spring(stiffness = 1500f))
            }) { page -> if (page == Page.SETTINGS) SettingsPage(store, room) else ListPage(store, page, room, shared, visibility) }
        }
        TopBar(store, behind, Modifier.align(Alignment.TopCenter).onSizeChanged { top = it.height })
        Column(Modifier.align(Alignment.BottomCenter).onSizeChanged { bottom = it.height }.imePadding().then(if (typing) Modifier else Modifier.navigationBarsPadding()).padding(start = 10.dp, end = 10.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NoticeBar(store)
            val f = store.filter
            if (store.page == Page.HOME && f.q.isEmpty() && !f.dueSoon) Composer(store, behind)
            // with the keyboard up, what you are typing gets the room
            if (!typing) TabBar(store, behind)
        }
    }
}

@Composable
private fun TabBar(store: Store, behind: GraphicsLayer) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val pages = store.pages
    BoxWithConstraints(Modifier.fillMaxWidth().bar(behind, if (l.glass) 100.dp else l.bar).height(62.dp)) {
        val each = maxWidth / pages.size
        val at by animateDpAsState(each * pages.indexOf(store.page), spring(dampingRatio = 0.7f, stiffness = 420f), label = "tab")
        // the lit place slides along
        if (l.tab == Tab.PILL) Box(Modifier.offset(x = at).width(each).fillMaxHeight().padding(5.dp).clip(RoundedCornerShape(if (l.glass) 100.dp else minOf(l.control, 22.dp))).background(if (l.id == "expressive") p.accent.copy(alpha = 0.22f) else p.fg.copy(alpha = 0.13f)))
        if (l.tab == Tab.UNDERLINE) Box(Modifier.align(Alignment.BottomStart).offset(x = at).width(each).height(3.dp).background(p.accent))
        Row(Modifier.fillMaxSize()) {
            for (page in pages) {
                val on = page == store.page
                val source = remember { MutableInteractionSource() }
                Column(Modifier.weight(1f).fillMaxHeight().squeeze(source, 0.92f).clickable(source, null, role = Role.Tab) { store.visit(page) }.semantics { selected = on }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    val ink = if (on) l.tabInk(p) else p.muted
                    Icon(iconOf(page), null, tint = ink, modifier = Modifier.size(22.dp))
                    Text(page.label, style = MaterialTheme.typography.labelSmall, color = ink)
                }
            }
        }
    }
}
@Composable
private fun iconOf(p: Page): ImageVector = when (p) { Page.HOME -> Icons.Filled.Home; Page.ARCHIVE -> ImageVector.vectorResource(R.drawable.ic_archive); Page.BIN -> Icons.Filled.Delete; Page.SETTINGS -> Icons.Filled.Settings }

private val FILTERS = listOf("tag:" to "a tag", "-tag:" to "not a tag", "before:" to "2026-06", "after:" to "2026", "is:" to "task, note, pinned, markdown", "has:" to "date, tags, text")
private val VALUES = mapOf("is" to listOf("task", "note", "pinned", "markdown"), "has" to listOf("date", "tags", "text"))

/** What could follow what is typed in the search box: the filters by name, then their values. */
fun suggestions(text: String, tags: List<Tag>): List<String> {
    val word = text.substringAfterLast(' ')
    val name = word.substringBefore(':').removePrefix("-")
    if (':' !in word) return FILTERS.map { it.first }.filter { it.startsWith(word) }
    val typed = word.substringAfter(':').trim('"').lowercase()
    val values = if (name == "tag") tags.flatMap { t -> val p = t.title.split('.'); p.indices.map { p.take(it + 1).joinToString(".") } }.distinct().sorted() else VALUES[name].orEmpty()
    return values.filter { typed in it.lowercase() && it.lowercase() != typed }.take(12).map { word.substringBefore(':') + ":" + if (' ' in it) "\"$it\"" else it }
}

@Composable
private fun TopBar(store: Store, behind: GraphicsLayer, modifier: Modifier) {
    val p = LocalPalette.current
    val l = LocalLook.current
    var focused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    // clearing the focus would only give it to the first field on the screen, which is this one: it goes to a place that is not a field
    val nowhere = remember { FocusRequester() }
    var shown by remember { mutableStateOf(store.page) }
    LaunchedEffect(store.page) { if (shown != store.page) { shown = store.page; if (focused) nowhere.requestFocus() } }
    val here = if (store.page == Page.SETTINGS) Page.HOME else store.page
    val q = store.filter(here).q
    var text by remember(here, q) { mutableStateOf(TextFieldValue(q, TextRange(q.length))) }
    val where = when (here) { Page.ARCHIVE -> "the Archive"; Page.BIN -> "the Bin"; else -> "Home" }
    Column(modifier.statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(0.dp).focusRequester(nowhere).focusable())
        Row(Modifier.fillMaxWidth().bar(behind).then(if (l.tab == Tab.UNDERLINE) Modifier.drawBehind { drawRect(p.accent, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) } else Modifier).padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // the emblem fills only the middle of its drawing
            Box(Modifier.padding(start = 4.dp).size(34.dp), contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.ic_launcher_foreground), "TurboKeep", Modifier.requiredSize(64.dp)) }
            Row(Modifier.weight(1f).clip(RoundedCornerShape(minOf(l.control, 22.dp))).background(p.fg.copy(alpha = 0.08f)).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, tint = p.muted, modifier = Modifier.size(18.dp))
                BasicTextField(
                    text, { text = it }, Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 11.dp).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = "Search $where" },
                    singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.fg), cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); nowhere.requestFocus(); store.search(text.text) }),
                    decorationBox = { field -> Box { if (text.text.isEmpty()) Text("Search $where", color = p.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1); field() } },
                )
                if (text.text.isNotEmpty()) Icon(Icons.Filled.Clear, "Clear the search", tint = p.muted, modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable { text = TextFieldValue(""); if (q.isNotEmpty()) store.search("") }.padding(4.dp).size(18.dp))
            }
            val source = remember { MutableInteractionSource() }
            Box(Modifier.squeeze(source, 0.88f).size(42.dp).clip(RoundedCornerShape(minOf(l.control, 21.dp))).background(l.strong(p)).clickable(source, null, role = Role.Button) { store.compose() }.semantics { contentDescription = "New" }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, null, tint = l.strongInk(p)) }
        }
        val offers = if (focused && WindowInsets.isImeVisible) suggestions(text.text, store.tags) else emptyList()
        if (offers.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (o in offers) Box(Modifier.bar(behind, 18.dp).clickable {
                val t = text.text.substringBeforeLast(' ', "").let { if (it.isEmpty()) "" else "$it " } + o + if (o.endsWith(":")) "" else " "
                text = TextFieldValue(t, TextRange(t.length))
            }.padding(horizontal = 12.dp, vertical = 8.dp)) { Text(o, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** Type, Enter: it is on the list (or under the tag on screen). Long text becomes an item with its editor open. */
@Composable
private fun Composer(store: Store, behind: GraphicsLayer) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val ask = remember { FocusRequester() }
    var asked by remember { mutableIntStateOf(store.askFocus) }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(store.askFocus) { if (store.askFocus != asked) { asked = store.askFocus; ask.requestFocus() } }
    val tag = store.filter.tag
    Column(Modifier.fillMaxWidth().bar(behind).padding(horizontal = 6.dp, vertical = 4.dp)) {
        TextField(
            store.draft,
            // the box wraps long text, so a phone keyboard's Enter arrives as a new line: one typed by itself adds, ones in pasted text stay
            { typed -> if (typed.length == store.draft.length + 1 && typed.count { it == '\n' } > store.draft.count { it == '\n' }) store.add() else store.typeDraft(typed) },
            Modifier.fillMaxWidth().focusRequester(ask), placeholder = { Text(if (tag.isEmpty()) "Add something…" else "Add to ${tag.substringAfterLast('.')}…") }, maxLines = 4, colors = bareField(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Sentences), keyboardActions = KeyboardActions(onDone = { store.add() }),
        )
        if (store.draft.isNotBlank()) Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KButton("Send to tags", Modifier.weight(1f)) { picking = true }
            KButton("Add", Modifier.weight(1f), strong = true) { store.add() }
        }
    }
    if (picking) TagPicker(store, emptyList(), send = true, onDismiss = { picking = false }) { picking = false; store.add(it) }
}

@Composable
fun NoticeBar(store: Store) {
    AnimatedContent(store.notice, transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith fadeOut() }, label = "notice") { n ->
        if (n == null) Spacer(Modifier.fillMaxWidth())
        else Snackbar(Modifier.clickable { store.dismiss() }, shape = RoundedCornerShape(minOf(LocalLook.current.card, 16.dp)), containerColor = LocalPalette.current.fg, contentColor = LocalPalette.current.bg,
            action = n.undo?.let { undo -> { TextButton(onClick = { store.dismiss(); undo() }) { Text("Undo", color = LocalPalette.current.bg) } } }) { Text(n.message) }
    }
}

/** The connection: a pairing code (or its QR code, through the camera), or the address and a sign-in. */
@Composable
private fun Connect(store: Store) {
    val p = LocalPalette.current
    val before = store.prefs
    var code by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(before.serverUrl) }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var access by remember { mutableStateOf(before.cfId.isNotEmpty()) }
    var cfId by remember { mutableStateOf(before.cfId) }
    var cfSecret by remember { mutableStateOf(before.cfSecret) }
    Column(Modifier.fillMaxSize().wash().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("TurboKeep", style = MaterialTheme.typography.headlineMedium)
        store.connectError?.let { Text(it, color = p.bad) }
        if (store.busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { LoadingIndicator(); Text("Connecting…") }
        Section("Pair with a code") {
            Small("In TurboKeep in your browser, open Settings > This app > Pair a phone. Point this phone's camera at the picture, or paste the code here.")
            KField(code, { code = it }, "Pairing code", single = false)
            KButton("Pair", Modifier.fillMaxWidth(), strong = true, enabled = code.isNotBlank() && !store.busy) { readPairCode(code)?.let(store::pair) ?: run { store.connectError = "That is not a TurboKeep pairing code. They start with KEEP1-" } }
        }
        Section("Or sign in") {
            KField(url, { url = it }, "Server address", keys = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
            KField(user, { user = it }, "Username", keys = KeyboardOptions(autoCorrectEnabled = false))
            KField(password, { password = it }, "Password", hide = PasswordVisualTransformation(), keys = KeyboardOptions(keyboardType = KeyboardType.Password))
            Toggle("Behind Cloudflare Access", access) { access = it }
            if (access) {
                KField(cfId, { cfId = it }, "Service token: Client ID", keys = KeyboardOptions(autoCorrectEnabled = false))
                KField(cfSecret, { cfSecret = it }, "Service token: Client secret", hide = PasswordVisualTransformation(), keys = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
            KButton("Sign in", Modifier.fillMaxWidth(), strong = true, enabled = url.isNotBlank() && user.isNotBlank() && password.isNotEmpty() && !store.busy) { store.signIn(url, user, password, if (access) cfId else "", if (access) cfSecret else "") }
        }
    }
}
