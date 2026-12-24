// Liquid Glass for Compose: what is behind a bar, drawn again inside it, blurred and bent at the edges (the shader from the turboui try-outs).
package app.turbokeep.android.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlin.math.roundToInt

private const val GLASS = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float unit;
uniform float fill;
uniform float3 surface;

half4 main(float2 p) {
    float2 half_ = size * 0.5;
    float2 q = p - half_;
    float2 d = abs(q) - half_ + radius;
    float outside = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - radius;
    float2 n = (d.x > 0.0 && d.y > 0.0) ? normalize(d) : (d.x > d.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    n *= sign(q);
    float depth = -outside;
    float bezel = clamp(min(size.x, size.y) * 0.3, 8.0 * unit, 28.0 * unit);
    float2 shift = float2(0.0);
    if (depth < bezel) { float t = 1.0 - depth / bezel; shift = -n * t * t * bezel * 0.55; }
    half4 c = content.eval(p + shift);
    half grey = dot(c.rgb, half3(0.2126, 0.7152, 0.0722));
    half3 g = mix(half3(grey), c.rgb, 1.7) * 1.05;
    g = mix(g, half3(surface), fill);
    float facing = dot(n, normalize(float2(-0.62, -0.78)));
    float lobe = 0.1 + 0.9 * pow(max(facing, 0.0), 1.6) + 0.5 * pow(max(-facing, 0.0), 1.6);
    float e = depth / unit;
    float line = exp(-(e / 1.05) * (e / 1.05)) + 0.16 * exp(-(e / 5.0) * (e / 5.0));
    g = mix(g, half3(1.0), clamp(line * lobe, 0.0, 1.0));
    return half4(g, 1.0);
}
"""

private fun effect(width: Float, height: Float, radius: Float, unit: Float, fill: Float, surface: Color): androidx.compose.ui.graphics.RenderEffect? {
    // runtime shaders arrived in Android 13
    if (Build.VERSION.SDK_INT < 33) return null
    val shader = RuntimeShader(GLASS)
    shader.setFloatUniform("size", width, height)
    shader.setFloatUniform("radius", radius)
    shader.setFloatUniform("unit", unit)
    shader.setFloatUniform("fill", fill)
    shader.setFloatUniform("surface", surface.red, surface.green, surface.blue)
    val soft = RenderEffect.createBlurEffect(7 * unit, 7 * unit, Shader.TileMode.CLAMP)
    return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), soft).asComposeRenderEffect()
}

/** Records what this draws, for [glass] bars on top of it. */
fun Modifier.behindGlass(layer: GraphicsLayer): Modifier = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

/** A pane of glass over whatever [behind] recorded. */
@Composable
fun Modifier.glass(behind: GraphicsLayer, radius: Dp = 28.dp): Modifier {
    val own = rememberGraphicsLayer()
    var at by remember { mutableStateOf(Offset.Zero) }
    val p = LocalPalette.current
    val shape = RoundedCornerShape(radius)
    return onGloballyPositioned { at = it.positionInRoot() }.clip(shape).drawWithContent {
        own.record(IntSize(size.width.roundToInt(), size.height.roundToInt())) {
            drawRect(p.bg)
            translate(-at.x, -at.y) { drawLayer(behind) }
        }
        val glass = effect(size.width, size.height, minOf(radius.toPx(), size.minDimension / 2), 1.dp.toPx(), if (p.dark) 0.34f else 0.46f, p.surface)
        own.renderEffect = glass
        drawLayer(own)
        if (glass == null) drawRect(p.surface.copy(alpha = 0.82f))
        drawContent()
    }
}

/** The thin lit edge of a card. */
fun Modifier.rim(dark: Boolean, shape: Shape): Modifier = border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) 0.22f else 0.9f), Color.White.copy(alpha = if (dark) 0.04f else 0.3f))), shape)

/** A floating bar: glass in Liquid Glass, else the style's own fill. */
@Composable
fun Modifier.bar(behind: GraphicsLayer, radius: Dp = LocalLook.current.bar): Modifier {
    val p = LocalPalette.current
    val l = LocalLook.current
    val shape = RoundedCornerShape(radius)
    return if (l.glass) glass(behind, radius).rim(p.dark, shape) else clip(shape).background(l.barFill(p)).then(if (l.id == "wired") Modifier.border(1.dp, p.line, shape) else Modifier)
}

/** Gives a little under the finger and springs back. */
@Composable
fun Modifier.squeeze(source: MutableInteractionSource, to: Float = 0.96f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) to else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "squeeze")
    return graphicsLayer { scaleX = s; scaleY = s }
}
