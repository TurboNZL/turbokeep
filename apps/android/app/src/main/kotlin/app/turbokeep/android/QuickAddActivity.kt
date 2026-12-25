package app.turbokeep.android

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.turbokeep.android.core.Api
import app.turbokeep.android.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * A small sheet to add something without opening the app: the widget's + opens it, and so does "Share > TurboKeep" from another app (the shared text is
 * filled in). It goes on your list like anything typed in the app. It stays open until the server has it, so nothing is lost when that fails.
 */
class QuickAddActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = ServerPrefs(this)
        if (!prefs.signedIn) {
            Toast.makeText(this, "Pair TurboKeep or sign in first.", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java)); finish(); return
        }
        enableEdgeToEdge()
        val shared = if (intent.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT) else null
        // a shared page's title becomes the title and the whole text the description; otherwise the first line is the title
        val subject = if (shared != null) intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() } else null
        val palettes = readPalettes(assets.open("palettes.json").bufferedReader().use { it.readText() })
        setContent {
            KeepTheme(prefs.style, prefs.palette, prefs.follow, palettes) {
                var text by remember { mutableStateOf(shared ?: "") }
                var busy by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf<String?>(null) }
                val ask = remember { FocusRequester() }
                LaunchedEffect(Unit) { ask.requestFocus() }
                fun add() {
                    val t = text.trim()
                    busy = true; error = null
                    lifecycleScope.launch {
                        try {
                            val fields = if (subject != null) JSONObject().put("title", subject.take(150)).put("text", t) else JSONObject().put("title", t.lineSequence().first().take(150)).put("text", t.lineSequence().first().drop(150) + t.substringAfter('\n', "").let { if (it.isEmpty()) "" else it.trim() })
                            Api(prefs.serverUrl, prefs.token, prefs.cfId, prefs.cfSecret).create(fields.put("onList", true))
                            Toast.makeText(applicationContext, "Added to your list", Toast.LENGTH_SHORT).show()
                            TasksWidgetProvider.refreshInBackground(applicationContext); finish()
                        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Could not add that"; busy = false }
                    }
                }
                Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { finish() }.safeDrawingPadding().padding(10.dp), contentAlignment = Alignment.BottomCenter) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(LocalLook.current.bar)).background(LocalLook.current.menuFill(LocalPalette.current)).then(if (LocalLook.current.glass) Modifier.rim(LocalPalette.current.dark, RoundedCornerShape(LocalLook.current.bar)) else Modifier).clickable(remember { MutableInteractionSource() }, null) {}.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (shared != null) "Save to TurboKeep" else "Add to TurboKeep", style = MaterialTheme.typography.titleLarge)
                        if (subject != null) Text(subject, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        KField(text, { text = it }, "Add something", Modifier.heightIn(max = 260.dp).focusRequester(ask), single = false, keys = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                        if (subject == null) Small("The first line is the title, the rest is the description.")
                        error?.let { Small("Not saved: $it", LocalPalette.current.bad) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KButton("Cancel", Modifier.weight(1f)) { finish() }
                            KButton(if (busy) "Saving…" else "Add", Modifier.weight(1f), strong = true, enabled = !busy && text.isNotBlank()) { add() }
                        }
                    }
                }
            }
        }
    }
}
