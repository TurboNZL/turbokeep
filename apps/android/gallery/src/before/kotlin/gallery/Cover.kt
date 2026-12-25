package gallery
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.DrawScope
@Composable fun Modifier.cover(key: String, draw: DrawScope.() -> Unit) = drawBehind(draw)
