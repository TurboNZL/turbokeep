@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)

package nz.turbo.keep.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import nz.turbo.keep.Store
import nz.turbo.keep.Style

@Composable
fun App(store: Store) {
    KeepTheme(store) {
        val p = LocalPalette.current
        CompositionLocalProvider(LocalContentColor provides p.fg) {
            Box(Modifier.fillMaxSize().background(p.bg)) {
                if (!store.connected) Connect(store) else Main(store)
            }
        }
    }
}

/** A soft wash of the accent, so that glass has something to bend. */
@Composable
fun Modifier.wash(): Modifier {
    val p = LocalPalette.current
    return background(p.bg).background(Brush.radialGradient(listOf(p.accent.copy(alpha = if (LocalStyle.current == Style.LIQUID) 0.30f else 0.10f), p.bg.copy(alpha = 0f)), radius = 1300f))
}

/** The list, and the open note growing out of its card. */
@Composable
private fun Main(store: Store) {
    BackHandler(store.open != null) { store.close() }
    SharedTransitionLayout {
        AnimatedContent(
            targetState = store.open, contentKey = { it?.id }, label = "open",
            transitionSpec = { fadeIn(spring(stiffness = 500f)) togetherWith fadeOut(spring(stiffness = 500f)) },
        ) { open ->
            if (open == null) Home(store, this@SharedTransitionLayout, this@AnimatedContent)
            else Editor(store, open, this@SharedTransitionLayout, this@AnimatedContent)
        }
    }
}

@Composable
private fun Connect(store: Store) {
    var code by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var access by remember { mutableStateOf(false) }
    var cfId by remember { mutableStateOf("") }
    var cfSecret by remember { mutableStateOf("") }
    val field = Modifier.fillMaxWidth()
    Column(Modifier.fillMaxSize().wash().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Connect to TurboKeep", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(code, { code = it }, field, label = { Text("Pairing code (KEEP1-…)") }, maxLines = 4)
        Text("In TurboKeep in your browser: Settings > This app > Pair a phone.", style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.muted)
        Button(onClick = { store.pair(code) }, modifier = field, enabled = code.isNotBlank() && !store.busy, shapes = ButtonDefaults.shapes()) { Text("Pair") }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        OutlinedTextField(url, { url = it }, field, label = { Text("Server address") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        OutlinedTextField(user, { user = it }, field, label = { Text("Username") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        OutlinedTextField(password, { password = it }, field, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        TextButton(onClick = { access = !access }) { Text(if (access) "No Cloudflare Access" else "Behind Cloudflare Access?") }
        if (access) {
            OutlinedTextField(cfId, { cfId = it }, field, label = { Text("CF-Access-Client-Id") }, singleLine = true)
            OutlinedTextField(cfSecret, { cfSecret = it }, field, label = { Text("CF-Access-Client-Secret") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        }
        Button(onClick = { store.signIn(url, user, password, cfId, cfSecret) }, modifier = field, enabled = url.isNotBlank() && user.isNotBlank() && password.isNotEmpty() && !store.busy, shapes = ButtonDefaults.shapes()) { Text("Sign in") }
        if (store.busy) LoadingIndicator()
        store.connectError?.let { Text(it, color = LocalPalette.current.bad) }
    }
}
