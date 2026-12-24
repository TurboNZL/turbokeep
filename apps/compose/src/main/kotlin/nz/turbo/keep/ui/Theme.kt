@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package nz.turbo.keep.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import nz.turbo.keep.Store
import nz.turbo.keep.Style
import org.json.JSONArray

data class Palette(val id: String, val label: String, val dark: Boolean, val bg: Color, val surface: Color, val raised: Color, val line: Color, val fg: Color, val muted: Color, val accent: Color, val accentInk: Color, val good: Color, val bad: Color, val warn: Color)

fun hex(s: String): Color = runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrDefault(Color.Gray)

/** The engine's palettes (assets/palettes.json, made by scripts/gen-compose-palettes.mjs). */
fun readPalettes(json: String): List<Palette> = JSONArray(json).let { a ->
    List(a.length()) {
        val o = a.getJSONObject(it)
        fun c(k: String) = hex(o.getString(k))
        Palette(o.getString("id"), o.getString("label"), o.getBoolean("dark"), c("bg"), c("surface"), c("raised"), c("line"), c("fg"), c("muted"), c("accent"), c("accent-fg"), c("good"), c("bad"), c("warn"))
    }
}

val LocalPalette = staticCompositionLocalOf<Palette> { error("no palette") }
val LocalStyle = staticCompositionLocalOf { Style.LIQUID }
val LocalPalettes = staticCompositionLocalOf<List<Palette>> { emptyList() }

@Composable
fun KeepTheme(store: Store, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val all = remember { readPalettes(context.assets.open("palettes.json").bufferedReader().readText()) }
    val systemDark = isSystemInDarkTheme()
    val p = all.firstOrNull { it.id == store.palette } ?: all.first { it.id == if (systemDark) "purple" else "purple-light" }
    val view = LocalView.current
    SideEffect {
        (context as? android.app.Activity)?.window?.let { WindowCompat.getInsetsController(it, view).apply { isAppearanceLightStatusBars = !p.dark; isAppearanceLightNavigationBars = !p.dark } }
    }
    val liquid = store.style == Style.LIQUID
    fun tint(amount: Float) = p.accent.copy(alpha = amount).compositeOver(p.surface)
    val scheme = (if (p.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.accentInk, primaryContainer = tint(0.32f), onPrimaryContainer = p.fg,
        secondaryContainer = tint(0.18f), onSecondaryContainer = p.fg, tertiaryContainer = tint(0.42f), onTertiaryContainer = p.fg,
        background = p.bg, onBackground = p.fg, surface = p.bg, onSurface = p.fg, onSurfaceVariant = p.muted,
        surfaceContainerLowest = p.bg, surfaceContainerLow = p.surface, surfaceContainer = p.surface, surfaceContainerHigh = p.raised, surfaceContainerHighest = p.raised,
        outline = p.muted.copy(alpha = 0.6f), outlineVariant = p.line, error = p.bad,
    )
    // Expressive wears the phone's Roboto; Liquid Glass wears Inter (the web one wears Geist, which has no TTF here)
    val family = remember(liquid) { if (liquid) FontFamily(Font("Inter-Regular.ttf", context.assets), Font("Inter-SemiBold.ttf", context.assets, FontWeight.SemiBold), Font("Inter-SemiBold.ttf", context.assets, FontWeight.Bold)) else FontFamily.Default }
    val t = Typography()
    val type = t.copy(
        headlineMedium = t.headlineMedium.copy(fontFamily = family, fontWeight = FontWeight.Bold), headlineSmall = t.headlineSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.SemiBold), titleMedium = t.titleMedium.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.copy(fontFamily = family), bodyMedium = t.bodyMedium.copy(fontFamily = family), bodySmall = t.bodySmall.copy(fontFamily = family),
        labelLarge = t.labelLarge.copy(fontFamily = family), labelMedium = t.labelMedium.copy(fontFamily = family), labelSmall = t.labelSmall.copy(fontFamily = family),
    )
    CompositionLocalProvider(LocalPalette provides p, LocalStyle provides store.style, LocalPalettes provides all) {
        MaterialExpressiveTheme(colorScheme = scheme, typography = type, motionScheme = MotionScheme.expressive(), content = content)
    }
}
