package gallery
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import turbonzl.kit.ground
@Composable fun Modifier.cover(key: String, draw: DrawScope.() -> Unit) = ground(key, draw = draw)
