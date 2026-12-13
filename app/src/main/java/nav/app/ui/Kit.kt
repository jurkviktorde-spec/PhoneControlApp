@file:OptIn(ExperimentalTextApi::class)

package nav.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nav.app.R

/** Ring Recovery palette. */
object C {
    val Bg = Color(0xFF0A0F1E)
    val Mint = Color(0xFF7EE3CF)
    val MintHi = Color(0xFFB5F2E5)
    val Amber = Color(0xFFF2B36B)
    val Red = Color(0xFFFF6B6B)
    val RedText = Color(0xFFFF8A8A)
    val Peri = Color(0xFF93A8FF)
    val Lilac = Color(0xFFC9A7FF)
    val Text = Color(0xFFEEF1F8)
    val Num = Color(0xFFF1F3F9)
    val Sub = Color(0xFFA3ABC2)
    val Body = Color(0xFFB9C0D3)
    val Chip = Color(0xFFDCE1EE)
    val Off = Color(0xFF5B6378)
    // The mockup uses rgba(18,24,44,0.72) plus backdrop blur; Android cannot blur the map under a card,
    // so the card is more opaque instead (map labels showed through at 0.72).
    val Panel = Color(0xEB12182C)
    val Glass = Color(0x11FFFFFF)      // rgba(255,255,255,0.065)
    val Under = Color(0xD90A0F1E)
    val GlassLine = Color(0x1CFFFFFF)  // rgba(255,255,255,0.11)
}

private fun manrope(w: Int) = Font(R.font.manrope, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
private fun inter(w: Int) = Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val Manrope = FontFamily(manrope(500), manrope(600), manrope(700), manrope(800))
val Inter = FontFamily(inter(400), inter(500), inter(600), inter(700))

object T {
    val base = TextStyle(fontFamily = Inter, color = C.Text, fontSize = 15.sp)
    val lbl = TextStyle(fontFamily = Inter, color = C.Sub, fontSize = 12.sp, letterSpacing = 0.24.sp)
    val small = TextStyle(fontFamily = Inter, color = C.Sub, fontSize = 12.sp)
    fun num(size: Int, w: Int = 700, color: Color = C.Num) =
        TextStyle(fontFamily = Manrope, fontWeight = FontWeight(w), fontSize = size.sp, color = color, letterSpacing = if (size >= 24) (-0.02 * size).sp else 0.sp)
    fun h(size: Int) = TextStyle(fontFamily = Manrope, fontWeight = FontWeight(800), fontSize = size.sp, color = C.Text, letterSpacing = (-0.02 * size).sp)
}

/** Glass card: translucent fill, hairline border, big radius. */
fun Modifier.glass(radius: Dp = 22.dp, fill: Brush = SolidColor(C.Panel), line: Color = C.GlassLine, under: Color = Color.Transparent): Modifier {
    val shape = RoundedCornerShape(radius)
    // `under`: dark base for cards lying directly on the map (stands in for the mockup's backdrop blur).
    return this.clip(shape).background(under, shape).background(fill, shape).border(1.dp, line, shape)
}

fun tint(c: Color, a: Float) = c.copy(alpha = a)

/** Mockup gradient, e.g. linear-gradient(135deg, mint .20, dark .55). */
fun diag(a: Color, b: Color) = Brush.linearGradient(listOf(a, b), start = Offset(0f, 0f), end = Offset(900f, 900f))

/** Button with the mockup's press feedback (scale .97). */
@Composable
fun Tap(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    fill: Brush = SolidColor(Color.Transparent),
    line: Color? = null,
    lineWidth: Dp = 1.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    var m = modifier.scale(if (pressed) 0.97f else 1f).clip(shape).background(fill, shape)
    if (line != null) m = m.border(lineWidth, line, shape)
    Box(m.clickable(interactionSource = src, indication = null, onClick = onClick), contentAlignment = Alignment.Center, content = content)
}

@Composable
fun Pill(
    onClick: () -> Unit,
    on: Boolean,
    modifier: Modifier = Modifier,
    onFill: Color = tint(C.Mint, 0.16f),
    onLine: Color = tint(C.Mint, 0.45f),
    content: @Composable RowScope.() -> Unit,
) {
    Tap(onClick, modifier.heightIn(min = 44.dp), RoundedCornerShape(999.dp),
        SolidColor(if (on) onFill else C.Panel), if (on) onLine else Color(0x1FFFFFFF)) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp, modifier: Modifier = Modifier) =
    Box(modifier.size(size).clip(RoundedCornerShape(50)).background(color))

/** Stroke icon from an SVG path, drawn exactly like the mockup's inline SVGs (24×24 box). */
fun strokeIcon(vararg paths: String, width: Float = 2f, view: Float = 24f, filled: Boolean = false): ImageVector {
    val b = ImageVector.Builder(defaultWidth = view.dp, defaultHeight = view.dp, viewportWidth = view, viewportHeight = view)
    for (p in paths) {
        if (filled) b.addPath(addPathNodes(p), fill = SolidColor(Color.White))
        else b.addPath(addPathNodes(p), stroke = SolidColor(Color.White), strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }
    return b.build()
}

object Icons {
    val search = strokeIcon("M11,4 a7,7 0 1,0 0.01,0", "M20 20l-4-4")
    val home = strokeIcon("M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z")
    val work = strokeIcon("M5 7h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2z", "M9 7V5a2 2 0 0 1 2-2h2a2 2 0 0 1 2 2v2")
    val star = strokeIcon("M12 3l2.8 5.7 6.2.9-4.5 4.4 1 6.2L12 17.3 6.5 20.2l1-6.2L3 9.6l6.2-.9z")
    val starFilled = strokeIcon("M12 3l2.8 5.7 6.2.9-4.5 4.4 1 6.2L12 17.3 6.5 20.2l1-6.2L3 9.6l6.2-.9z", filled = true)
    val clock = strokeIcon("M12,3 a9,9 0 1,0 0.01,0", "M12 7v5l3 2")
    val pin = strokeIcon("M12 21s-7-6.2-7-11a7 7 0 0 1 14 0c0 4.8-7 11-7 11z", "M12,7.5 a2.5,2.5 0 1,0 0.01,0")
    val chevron = strokeIcon("M1.5 1.5l5 5-5 5", view = 13f)
    val back = strokeIcon("M15 5l-7 7 7 7")
    val right = strokeIcon("M7 21V11a3 3 0 0 1 3-3h9", "M15 4l4 4-4 4", width = 2.4f)
    val left = strokeIcon("M17 21V11a3 3 0 0 0-3-3H5", "M9 4L5 8l4 4", width = 2.4f)
    val straight = strokeIcon("M12 21V4", "M7 9l5-5 5 5", width = 2.4f)
    val uturn = strokeIcon("M8 21V9a4 4 0 0 1 8 0v4", "M12 10l4 4 4-4", width = 2.4f)
    val finish = strokeIcon("M5 21V4", "M5 4h12l-2 4 2 4H5", width = 2.4f)
    val warn = strokeIcon("M12 8v5M12 17h.01", "M12,3 a9,9 0 1,0 0.01,0", width = 2.2f)
    val close = strokeIcon("M6 6l12 12M18 6L6 18", width = 2.4f)
    val play = strokeIcon("M8 5v14l11-7z", filled = true)
    val pause = strokeIcon("M6 5h4v14H6zM14 5h4v14h-4z", filled = true)
    val gear = strokeIcon("M12,9 a3,3 0 1,0 0.01,0",
        "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z")
    val target = strokeIcon("M12,5 a7,7 0 1,0 0.01,0", "M12 2v3M12 19v3M2 12h3M19 12h3")
    val sim = strokeIcon("M5 17h14l-1.5-6a2 2 0 0 0-2-1.5h-7a2 2 0 0 0-2 1.5z", "M7.5,17 a1.5,1.5 0 1,0 0.01,0", "M16.5,17 a1.5,1.5 0 1,0 0.01,0")
}

@Composable
fun Ico(v: ImageVector, color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) =
    Image(v, null, modifier.size(size), colorFilter = ColorFilter.tint(color))

/** Icon in a rounded tinted square (36×36 in the "Недавние" list). */
@Composable
fun IcoTile(v: ImageVector, color: Color, box: Dp = 36.dp, icon: Dp = 18.dp, radius: Dp = 12.dp) =
    Box(Modifier.size(box).clip(RoundedCornerShape(radius)).background(tint(color, 0.22f)), contentAlignment = Alignment.Center) {
        Ico(v, color, icon)
    }

/** The three drifting blurred blobs behind everything. Radial gradients look like CSS blur on every Android version. */
@Composable
fun Blobs(overMap: Boolean = false) {
    val tr = rememberInfiniteTransition(label = "blobs")
    fun drift(delayMs: Int) = infiniteRepeatable<Float>(tween(8000, delayMs, FastOutSlowInEasing), RepeatMode.Reverse)
    val a by tr.animateFloat(0f, 1f, drift(0), label = "a")
    val b by tr.animateFloat(0f, 1f, drift(3000), label = "b")
    val c by tr.animateFloat(0f, 1f, drift(5500), label = "c")
    Canvas(if (overMap) Modifier.fillMaxSize() else Modifier.fillMaxSize().background(C.Bg)) {
        val k = if (overMap) 0.55f else 1f
        val u = size.width / 390f
        fun blob(cx: Float, cy: Float, r: Float, col: Color, alpha: Float, t: Float) {
            val x = (cx + 36 * t) * u
            val y = (cy + 44 * t) * u
            val rr = r * u * (1 + 0.12f * t) * 1.25f
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = alpha * k), col.copy(alpha = alpha * k * 0.45f), Color.Transparent),
                center = Offset(x, y), radius = rr), rr, Offset(x, y))
        }
        blob(50f, 80f, 160f, Color(0xFF1E6F6A), 0.55f, a)
        blob(390f + 140f - 150f, 450f, 150f, Color(0xFF3B3F9E), 0.5f, b)
        blob(70f, size.height / u - 70f, 130f, Color(0xFF6A4A2A), 0.35f, c)
    }
}

/** Repeating 0..1 progress for pulse-like animations. */
@Composable
fun loop(periodMs: Int, delayMs: Int = 0): Float {
    val tr = rememberInfiniteTransition(label = "loop")
    val v by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, 0, LinearEasing), RepeatMode.Restart,
        initialStartOffset = androidx.compose.animation.core.StartOffset(delayMs)), label = "p")
    return v
}
