package gallery
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import turbonzl.kit.*
import turbonzl.kit.R

private fun DrawScope.picture(bright: Boolean) {
    val w = size.width; val h = size.height
    val c = if (bright) listOf(0xFFFFF3C4, 0xFFFFC94D, 0xFFFF7A59, 0xFFFFFFFF, 0xFF6FD6E8, 0xFFFF9EC4) else listOf(0xFF05070F, 0xFF101C3A, 0xFF5A1E6E, 0xFF0E5E6F, 0xFFB3324A, 0xFF1C2A55)
    drawRect(Brush.linearGradient(listOf(Color(c[0]), Color(c[1])), Offset.Zero, Offset(w, h)))
    drawCircle(Color(c[2]), w * 0.34f, Offset(w * 0.80f, h * 0.17f))
    drawCircle(Color(c[3]), w * 0.20f, Offset(w * 0.20f, h * 0.30f))
    drawPath(Path().apply { moveTo(0f, h * 0.52f); cubicTo(w * 0.3f, h * 0.40f, w * 0.6f, h * 0.62f, w, h * 0.46f); lineTo(w, h * 0.62f); cubicTo(w * 0.6f, h * 0.76f, w * 0.3f, h * 0.56f, 0f, h * 0.66f); close() }, Color(c[4]))
    drawCircle(Color(c[5]), w * 0.42f, Offset(w * 0.25f, h * 0.92f))
    for (i in 0..5) drawLine(Color(c[3]), Offset(w * (0.5f + i * 0.09f), h * 0.70f), Offset(w * (0.7f + i * 0.09f), h * 0.98f), w * 0.018f)
}

class Main : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        val what = intent.getStringExtra("cover") ?: "lights"; val list = intent.hasExtra("list")
        val palettes = readPalettes(assets.open("palettes.json").bufferedReader().use { it.readText() })
        setContent { KitTheme(styleOf(intent.getStringExtra("connect"), intent.getStringExtra("style") ?: "liquid"), intent.getStringExtra("palette") ?: "purple", false, palettes) {
            val p = LocalPalette.current
            val behind = rememberLayerBackdrop(); val menus = remember { Menus() }; val layers = remember { Layers() }
            var spot by remember { mutableIntStateOf(intent.getIntExtra("spot", 0)) }
            LaunchedEffect(Unit) { GlassStage.open() }
            val items = listOf("Play next" to null, "Add to playlist" to null, "Go to album" to null, "Share" to null, "Download" to null, "Remove" to null).mapIndexed { i, (l, _) -> MenuItem(l, bad = i == 5, on = i == 1, group = i == 3) { } }
            CompositionLocalProvider(LocalMenus provides menus, LocalLayers provides layers) { Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().layerBackdrop(behind).then(if (what == "lights") Modifier.wash() else Modifier.cover(what) { picture(what == "bright") })) {
                    if (intent.hasExtra("connect")) Joins(intent.getStringExtra("connect")!!) else if (list) LazyColumn(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(200) { i -> Row(Modifier.fillMaxWidth().card().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("Song $i", Modifier.weight(1f)); Chip("Rock", false) {}; IconKey(R.drawable.kit_arrow_up, "Up") {}; IconKey(R.drawable.kit_trash_2, "Remove") {} } }
                    } else Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Library", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium); OrderPill("My order", true, items, "Change the order", "Turn round") { } }
                        Segments(listOf(Seg("Songs", true) {}, Seg("Albums", false) {}, Seg("Artists", false) {}))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Rock", false) {}; Chip("Electronic", true) {}; Chip("Jazz", false) {}; Chip("Folk", false) {} }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { IconKey(R.drawable.kit_arrow_up, "Up", size = 52.dp) {}; IconKey(R.drawable.kit_trash_2, "Bin", size = 52.dp) {}; KButton("Shuffle") {}; KButton("Play all", strong = true) {} }
                        Extra()
                        for (i in 1..4) Row(Modifier.fillMaxWidth().card().padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("A song with a name $i"); Small("Some artist") }; IconKey(R.drawable.kit_arrow_up, "Up") {} }
                    }
                }
                if (!intent.hasExtra("connect")) Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)) { Dock(listOf(counted(R.drawable.kit_trash_2, "Home", 5), counted(R.drawable.kit_arrow_up, "Library", 12), counted(R.drawable.kit_arrow_left, "Queue", 120), counted(R.drawable.kit_trash_2, "Settings", 3)), spot, behind) { android.util.Log.i("DOCK", "visit $it"); spot = it } }
                LayerHost(layers, behind); MenuHost(menus, behind)
            } }
        } }
    }
}
