@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)

// The window: search and New along the top, the page, the add box and the four pages along the bottom, and the open note growing out of its card.
package app.turbokeep.android.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import app.turbokeep.android.MainActivity
import app.turbokeep.android.R
import app.turbokeep.android.core.Fix
import app.turbokeep.android.core.Page
import app.turbokeep.android.core.Tag
import app.turbokeep.android.core.codeProblem
import turbonzl.kit.*
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

@Composable
fun App(store: Store) {
    val chosen = remember(store.connected) { store.prefs.style.ifEmpty { null } }
    val tour = rememberTour(chosen, first = store.style) // until somebody has chosen a look, the first screen shows them all
    var worn by remember { mutableStateOf<Pair<Palette, Look>?>(null) }
    LaunchedEffect(worn, store.connected) { if (store.connected) worn?.let { store.wear(it.first, it.second) } }
    KitTheme(if (store.connected) store.style else tour.style, store.palette, store.follow, store.palettes, { p, l -> worn = p to l }) {
        Box(Modifier.fillMaxSize().background(LocalPalette.current.bg)) {
            if (!store.connected) First(store, tour) else { Main(store); PairAsk(store) }
        }
    }
}

/** A link can come from anywhere, so it is asked about; it says where it leads. */
@Composable
private fun PairAsk(store: Store) {
    val p = store.pairing ?: return
    Ask(onDismiss = { store.pairing = null }, title = "Connect this phone?", icon = R.drawable.ic_l_link_2, confirm = { KButton("Connect", strong = true) { store.pair(p) } }) {
        Text("It will connect to ${p.url}. Only say yes if you made this code yourself." + if (store.connected) " It replaces the connection this phone has now." else "")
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
            if (!typing) Dock(store.pages.map { DockItem(iconOf(it), it.label) }, store.pages.indexOf(store.page), behind) { store.visit(store.pages[it]) }
        }
        LayerHost(layers, behind)
        MenuHost(menus, behind)
    } }
}

fun iconOf(p: Page): Int = when (p) { Page.HOME -> R.drawable.ic_l_house; Page.ARCHIVE -> R.drawable.ic_l_archive; Page.BIN -> R.drawable.ic_l_trash_2; Page.SETTINGS -> R.drawable.ic_l_settings }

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
        // the emblem fills only the middle of its drawing
        SearchBar(text, { text = it }, "Search $where", "Clear the search", behind, onFocus = { focused = it }, onSearch = { keyboard?.hide(); nowhere.requestFocus(); store.search(text.text) }, onClear = { if (q.isNotEmpty()) store.search("") },
            emblem = { Image(painterResource(R.drawable.ic_launcher_foreground), "TurboKeep", Modifier.requiredSize(64.dp)) }) { high -> AddButton(adding, if (adding) "Stop adding" else "New", size = high, onClick = onAdd) }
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

private val THINGS = listOf(R.drawable.ic_l_list_checks, R.drawable.ic_l_shopping_cart, R.drawable.ic_l_calendar_clock, R.drawable.ic_l_book_open, R.drawable.ic_l_tags, R.drawable.ic_l_pin, R.drawable.ic_l_pencil, R.drawable.ic_l_archive).map { Thing(it) }
private const val MAKE = "Open Settings, then This app, and press Make a code."
private val HOW = listOf(How(HowPicture.APP, "Open TurboKeep on your computer."), How(HowPicture.MENU, MAKE), How(HowPicture.CODE, "Point this phone at the picture it shows."))

/** The first screen; the kit draws it. An address and a password are for the few, behind "Other ways to connect". */
@Composable
private fun First(store: Store, tour: Tour) {
    val behind = rememberLayerBackdrop()
    val layers = remember { Layers() }
    val activity = LocalActivity.current as? MainActivity
    val scan = { activity?.scan(); Unit }
    if (LocalLook.current.glass) LaunchedEffect(Unit) { GlassStage.open() }
    val words = remember(store.turnedOut) {
        if (store.turnedOut) ConnectWords("TurboKeep", title = "Welcome back", line = "This phone was signed out. Make a new code in TurboKeep on your computer.", how = HOW)
        else ConnectWords("TurboKeep", line = "Open TurboKeep on your computer and make a code for this phone.", how = HOW)
    }
    val state = remember(store.failure, store.busy, store.joined) {
        val f = store.failure
        when {
            store.joined -> Joining.Done("Your list")
            store.busy -> Joining.Working()
            f != null -> Joining.Failed(f.why, f.fix.label, f.detail) { when (f.fix) { Fix.AGAIN -> store.tryAgain(); Fix.SCAN -> { store.startAgain(); scan() }; Fix.START -> store.startAgain() } }
            else -> Joining.Welcome
        }
    }
    // kept here: a sign-in that failed closes the sheet, and nobody wants to type it all again
    val before = store.prefs
    var url by remember { mutableStateOf(before.serverUrl) }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var access by remember { mutableStateOf(before.cfId.isNotEmpty()) }
    var cfId by remember { mutableStateOf(before.cfId) }
    var cfSecret by remember { mutableStateOf(before.cfSecret) }
    CompositionLocalProvider(LocalLayers provides layers) { Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (layers.all.any { !it.leaving }) Modifier.clearAndSetSemantics { } else Modifier).layerBackdrop(behind)) {
            ConnectPage(words, state, THINGS, scan = scan, code = { typed -> codeProblem(typed).also { if (it == null) store.scanned(typed) } }, copy = store::copy, back = store::startAgain, opened = { store.enter(tour.style) }, tour = tour, other = {
                KField(url, { url = it }, "Address", keys = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                KField(user, { user = it }, "Username", keys = KeyboardOptions(autoCorrectEnabled = false))
                KField(password, { password = it }, "Password", hide = PasswordVisualTransformation(), keys = KeyboardOptions(keyboardType = KeyboardType.Password))
                Toggle("Behind Cloudflare Access", access) { access = it }
                if (access) {
                    KField(cfId, { cfId = it }, "Service token: Client ID", keys = KeyboardOptions(autoCorrectEnabled = false))
                    KField(cfSecret, { cfSecret = it }, "Service token: Client secret", hide = PasswordVisualTransformation(), keys = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
                KButton("Sign in", Modifier.fillMaxWidth(), strong = true, enabled = url.isNotBlank() && user.isNotBlank() && password.isNotEmpty()) { store.signIn(url, user, password, if (access) cfId else "", if (access) cfSecret else "") }
            }) { size ->
                // the emblem fills only the middle of its drawing
                Box(Modifier.size(size), contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.ic_launcher_foreground), "TurboKeep", Modifier.requiredSize(size * (108f / 55f))) }
            }
        }
        PairAsk(store)
        LayerHost(layers, behind)
    } }
}
