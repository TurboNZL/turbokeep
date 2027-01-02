package app.turbokeep

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import turbonzl.kit.paint.Frame
import turbonzl.kit.paint.Host
import turbonzl.kit.paint.Kitchen
import turbonzl.kit.paint.Wearing

// one core for the process, and one host of it
private var shared: Model? = null
private fun model(app: Application) = shared ?: Model(app).also { shared = it }

class MainActivity : ComponentActivity() {
    private val model by lazy { model(application) }
    private val scanner = registerForActivityResult(ScanContract()) { r -> r.contents?.let { model.act("code", it) } }
    fun scan() = scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(false).setPrompt(""))

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved); enableEdgeToEdge(); model.activity = this
        if (saved == null) follow(intent)
        val kitchen = Kitchen(model.words, icon = { ICONS[it] }, wearing = { Wearing(model.style, model.palette, model.follow, model.palettes) }, photo = { _, _ -> })
        val host = Host(kitchen, send = model::use, back = { model.act("back") }, visit = { model.act("tab", it) }, hush = model::hush, wrong = model::wrong) { size ->
            // the emblem fills only the middle of its drawing
            Box(Modifier.size(size), contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(size * (108f / 55f))) }
        }
        setContent { Frame(model.window, model.said, host, model.firstStyle) }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); follow(i) }
    private fun follow(i: Intent) { if (i.action == Intent.ACTION_VIEW) i.dataString?.let { model.ask("link", json("text" to it)) } }
    private var left = false
    override fun onStart() { super.onStart(); if (left) { left = false; model.ask("wake") } }
    override fun onStop() { left = true; model.ask("flush"); super.onStop() }
    override fun onDestroy() { if (model.activity === this) model.activity = null; super.onDestroy() }
}
