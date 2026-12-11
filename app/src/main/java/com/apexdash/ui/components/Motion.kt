package com.apexdash.ui.components

import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.apexdash.core.motion.FrameGate
import com.apexdash.ui.theme.Palette
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** How many times a second the moving gauges redraw (fewer in the widget picker, which shows several at once). */
val LocalMotionFps = staticCompositionLocalOf { 30 }

/**
 * Runs a moving gauge while it's on screen: [step] gets the seconds since its last frame and says
 * whether anything is still moving. Read the returned counter while drawing, so each frame redraws
 * the gauge without laying the page out again. With nothing moving (parked) the gauge stops
 * redrawing and only looks in a few times a second, so a still dash costs nothing.
 */
@Composable
fun rememberMotion(step: (Float) -> Boolean): IntState {
    val frame = remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(step)
    val fps = LocalMotionFps.current
    LaunchedEffect(fps) {
        val gate = FrameGate(fps)
        var moving = true
        while (true) {
            withFrameNanos { now ->
                val dt = gate.tick(now, moving)
                if (dt > 0f) {
                    val was = moving
                    moving = latest(dt)
                    if (moving || was) frame.intValue++
                }
            }
            if (!moving) delay(150)
        }
    }
    return frame
}

/**
 * Draws batches of straight lines with a neon glow: the line itself over two wider, fainter ones.
 * It hands whole arrays to the graphics chip at once and keeps its paint, so a gauge that redraws
 * all the time makes next to no garbage.
 */
class GlowPen {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /**
     * The first [count] numbers of [pts], four to a line: x1, y1, x2, y2. Lines that stand [apart]
     * get rounded ends. Lines that join up, as in an outline or a curve cut into short pieces, get
     * square ones wherever they're see-through, or they'd overlap into beads at every joint.
     * (Square ends are also much less work for the graphics chip.)
     */
    fun lines(
        scope: DrawScope,
        pts: FloatArray,
        count: Int,
        color: Color,
        width: Float,
        alpha: Float = 1f,
        glow: Boolean = true,
        apart: Boolean = false,
    ) {
        if (count < 4 || alpha <= 0.004f) return
        val canvas = scope.drawContext.canvas.nativeCanvas
        if (glow) {
            paint.strokeCap = if (apart) Paint.Cap.ROUND else Paint.Cap.BUTT
            paint.color = color.copy(alpha = 0.1f * alpha).toArgb()
            paint.strokeWidth = width * 5f
            canvas.drawLines(pts, 0, count, paint)
            paint.color = color.copy(alpha = 0.22f * alpha).toArgb()
            paint.strokeWidth = width * 2.4f
            canvas.drawLines(pts, 0, count, paint)
        }
        paint.strokeCap = if (apart || alpha >= 1f) Paint.Cap.ROUND else Paint.Cap.BUTT
        paint.color = color.copy(alpha = alpha).toArgb()
        paint.strokeWidth = width
        canvas.drawLines(pts, 0, count, paint)
    }
}

/**
 * The same glow as [GlowPen] for a curve that bends tightly: one stroke with rounded joints, where
 * separate pieces would fan out like the teeth of a comb.
 */
fun DrawScope.glowPath(path: Path, color: Color, width: Float, alpha: Float = 1f) {
    drawPath(path, color, 0.1f * alpha, Stroke(width * 5f, join = StrokeJoin.Round))
    drawPath(path, color, 0.22f * alpha, Stroke(width * 2.4f, join = StrokeJoin.Round))
    drawPath(path, color, alpha, Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/**
 * Heats up from [cool] through [warm] to [hot] as [t] runs from 0 to 1. The first half goes round
 * the colour wheel (blue, teal, green, gold), not straight across, where blue and amber meet in a
 * muddy khaki.
 */
fun heat(cool: Color, warm: Color, hot: Color, t: Float): Color =
    if (t <= 0.5f) roundTheWheel(cool, warm, t * 2f) else lerp(warm, hot, (t * 2f - 1f).coerceAtMost(1f))

/**
 * A load on a scale from [light] (-1) through [even] (0) to [heavy] and then [hot] (1), going round the
 * colour wheel on the way out from [even] like [heat], so a small change already shifts the hue.
 */
fun loadColor(light: Color, even: Color, heavy: Color, hot: Color, t: Float): Color =
    if (t < 0f) roundTheWheel(even, light, -t) else heat(even, heavy, hot, t)

private fun roundTheWheel(from: Color, to: Color, t: Float): Color {
    if (t <= 0f) return from
    if (t >= 1f) return to
    // In Oklab a colour's three parts are its lightness and its place on the wheel (x, y): the angle is
    // the hue, and the distance from the middle how vivid it is. Hues run from red up through green to
    // blue and on to purple, so straight from one angle to the other never goes by way of purple.
    val a = from.convert(ColorSpaces.Oklab)
    val b = to.convert(ColorSpaces.Oklab)
    val turn = (2 * PI).toFloat()
    val hueA = (atan2(a.blue, a.green) + turn) % turn
    val hueB = (atan2(b.blue, b.green) + turn) % turn
    val hue = hueA + (hueB - hueA) * t
    val vivid = hypot(a.green, a.blue) * (1f - t) + hypot(b.green, b.blue) * t
    return Color(a.red + (b.red - a.red) * t, vivid * cos(hue), vivid * sin(hue), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

/** How bright things with a colour of their own (hot metal, the sun) may be: full by day, held back after dark. */
fun Palette.lightLevel(): Float = 0.45f + 0.55f * text.luminance().coerceIn(0f, 1f)

/** [this] at [level] of its brightness. */
fun Color.dimmed(level: Float): Color = lerp(Color.Black, this, level.coerceIn(0f, 1f))

/** Draws [scene] again with every frame of [frame]. */
inline fun DrawScope.eachFrame(frame: IntState, scene: DrawScope.() -> Unit) {
    if (frame.intValue >= 0) scene()
}
