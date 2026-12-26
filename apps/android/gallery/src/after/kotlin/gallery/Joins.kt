package gallery
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import turbonzl.kit.*
private var tour: Tour? = null
@Composable fun styleOf(step: String?, style: String): String { if (step != "tour") return style; val t = rememberTour(null, each = 3f); tour = t; return t.style }
@Composable fun Joins(step: String) {
    var state by remember { mutableStateOf<Joining>(when (step) { "working" -> Joining.Working("Your kitchen"); "done" -> Joining.Working("Your kitchen"); "failed" -> Joining.Failed("Your kitchen didn't answer. Is this phone on the wifi at home?", "Try again", "GET https://pantry.example/api/me: no answer after 10 s") {}; else -> Joining.Welcome }) }
    if (step == "done") LaunchedEffect(Unit) { kotlinx.coroutines.delay(3000); state = Joining.Done("Your kitchen") }
    ConnectPage(ConnectWords("TurboPantry"), state, listOf(R.drawable.g_chef_hat, R.drawable.g_shopping_cart, R.drawable.g_refrigerator, R.drawable.g_book_open, R.drawable.g_timer, R.drawable.g_store, R.drawable.g_package, R.drawable.g_clipboard_list).map { Thing(it) },
        scan = {}, code = { "That is not a TurboPantry code. They start with TP1." }, copy = {}, back = {}, opened = {}, tour = tour, other = { KField("", {}, "Address"); KField("", {}, "Access token"); KButton("Sign in", Modifier.fillMaxWidth()) {} }) { size ->
        // the emblem fills only the middle of its drawing
        Box(Modifier.size(size), contentAlignment = Alignment.Center) { Image(painterResource(R.drawable.g_emblem), "TurboPantry", Modifier.requiredSize(size * (108f / 55f))) }
    }
}
