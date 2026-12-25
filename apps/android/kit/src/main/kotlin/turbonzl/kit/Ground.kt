// The glass of controls inside a page. They cannot look through the page they are part of, but they can look at what lies behind all of it: the lights, or
// an app's own picture. That is kept once, very small (which is also its blur), and each control draws its own bent piece of it in one go: no layer of
// its own and no blur for each, so a long list of them stays cheap. The lens and the lit edge follow Backdrop's (liquid/LICENSE), which draws the dock.
package turbonzl.kit

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil

/** What lies behind a whole page, small. One for the app ([KitTheme] makes it); a part of a page with a picture of its own can provide its own. */
class Ground {
    internal var picture by mutableStateOf<BitmapShader?>(null)
    internal var at by mutableStateOf(Offset.Zero)
    /** px of the picture in a px of the screen */
    internal var scale = 1f

    @RequiresApi(33)
    internal fun take(size: Size, density: Float, way: LayoutDirection, draw: DrawScope.() -> Unit) {
        if (size.minDimension < 1f) return
        // drawn at a px for each dp, then halved twice, which leaves nothing sharp in it
        val w = ceil(size.width / density).toInt().coerceAtLeast(4); val h = ceil(size.height / density).toInt().coerceAtLeast(4)
        val large = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(1f), way, Canvas(large.asImageBitmap()), Size(w.toFloat(), h.toFloat()), draw)
        val half = Bitmap.createScaledBitmap(large, (w / 2), (h / 2), true)
        val small = Bitmap.createScaledBitmap(half, (w / 4), (h / 4), true)
        scale = small.width / size.width
        picture = BitmapShader(small, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }
}
val LocalGround = staticCompositionLocalOf<Ground?> { null }

/** Paints what lies behind the page, and keeps it for the glass on it. Drawn again when a key changes. `draw` works in dp and in parts of the size, for it is drawn small as well; a picture in it has to be a software bitmap. */
@Composable
fun Modifier.ground(vararg keys: Any?, draw: DrawScope.() -> Unit): Modifier {
    val ground = LocalGround.current
    val paints = remember(*keys) { draw }
    return onGloballyPositioned { ground?.at = it.positionInRoot() }.drawWithCache {
        if (ground != null && Build.VERSION.SDK_INT >= 33) ground.take(size, density, layoutDirection, paints)
        onDrawBehind(paints)
    }
}

/** the corners a pane can have; null: a shape the lens has no sum for */
internal fun corners(o: Outline): FloatArray? = when (o) {
    is Outline.Rectangle -> FloatArray(4)
    is Outline.Rounded -> { val r = o.roundRect; val most = minOf(r.width, r.height) / 2; floatArrayOf(minOf(r.topLeftCornerRadius.x, most), minOf(r.topRightCornerRadius.x, most), minOf(r.bottomRightCornerRadius.x, most), minOf(r.bottomLeftCornerRadius.x, most)) }
    is Outline.Generic -> null
}

@get:RequiresApi(33)
private val PANE by lazy { RuntimeShader(PANE_SOURCE) } // one for all: what is drawn keeps the values it was drawn with
private val PAINT = android.graphics.Paint()

/** `at`: where the pane is in the window; `fill`: the tint in the glass; `through`: how much of what is right under it (a card) still shows. */
@RequiresApi(33)
internal fun DrawScope.pane(ground: Ground, picture: BitmapShader, at: Offset, radii: FloatArray, fill: Color, through: Float) {
    val low = size.minDimension / 2
    PANE.setInputShader("ground", picture)
    PANE.setFloatUniform("size", size.width, size.height)
    PANE.setFloatUniform("radii", radii)
    PANE.setFloatUniform("at", at.x - ground.at.x, at.y - ground.at.y)
    PANE.setFloatUniform("scale", ground.scale)
    PANE.setFloatUniform("bend", minOf(24 * density, low), minOf(32 * density, low))
    PANE.setFloatUniform("dp", density)
    PANE.setFloatUniform("through", through)
    PANE.setColorUniform("fill", fill.toArgb())
    PAINT.shader = PANE
    drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, PAINT)
}

private const val PANE_SOURCE = """
uniform shader ground;
uniform float2 size;
uniform float4 radii;
uniform float2 at;
uniform float scale;
uniform float2 bend;
uniform float dp;
uniform float through;
layout(color) uniform half4 fill;

float2 slope(float2 c, float2 h, float r) {
    float2 q = abs(c) - (h - float2(r));
    if (q.x >= 0.0 || q.y >= 0.0) return sign(c) * normalize(max(q, 0.0) + float2(0.0001));
    float x = step(q.y, q.x);
    return sign(c) * float2(x, 1.0 - x);
}
half4 main(float2 p) {
    float2 h = size * 0.5;
    float2 c = p - h;
    float r = c.x >= 0.0 ? (c.y <= 0.0 ? radii.y : radii.z) : (c.y <= 0.0 ? radii.x : radii.w);
    float2 q = abs(c) - (h - float2(r));
    float s = length(max(q, 0.0)) - r + min(max(q.x, q.y), 0.0);
    float2 g = slope(c, h, min(r * 1.5, min(h.x, h.y)));
    float t = clamp(1.0 + s / bend.x, 0.0, 1.0);
    float d = (1.0 - sqrt(1.0 - t * t)) * bend.y;
    float3 b = ground.eval((at + p - d * g) * scale).rgb;
    b = clamp(mix(float3(dot(b, float3(0.213, 0.715, 0.072))), b, 1.5), 0.0, 1.0);
    b = mix(b, float3(fill.rgb), float(fill.a));
    float lit = abs(dot(g, float2(0.7071)));
    float edge = smoothstep(-1.4 * dp, -0.5 * dp, s) * (0.10 + 0.42 * lit) + t * t * t * t * 0.05;
    b = min(b + edge, 1.0);
    float a = clamp(0.5 - s, 0.0, 1.0) * mix(1.0 - through, 1.0, clamp(edge * 3.0, 0.0, 1.0));
    return half4(half3(b * a), half(a));
}"""
