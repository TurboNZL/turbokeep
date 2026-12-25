@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)

// The window: search and New along the top, the page, the add box and the four pages along the bottom, and the open note growing out of its card.
package app.turbokeep.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import app.turbokeep.android.R
import app.turbokeep.android.core.Page
import app.turbokeep.android.core.Tag
import app.turbokeep.android.core.readPairCode
import app.turbokeep.android.ui.liquid.LiquidBottomTab
import app.turbokeep.android.ui.liquid.LiquidBottomTabs
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

@Composable
fun App(store: Store) {
    KeepTheme(store.style, store.palette, store.follow, store.palettes, store::wear) {
        Box(Modifier.fillMaxSize().background(LocalPalette.current.bg)) {
            if (!store.connected) Connect(store) else Main(store)
            store.pairing?.let { p ->
                Ask(
                    onDismiss = { store.pairing = null }, title = "Pair this phone?", icon = R.drawable.ic_l_link_2,
                    confirm = { KButton("Connect", strong = true) { store.pair(p) } },
                ) { Text("It will connect to ${p.url}${if (p.cfId.isEmpty()) "" else ", with a Cloudflare Access service token"}. Only say yes if you made this code yourself." + if (store.connected) " It replaces the connection this phone has now." else "") }
            }
        }
    }
}

/** The page itself. Liquid Glass: the engine's four soft lights, so that glass has something to bend; the other styles are one colour. */
@Composable
fun Modifier.wash(): Modifier {
    val p = LocalPalette.current
    if (!LocalLook.current.glass) return background(p.bg)
    val d = p.dark
    return background(p.bg).drawBehind {
        fun light(x: Float, y: Float, wide: Float, high: Float, c: Color, a: Float) {
            val r = wide.dp.toPx()
            withTransform({ translate(size.width * x, size.height * y); scale(1f, high / wide, Offset.Zero) }) { drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = 0f)), Offset.Zero, r), r, Offset.Zero) }
        }
        light(0.06f, -0.08f, 595f, 397f, p.accent, if (d) 0.40f else 0.46f)
        light(0.98f, 0.06f, 499f, 365f, p.top, if (d) 0.30f else 0.38f)
        light(0.62f, 1.12f, 555f, 397f, p.bad, if (d) 0.18f else 0.22f)
        light(0.30f, 0.60f, 384f, 288f, p.good, if (d) 0.10f else 0.16f)
    }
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
        AnimatedContent(store.open, contentKey = { it?.id }, label = "open", transitionSpec = { fadeIn(spring(stiffness = 1200f)) togetherWith fadeOut(spring(stiffness = 1200f)) }) { open ->
            if (open == null) Shell(store, this@SharedTransitionLayout, this@AnimatedContent) else Editor(store, open, this@SharedTransitionLayout, this@AnimatedContent)
        }
    }
}

@Composable
private fun Shell(store: Store, shared: SharedTransitionScope, visibility: AnimatedVisibilityScope) {
    val behind = rememberLayerBackdrop()
    val menus = remember { Menus() }
    val layers = remember { Layers() }
    val nowhere = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var adding by remember { mutableStateOf(false) }
    val look = LocalLook.current
    // Groove, Jam, Play and Wired have their bar along the edge of the screen; Expressive joins the add box and the bar at a seam
    val attached = !look.glass && !look.grouped
    fun rest() { keyboard?.hide(); nowhere.requestFocus() }
    val density = LocalDensity.current
    var top by remember { mutableIntStateOf(0) }
    var bottom by remember { mutableIntStateOf(0) }
    val typing = WindowInsets.isImeVisible
    if (look.glass) LaunchedEffect(Unit) { GlassStage.open() }
    CompositionLocalProvider(LocalMenus provides menus, LocalLayers provides layers) { Box(Modifier.fillMaxSize()) {
        // clearing the focus would only give it to the first field on the screen: it goes here instead
        Box(Modifier.size(0.dp).focusRequester(nowhere).focusable())
        // under a sheet or a question the page cannot be reached, by a screen reader either
        val under = if (layers.all.any { !it.leaving }) Modifier.clearAndSetSemantics { } else Modifier
        Box(Modifier.fillMaxSize().then(under).layerBackdrop(behind).wash()) {
            val room = with(density) { PaddingValues(start = 12.dp, end = 12.dp, top = top.toDp() + 8.dp, bottom = bottom.toDp() + 12.dp) }
            // a page slides in from the side it sits on in the bar below
            AnimatedContent(store.page, label = "page", transitionSpec = {
                val right = store.pages.indexOf(targetState) > store.pages.indexOf(initialState)
                (slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 500f)) { if (right) it / 5 else -it / 5 } + fadeIn()) togetherWith fadeOut(spring(stiffness = 1500f))
            }) { page -> if (page == Page.SETTINGS) SettingsPage(store, room) else ListPage(store, page, room, shared, visibility) }
        }
        // what scrolls under the clock fades out
        val bg = LocalPalette.current.bg
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars.add(WindowInsets(top = 14.dp))).background(Brush.verticalGradient(0f to bg.copy(alpha = 0.92f), 0.6f to bg.copy(alpha = 0.75f), 1f to bg.copy(alpha = 0f))))
        if (look.grouped) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(with(density) { bottom.toDp() } + 18.dp).background(Brush.verticalGradient(0f to bg.copy(alpha = 0f), 0.22f to bg, 1f to bg)))
        // tapping beside the box adds what you wrote; the cross throws it away
        val writing = adding && (typing || store.draft.isNotBlank())
        if (writing) Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Add it") { store.add(); rest() })
        TopBar(store, behind, nowhere, writing, { if (writing) { store.discard(); rest() } else store.compose() }, Modifier.align(Alignment.TopCenter).then(under).onSizeChanged { top = it.height })
        Column(Modifier.align(Alignment.BottomCenter).then(under).onSizeChanged { bottom = it.height }.imePadding().then(if (typing || attached) Modifier else Modifier.navigationBarsPadding()).then(if (attached) Modifier else Modifier.padding(start = if (look.grouped) 8.dp else 12.dp, end = if (look.grouped) 8.dp else 12.dp, bottom = 8.dp)), verticalArrangement = Arrangement.spacedBy(if (look.grouped) 2.dp else 8.dp)) {
            val inset = if (attached) Modifier.padding(horizontal = 8.dp) else Modifier
            Box(inset.then(if (look.grouped) Modifier.padding(bottom = 6.dp) else Modifier)) { NoticeBar(store, behind) }
            val f = store.filter
            if (store.page == Page.HOME && f.q.isEmpty() && !f.dueSoon) Composer(store, behind, inset.then(if (attached && typing) Modifier.padding(bottom = 8.dp) else Modifier), joined = look.grouped && !typing) { adding = it }
            // with the keyboard up, what you are typing gets the room
            if (!typing) TabBar(store, behind)
        }
        LayerHost(layers, behind)
        MenuHost(menus, behind)
    } }
}

/** The pages: Apple's glass bar in Liquid Glass (drag the lens along it), the engine's bottom slab in Expressive, a bar along the edge in the others. */
@Composable
private fun TabBar(store: Store, behind: LayerBackdrop) {
    val p = LocalPalette.current
    val l = LocalLook.current
    val pages = store.pages
    if (l.glass && GlassStage.panes < 3) {
        // the same bar without its lens, for the first moments
        Row(Modifier.fillMaxWidth().glass(behind, 100.dp, pane = 3).height(64.dp).padding(4.dp)) {
            for (page in pages) Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(100.dp)).background(if (page == store.page) p.fg.copy(alpha = 0.1f) else Color.Transparent), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                val ink = if (page == store.page) p.accent else p.fg
                Icon(iconOf(page), null, Modifier.size(23.dp), tint = ink); Text(page.label, style = MaterialTheme.typography.labelSmall, color = ink)
            }
        }
        return
    }
    if (l.glass) {
        key(pages) {
            val at = remember { { pages.indexOf(store.page) } }
            LiquidBottomTabs(at, { if (pages[it] != store.page) store.visit(pages[it]) }, behind, pages.size, Modifier.fillMaxWidth()) {
                for (page in pages) LiquidBottomTab({ store.visit(page) }, Modifier.semantics { selected = page == store.page }) {
                    Icon(iconOf(page), null, Modifier.size(23.dp), tint = p.fg)
                    Text(page.label, style = MaterialTheme.typography.labelSmall, color = p.fg)
                }
            }
        }
        return
    }
    val slab = if (l.grouped) Modifier.clip(RoundedCornerShape(8.dp, 8.dp, 28.dp, 28.dp)).background(l.barFill(p)) else Modifier.background(l.barFill(p)).navigationBarsPadding()
    BoxWithConstraints(Modifier.fillMaxWidth().then(slab).height(if (l.grouped) 68.dp else 60.dp)) {
        val each = maxWidth / pages.size
        val at by animateDpAsState(each * pages.indexOf(store.page), spring(dampingRatio = 0.75f, stiffness = 420f), label = "tab")
        if (l.tab == Tab.PILL) {
            // a pill between the others; at an end of the slab it takes the slab's own corners, and it turns from one into the other on the way
            val where = at / each; val last = pages.lastIndex
            val first = (1f - where).coerceIn(0f, 1f); val end = (where - (last - 1)).coerceIn(0f, 1f)
            val round = 28.dp; val top = 6.dp; val low = 22.dp
            Box(Modifier.offset(x = at).width(each).fillMaxHeight().padding(6.dp).clip(RoundedCornerShape(lerp(round, top, first), lerp(round, top, end), lerp(round, low, end), lerp(round, low, first))).background(p.ex.sc))
        }
        if (l.tab == Tab.UNDERLINE) Box(Modifier.align(Alignment.BottomStart).offset(x = at).width(each).height(3.dp).background(p.accent))
        Row(Modifier.fillMaxSize()) {
            for (page in pages) {
                val on = page == store.page
                val source = remember { MutableInteractionSource() }
                Column(Modifier.weight(1f).fillMaxHeight().squeeze(source, 0.92f).clickable(source, null, role = Role.Tab) { store.visit(page) }.semantics { selected = on }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    val ink = if (on) l.tabInk(p) else p.muted
                    val pop by animateFloatAsState(if (on && l.expressive) 1.14f else 1f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "pop")
                    Icon(iconOf(page), null, tint = ink, modifier = Modifier.size(22.dp).graphicsLayer { scaleX = pop; scaleY = pop })
                    Text(page.label, style = MaterialTheme.typography.labelSmall, fontWeight = if (on && l.expressive) FontWeight.ExtraBold else null, color = ink)
                }
            }
        }
    }
}
@Composable
fun iconOf(p: Page): ImageVector = ImageVector.vectorResource(when (p) { Page.HOME -> R.drawable.ic_l_house; Page.ARCHIVE -> R.drawable.ic_l_archive; Page.BIN -> R.drawable.ic_l_trash_2; Page.SETTINGS -> R.drawable.ic_l_settings })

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
private fun TopBar(store: Store, behind: LayerBackdrop, nowhere: FocusRequester, adding: Boolean, onAdd: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val l = LocalLook.current
    var focused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    var shown by remember { mutableStateOf(store.page) }
    LaunchedEffect(store.page) { if (shown != store.page) { shown = store.page; if (focused) nowhere.requestFocus() } }
    val here = if (store.page == Page.SETTINGS) Page.HOME else store.page
    val q = store.filter(here).q
    var text by remember(here, q) { mutableStateOf(TextFieldValue(q, TextRange(q.length))) }
    val where = when (here) { Page.ARCHIVE -> "the Archive"; Page.BIN -> "the Bin"; else -> "Home" }
    Column(modifier.statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val apart = l.glass || l.expressive
        val high = if (apart) 50.dp else 44.dp
        Row(Modifier.fillMaxWidth().then(if (apart) Modifier else Modifier.bar(behind)).then(if (l.tab == Tab.UNDERLINE) Modifier.drawBehind { drawRect(p.accent, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) } else Modifier).then(if (apart) Modifier.padding(vertical = 3.dp) else Modifier.padding(6.dp)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // the emblem fills only the middle of its drawing
            val emblem = @Composable { Box(Modifier.padding(start = 4.dp).size(34.dp), contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.ic_launcher_foreground), "TurboKeep", Modifier.requiredSize(64.dp)) } }
            if (!apart) emblem()
            val box = when { l.glass -> Modifier.height(high).glass(behind, 100.dp).padding(start = 4.dp, end = 10.dp); l.expressive -> Modifier.height(high).clip(RoundedCornerShape(100.dp)).background(p.ex.s2).padding(start = 4.dp, end = 12.dp); else -> Modifier.clip(RoundedCornerShape(minOf(l.control, 22.dp))).background(p.fg.copy(alpha = 0.08f)).padding(horizontal = 10.dp) }
            Row(Modifier.weight(1f).then(box), verticalAlignment = Alignment.CenterVertically) {
                if (apart) { emblem(); Spacer(Modifier.width(6.dp)) }
                Icon(Icons.Filled.Search, null, tint = p.muted, modifier = Modifier.size(18.dp))
                BasicTextField(
                    text, { text = it }, Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 11.dp).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = "Search $where" },
                    singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.fg), cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); nowhere.requestFocus(); store.search(text.text) }),
                    decorationBox = { field -> Box { if (text.text.isEmpty()) Text("Search $where", color = p.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1); field() } },
                )
                if (text.text.isNotEmpty()) Icon(Icons.Filled.Clear, "Clear the search", tint = p.muted, modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable { text = TextFieldValue(""); if (q.isNotEmpty()) store.search("") }.padding(4.dp).size(18.dp))
            }
            AddButton(adding, size = high, onClick = onAdd)
        }
        val offers = if (focused && WindowInsets.isImeVisible) suggestions(text.text, store.tags) else emptyList()
        if (offers.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (o in offers) Box(Modifier.bar(behind, RoundedCornerShape(minOf(l.control, 18.dp))).clickable {
                val t = text.text.substringBeforeLast(' ', "").let { if (it.isEmpty()) "" else "$it " } + o + if (o.endsWith(":")) "" else " "
                text = TextFieldValue(t, TextRange(t.length))
            }.padding(horizontal = 12.dp, vertical = 8.dp)) { Text(o, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** Type, Enter: it is on the list (or under the tag on screen). Long text becomes an item with its editor open. */
@Composable
private fun Composer(store: Store, behind: LayerBackdrop, modifier: Modifier, joined: Boolean, onFocus: (Boolean) -> Unit) {
    val ask = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(store.askFocus) { if (store.askFocus != store.gaveFocus) { store.gaveFocus = store.askFocus; withFrameNanos { }; ask.requestFocus(); keyboard?.show() } }
    val tag = store.filter.tag
    val l = LocalLook.current
    val shape = if (joined) RoundedCornerShape(28.dp, 28.dp, 8.dp, 8.dp) else null
    Column(modifier.fillMaxWidth().bar(behind, shape, pane = 2).padding(horizontal = 6.dp, vertical = 4.dp)) {
        TextField(
            store.draft,
            // the box wraps long text, so a phone keyboard's Enter arrives as a new line: one typed by itself adds, ones in pasted text stay
            { typed -> if (typed.length == store.draft.length + 1 && typed.count { it == '\n' } > store.draft.count { it == '\n' }) store.add() else store.typeDraft(typed) },
            Modifier.fillMaxWidth().focusRequester(ask).onFocusChanged { onFocus(it.isFocused) }, placeholder = { Text(if (tag.isEmpty()) "Add something…" else "Add to ${tag.substringAfterLast('.')}…") }, maxLines = 4, colors = bareField(),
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
fun NoticeBar(store: Store, behind: LayerBackdrop) {
    val p = LocalPalette.current
    val l = LocalLook.current
    AnimatedContent(store.notice, transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith fadeOut() }, label = "notice") { n ->
        if (n == null) Spacer(Modifier.fillMaxWidth())
        else if (l.glass || l.expressive) Row(Modifier.fillMaxWidth().then(if (l.glass) Modifier.glass(behind, 26.dp, thick = true) else Modifier.clip(RoundedCornerShape(26.dp)).background(p.ex.pc)).clickable { store.dismiss() }.heightIn(min = 52.dp).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(n.message, Modifier.weight(1f), color = if (l.glass) p.fg else p.ex.onPc, style = MaterialTheme.typography.bodyMedium)
            n.undo?.let { undo -> KButton("Undo", strong = true) { store.dismiss(); undo() } }
        }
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
        if (store.busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Loading(Modifier.size(32.dp)); Text("Connecting…") }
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
