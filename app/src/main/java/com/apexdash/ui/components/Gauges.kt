package com.apexdash.ui.components

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.apexdash.core.Fmt
import com.apexdash.core.geo.angleDiffDeg
import com.apexdash.core.model.GVec
import com.apexdash.ui.theme.LedShape
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

enum class LedStyle { RAMP, CENTER }

/**
 * Race-dash LED strip. RAMP fills left to right through the skin's low -> mid -> high colours
 * (G-load, speed); CENTER grows out from the middle in one colour (lap delta: green gaining, red losing).
 * Segment shape follows the skin: rounded pills, slanted rally blocks or glowing GT bars.
 */
@Composable
fun LedBar(level: Float, modifier: Modifier = Modifier, style: LedStyle = LedStyle.RAMP, color: Color? = null, segments: Int = 32) {
    val p = LocalPalette.current
    val shape = LocalSkin.current.ledShape
    val animated by animateFloatAsState(level.coerceIn(0f, 1f), tween(220), label = "led")
    val lit = max(animated, LocalIgnition.current.level)
    Canvas(modifier) {
        val h = size.height
        val skew = when (shape) {
            LedShape.SLANT -> h * 0.6f
            LedShape.VFD -> h * 0.25f
            else -> 0f
        }
        val gap = when (shape) {
            LedShape.BAR -> h * 0.30f
            LedShape.VFD -> h * 0.55f
            else -> h * 0.45f
        }
        val w = (size.width - skew - gap * (segments - 1)) / segments
        val radius = CornerRadius(h * 0.22f)
        for (i in 0 until segments) {
            val pos = (i + 0.5f) / segments
            val (on, c) = when (style) {
                LedStyle.RAMP -> (pos <= lit) to when {
                    pos < 0.6f -> p.ledLow
                    pos < 0.85f -> p.ledMid
                    else -> p.ledHigh
                }
                LedStyle.CENTER -> {
                    val half = segments / 2f
                    val dist = abs(i + 0.5f - half) / half
                    (dist <= lit && lit > 0.01f) to (color ?: p.green)
                }
            }
            val x = i * (w + gap)
            val col = if (on) c else p.ledOff
            when (shape) {
                LedShape.ROUNDED -> drawRoundRect(col, Offset(x, 0f), Size(w, h), radius)
                LedShape.SLANT -> {
                    val path = Path().apply {
                        moveTo(x + skew, 0f)
                        lineTo(x + skew + w, 0f)
                        lineTo(x + w, h)
                        lineTo(x, h)
                        close()
                    }
                    drawPath(path, col)
                }
                LedShape.BAR -> {
                    if (on) drawRect(c.copy(alpha = 0.28f), Offset(x - gap * 0.45f, -h * 0.2f), Size(w + gap * 0.9f, h * 1.4f))
                    drawRect(col, Offset(x, 0f), Size(w, h))
                }
                LedShape.VFD -> {
                    val path = Path().apply {
                        moveTo(x + skew, 0f)
                        lineTo(x + skew + w, 0f)
                        lineTo(x + w, h)
                        lineTo(x, h)
                        close()
                    }
                    if (on) drawPath(path, c.copy(alpha = 0.25f), style = Stroke(gap * 0.7f))
                    drawPath(path, col)
                }
            }
        }
    }
}

/** Heading tape: a strip of degree ticks that slides under a fixed centre marker. */
@Composable
fun CompassTape(headingDeg: Double?, modifier: Modifier = Modifier, spanDeg: Float = 100f) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val unwrapped = rememberUnwrapped(headingDeg?.toFloat() ?: 0f)
    val h by animateFloatAsState(unwrapped, tween(600, easing = LinearOutSlowInEasing), label = "hdg")
    val cardStyle = dashStyle(22f, p.text, FontWeight.Bold)
    val numStyle = dashStyle(15f, p.label, FontWeight.SemiBold)
    val sw = 1.5f.u
    Canvas(modifier) {
        val pxPerDeg = size.width / spanDeg
        val base = size.height
        val start = floor((h - spanDeg / 2) / 5f).toInt() * 5
        val end = ceil((h + spanDeg / 2) / 5f).toInt() * 5
        var d = start
        while (d <= end) {
            val x = center.x + (d - h) * pxPerDeg
            val norm = ((d % 360) + 360) % 360
            val len = when {
                norm % 45 == 0 -> size.height * 0.34f
                norm % 15 == 0 -> size.height * 0.22f
                else -> size.height * 0.12f
            }
            val edgeFade = 1f - (abs(x - center.x) / (size.width / 2)).coerceIn(0f, 1f)
            val alpha = 0.25f + 0.75f * edgeFade
            drawLine(p.label.copy(alpha = alpha), Offset(x, base - len), Offset(x, base), sw.toPx())
            // Labels only where they fit entirely inside the tape (no half-cut "NW" at the edges).
            if (norm % 45 == 0) {
                val txt = Fmt.cardinal(norm.toDouble())
                val m = measurer.measure(txt, cardStyle.copy(color = (if (norm == 0) p.accent else p.text).copy(alpha = alpha)))
                if (x - m.size.width / 2f >= 0 && x + m.size.width / 2f <= size.width) {
                    drawText(m, topLeft = Offset(x - m.size.width / 2f, base - len - m.size.height - 4f))
                }
            } else if (norm % 15 == 0) {
                val m = measurer.measure(norm.toString(), numStyle.copy(color = p.label.copy(alpha = alpha)))
                if (x - m.size.width / 2f >= 0 && x + m.size.width / 2f <= size.width) {
                    drawText(m, topLeft = Offset(x - m.size.width / 2f, base - len - m.size.height - 3f))
                }
            }
            d += 5
        }
        val tri = Path().apply {
            moveTo(center.x - 9f * sw.toPx(), 0f)
            lineTo(center.x + 9f * sw.toPx(), 0f)
            lineTo(center.x, 10f * sw.toPx())
            close()
        }
        drawPath(tri, p.accent)
        drawLine(p.accent, Offset(center.x, 0f), Offset(center.x, base), sw.toPx())
    }
}

/** Turns 359 -> 1 into a +2 degree move instead of a -358 spin. */
@Composable
internal fun rememberUnwrapped(target: Float): Float {
    val holder = remember { floatArrayOf(target) }
    holder[0] = holder[0] + angleDiffDeg(holder[0].toDouble(), target.toDouble()).toFloat()
    return holder[0]
}

/** Combined G magnitude helper for the LED bar. */
fun GVec.loadFraction(maxG: Double = 1.0): Float = (hypot(lon, lat) / maxG).toFloat().coerceIn(0f, 1f)
