package app.turbokeep.android

import android.content.Context

/**
 * What the app remembers on this phone: the server's address, the API token and the Cloudflare Access service token (the app, the widgets and quick add all
 * use them), the look, and each widget's choices.
 */
class ServerPrefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("turbokeep", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = p.getString("serverUrl", "") ?: ""
        set(v) { p.edit().putString("serverUrl", v.trim().trimEnd('/')).apply() }
    var token: String
        get() = p.getString("token", "") ?: ""
        set(v) { p.edit().putString("token", v.trim()).apply() }
    /** a Cloudflare Access service token (CF-Access-Client-Id / -Secret) for the widget, when the server sits behind Cloudflare Access; blank when none */
    var cfId: String
        get() = p.getString("cfId", "") ?: ""
        set(v) { p.edit().putString("cfId", v.trim()).apply() }
    var cfSecret: String
        get() = p.getString("cfSecret", "") ?: ""
        set(v) { p.edit().putString("cfSecret", v.trim()).apply() }
    /** the headers that let a request through Cloudflare Access (empty when no service token is set) */
    fun accessHeaders(): Map<String, String> = if (cfId.isNotEmpty() && cfSecret.isNotEmpty()) mapOf("CF-Access-Client-Id" to cfId, "CF-Access-Client-Secret" to cfSecret) else emptyMap()
    /** a GitHub token with read access, only needed while the repository is private */
    var updateToken: String
        get() = p.getString("updateToken", "") ?: ""
        set(v) { p.edit().putString("updateToken", v.trim()).apply() }
    var lastUpdateCheck: Long
        get() = p.getLong("lastUpdateCheck", 0L)
        set(v) { p.edit().putLong("lastUpdateCheck", v).apply() }

    /** the app's look: a UI style, and a palette. "" = never chosen */
    var style: String
        get() = p.getString("style", "") ?: ""
        set(v) { p.edit().putString("style", v).apply() }
    var palette: String
        get() = p.getString("palette", "") ?: ""
        set(v) { p.edit().putString("palette", v).apply() }
    /** wear the palette's light or dark twin, whichever the phone is in */
    var follow: Boolean
        get() = p.getBoolean("follow", false)
        set(v) { p.edit().putBoolean("follow", v).apply() }
    /** the order each page and tag was given (JSON: sort key -> order), where tasks also show under their tags, the order of the pages, the note font */
    var sorts: String
        get() = p.getString("sorts", "{}") ?: "{}"
        set(v) { p.edit().putString("sorts", v).apply() }
    var tasksInTags: String
        get() = p.getString("tasksInTags", "NEVER") ?: "NEVER"
        set(v) { p.edit().putString("tasksInTags", v).apply() }
    var pages: String
        get() = p.getString("pages", "") ?: ""
        set(v) { p.edit().putString("pages", v).apply() }
    var monoNotes: Boolean
        get() = p.getBoolean("monoNotes", false)
        set(v) { p.edit().putBoolean("monoNotes", v).apply() }

    /** what swiping an item to the right and to the left does (core/Model.kt, Swipe) */
    var swipeRight: String
        get() = p.getString("swipeRight", "ARCHIVE") ?: "ARCHIVE"
        set(v) { p.edit().putString("swipeRight", v).apply() }
    var swipeLeft: String
        get() = p.getString("swipeLeft", "BIN") ?: "BIN"
        set(v) { p.edit().putString("swipeLeft", v).apply() }

    /** the widgets' look (shared by all of them): text size (1 = normal, down to 0.5), the space between items in dp (below 0 the items sit tighter than their normal padding), and the order ("manual" = the same order as in the app) */
    var widgetZoom: Float
        get() = p.getFloat("widgetZoom", 1f)
        set(v) { p.edit().putFloat("widgetZoom", v.coerceIn(0.5f, 2.0f)).apply() }
    var widgetSpacing: Int
        get() = p.getInt("widgetSpacing", 2)
        set(v) { p.edit().putInt("widgetSpacing", v.coerceIn(-10, 20)).apply() }
    var widgetSort: String
        get() = p.getString("widgetSort", "manual") ?: "manual"
        set(v) { p.edit().putString("widgetSort", v).apply() }
    /** the widget's open button shows the widget settings first (on by default); off: it opens the app straight away (the settings stay one long-press away: Reconfigure) */
    var openShowsSettings: Boolean
        get() = p.getBoolean("openShowsSettings", true)
        set(v) { p.edit().putBoolean("openShowsSettings", v).apply() }
    /** the size of the round buttons floating over the widgets' corners, in dp (Android 12 and later can resize them), and whether items show their tags (off by default) */
    var widgetButton: Int
        get() = p.getInt("widgetButton", 40)
        set(v) { p.edit().putInt("widgetButton", v.coerceIn(24, 56)).apply() }
    var widgetShowTags: Boolean
        get() = p.getBoolean("widgetShowTags", false)
        set(v) { p.edit().putBoolean("widgetShowTags", v).apply() }
    /** the widgets' colours (WidgetTheme): theme, accent, background opacity in percent, corner style, and whether items are outlined */
    var widgetTheme: String
        get() = p.getString("widgetTheme", "app") ?: "app"
        set(v) { p.edit().putString("widgetTheme", v).apply() }
    var widgetAccent: String
        get() = p.getString("widgetAccent", "theme") ?: "theme"
        set(v) { p.edit().putString("widgetAccent", v).apply() }
    /** the font: "app" (the app's own UI style) or an engine style id; and the look the app is wearing (JSON, see WidgetTheme.parseAppLook) */
    var widgetFont: String
        get() = p.getString("widgetFont", "app") ?: "app"
        set(v) { p.edit().putString("widgetFont", v).apply() }
    var appLook: String
        get() = p.getString("appLook", "") ?: ""
        set(v) { p.edit().putString("appLook", v).apply() }
    var widgetOpacity: Int
        get() = p.getInt("widgetOpacity", 93)
        set(v) { p.edit().putInt("widgetOpacity", v.coerceIn(0, 100)).apply() }
    var widgetCorners: String
        get() = p.getString("widgetCorners", "md") ?: "md"
        set(v) { p.edit().putString("widgetCorners", v).apply() }
    var widgetOutline: Boolean
        get() = p.getBoolean("widgetOutline", true)
        set(v) { p.edit().putBoolean("widgetOutline", v).apply() }
    /** a refresh is running: the widgets show a spinner instead of the refresh arrow */
    var refreshing: Boolean
        get() = p.getBoolean("refreshing", false)
        set(v) { p.edit().putBoolean("refreshing", v).apply() }

    /** per list widget: which tag it shows ("" = your tasks) and the item it has opened up to fill the whole widget (blank when none) */
    fun widgetTag(id: Int): String = p.getString("widgetTag_$id", "") ?: ""
    fun setWidgetTag(id: Int, tag: String) { p.edit().putString("widgetTag_$id", tag).apply() }
    fun widgetOpen(id: Int): String = p.getString("widgetOpen_$id", "") ?: ""
    fun setWidgetOpen(id: Int, itemId: String) { p.edit().putString("widgetOpen_$id", itemId).apply() }
    /** the last list the server sent for a tag ("" = tasks): null until it was asked once. The widget draws from it at once (and while offline); a refresh only replaces it */
    fun cache(tag: String): String? = p.getString("widgetCache:$tag", null)
    fun setCache(tag: String, json: String) { p.edit().putString("widgetCache:$tag", json).apply() }
    fun cacheKeys(): List<String> = p.all.keys.filter { it.startsWith("widgetCache:") }.map { it.removePrefix("widgetCache:") }

    /** per one-note widget: which note it shows, and the last copy of that note */
    fun noteOf(id: Int): String = p.getString("noteWidget_$id", "") ?: ""
    fun setNoteOf(id: Int, noteId: String) { p.edit().putString("noteWidget_$id", noteId).apply() }
    fun noteCache(noteId: String): String? = p.getString("noteCache:$noteId", null)
    fun setNoteCache(noteId: String, json: String) { p.edit().putString("noteCache:$noteId", json).apply() }

    /** a widget was removed from the home screen */
    fun forgetWidget(id: Int) { p.edit().remove("widgetTag_$id").remove("widgetOpen_$id").remove("noteWidget_$id").apply() }

    val configured get() = serverUrl.isNotEmpty()
    val signedIn get() = configured && token.isNotEmpty()
}
