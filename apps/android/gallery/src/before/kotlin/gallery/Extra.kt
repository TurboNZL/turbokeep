package gallery
import androidx.compose.runtime.Composable
import turbonzl.kit.DockItem
@Composable fun Extra() {}
fun counted(icon: Int, label: String, n: Int) = DockItem(icon, label)
