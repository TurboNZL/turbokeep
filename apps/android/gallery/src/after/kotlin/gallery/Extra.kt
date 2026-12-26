package gallery
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import turbonzl.kit.*
import turbonzl.kit.R
@Composable fun Extra() { var n by remember { mutableStateOf("5") }
    var q by remember { mutableStateOf("") }
    androidx.compose.material3.OutlinedTextField(q, { q = it }, placeholder = { androidx.compose.material3.Text("Search") })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Stepper(n, "Milk", "Less", "More", null, { n = "${n.toInt() + 1}" }, { n = it }, unit = "litres")
        IconKey(R.drawable.kit_arrow_up, "Not now", enabled = false) {}; IconKey(R.drawable.kit_arrow_up, "On", on = true) {}; KButton("Empty", icon = R.drawable.kit_trash_2) {} } }
fun counted(icon: Int, label: String, n: Int) = DockItem(icon, label, n)
