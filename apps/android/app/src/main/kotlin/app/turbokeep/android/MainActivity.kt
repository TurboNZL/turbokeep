package app.turbokeep.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.turbokeep.android.ui.App
import app.turbokeep.android.ui.Store
import app.turbokeep.android.update.AppUpdater
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

/** The app's one window (ui/App.kt). It can be opened on a note or a settings tab (the widgets do), and by a pairing link. */
class MainActivity : ComponentActivity() {
    private val store: Store by viewModels()
    private var seen = false
    private val scanner = registerForActivityResult(ScanContract()) { r -> r.contents?.let(store::scanned) }

    /** the camera, for the code of Settings > This app > Pair a phone */
    fun scan() = scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(false).setPrompt("Point at the code on your computer"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) follow(intent)
        setContent { App(store) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); follow(intent) }

    private fun follow(intent: Intent) {
        val link = intent.dataString
        if (intent.action == Intent.ACTION_VIEW && link?.startsWith("turbokeep://pair") == true) store.askToPair(link)
        else intent.getStringExtra(EXTRA_PATH)?.let(store::route)
    }

    override fun onStart() {
        super.onStart()
        // look for a new version when the app opens, at most every 6 hours
        if (System.currentTimeMillis() - ServerPrefs(this).lastUpdateCheck > 6 * 3600_000L) AppUpdater.check(this)
    }

    // a change made elsewhere shows when you come back
    override fun onResume() { super.onResume(); if (seen) store.refresh(); seen = true }
    override fun onStop() { store.flush(); TasksWidgetProvider.refreshAll(this); super.onStop() }

    companion object {
        /** where to open: `/home/<note>`, `/home/<note>?send=1` (with the tag picker ready) or `/settings?tab=app` */
        const val EXTRA_PATH = "path"
    }
}
