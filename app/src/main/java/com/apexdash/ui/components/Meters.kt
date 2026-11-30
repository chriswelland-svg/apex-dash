package com.apexdash.ui.components

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.apexdash.ui.theme.LedShape
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.TileStyle
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * A vertical LED stack, like the GT-R's pedal meters: fills from the bottom in [color], with a
 * marker at [peak] and a scale on the left. [level] and [peak] are fractions of the scale (0..1);
 * [ticks] are (fraction, label) pairs. Segment shape follows the skin.
 */
@Composable
fun VerticalMeter(
    level: Float,
    peak: Float?,
    color: Color,
    ticks: List<Pair<Float, String>>,
    modifier: Modifier = Modifier,
    segments: Int = 20,
) {
    val p = LocalPalette.current
    val shape = LocalSkin.current.ledShape
    val animated by animateFloatAsState(level.coerceIn(0f, 1f), tween(180), label = "meter")
    val lit = kotlin.math.max(animated, LocalIgnition.current.level)
    val measurer = rememberTextMeasurer()
    val tickStyle = dashStyle(14f, p.label, FontWeight.SemiBold)
    val scaleW = 34.u
    Canvas(modifier) {
        val left = scaleW.toPx()
        val w = size.width - left
        val h = size.height
        val gap = h * 0.35f / segments
        val segH = (h - gap * (segments - 1)) / segments
        val skew = if (shape == LedShape.SLANT) segH * 0.9f else 0f
        for (i in 0 until segments) {
            val pos = (i + 0.5f) / segments
            val on = pos <= lit
            val col = if (on) color else p.ledOff
            val y = h - (i + 1) * segH - i * gap
            when (shape) {
                LedShape.ROUNDED -> drawRoundRect(col, Offset(left, y), Size(w, segH), CornerRadius(segH * 0.3f))
                LedShape.SLANT -> drawPath(
                    Path().apply {
                        moveTo(left + skew, y)
                        lineTo(left + w, y)
                        lineTo(left + w - skew, y + segH)
                        lineTo(left, y + segH)
                        close()
                    },
                    col,
                )
                LedShape.BAR -> {
                    if (on) drawRect(color.copy(alpha = 0.25f), Offset(left - gap * 0.5f, y - gap * 0.5f), Size(w + gap, segH + gap))
                    drawRect(col, Offset(left, y), Size(w, segH))
                }
                LedShape.VFD -> {
                    if (on) drawRect(color.copy(alpha = 0.22f), Offset(left - gap * 0.35f, y - gap * 0.35f), Size(w + gap * 0.7f, segH + gap * 0.7f))
                    drawRect(col, Offset(left, y), Size(w, segH))
                }
            }
        }
        for ((frac, text) in ticks) {
            val y = h - frac.coerceIn(0f, 1f) * h
            drawLine(p.label, Offset(left - 9f, y), Offset(left - 3f, y), 2f)
            val m = measurer.measure(text, tickStyle)
            val ty = (y - m.size.height / 2f).coerceIn(0f, h - m.size.height)
            drawText(m, topLeft = Offset(left - 12f - m.size.width, ty))
        }
        if (peak != null && peak > 0.01f) {
            val y = h - peak.coerceIn(0f, 1f) * h
            drawLine(p.text, Offset(left - 4f, y), Offset(size.width + 2f, y), 3.5f, StrokeCap.Round)
        }
    }
}

/**
 * Turn-rate dial: a 240-degree gauge from hard left to hard right with a needle, like a steering
 * display. [rateDegS] positive = turning right; null = too slow to tell (needle rests at the top).
 */
@Composable
fun TurnGauge(rateDegS: Float?, modifier: Modifier = Modifier, maxRate: Float = 60f) {
    val p = LocalPalette.current
    val bevel = LocalSkin.current.tileStyle == TileStyle.BEVEL
    val measurer = rememberTextMeasurer()
    val numStyle = dashStyle(16f, p.label, FontWeight.SemiBold)
    val endStyle = dashStyle(22f, p.textDim, FontWeight.Bold)
    val animated by animateFloatAsState((rateDegS ?: 0f).coerceIn(-maxRate, maxRate), tween(450, easing = LinearOutSlowInEasing), label = "turn")
    val ign = LocalIgnition.current.level
    val shown = animated + (maxRate - animated) * ign
    val arcDp = 14.u
    val needleDp = 4.u
    val half = HALF_SWEEP
    Canvas(modifier) {
        val arcW = arcDp.toPx()
        // The dial is 1.5 r tall (the arc ends 30 degrees below centre), 2 r wide.
        val r = min(size.width / 2f - arcW * 2.6f, (size.height - arcW * 2f) / 1.5f)
        val c = Offset(size.width / 2f, (size.height - 1.5f * r) / 2f + r)
        val box = Size(2 * r, 2 * r)
        val tl = Offset(c.x - r, c.y - r)
        drawArc(p.ledOff, 270f - half, 2 * half, false, tl, box, style = Stroke(arcW, cap = StrokeCap.Butt))
        val sweep = shown / maxRate * half
        if (abs(sweep) > 0.5f) drawArc(p.amber, 270f, sweep, false, tl, box, style = Stroke(arcW, cap = StrokeCap.Butt))
        if (bevel) {
            drawArc(
                p.bevelHi, 270f - half, 2 * half, false, Offset(tl.x - arcW, tl.y - arcW),
                Size(box.width + 2 * arcW, box.height + 2 * arcW), style = Stroke(arcW * 0.18f),
            )
        }
        // Scale: a tick every 10 deg/s, numbered every 30.
        var rate = -maxRate
        while (rate <= maxRate + 0.01f) {
            val major = (rate.toInt() % 30) == 0
            val a = Math.toRadians((270f + rate / maxRate * half).toDouble())
            val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
            val outer = r - arcW * 0.7f
            val inner = outer - (if (major) arcW * 1.3f else arcW * 0.7f)
            drawLine(if (major) p.textDim else p.label.copy(alpha = 0.6f), c + dir * inner, c + dir * outer, if (major) 3f else 2f)
            if (major) {
                val m = measurer.measure(abs(rate.toInt()).toString(), numStyle)
                val at = c + dir * (inner - arcW * 1.1f)
                drawText(m, topLeft = Offset(at.x - m.size.width / 2f, at.y - m.size.height / 2f))
            }
            rate += 10f
        }
        // L and R just beyond each end of the arc.
        for (left in listOf(true, false)) {
            val m = measurer.measure(if (left) "L" else "R", endStyle)
            val a = Math.toRadians((270f + (if (left) -half else half)).toDouble())
            val at = c + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r + arcW * 1.6f)
            drawText(m, topLeft = Offset(at.x - m.size.width / 2f, at.y - m.size.height / 2f))
        }
        // Needle.
        val a = Math.toRadians((270f + shown / maxRate * half).toDouble())
        val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
        val needleColor = if (rateDegS == null && ign <= 0f) p.faint else p.accent
        drawLine(Color.Black.copy(alpha = 0.45f), c, c + dir * (r - arcW * 0.2f), needleDp.toPx() * 1.8f, StrokeCap.Round)
        drawLine(needleColor, c, c + dir * (r - arcW * 0.2f), needleDp.toPx(), StrokeCap.Round)
        drawCircle(p.tileHi, arcW * 0.9f, c)
        drawCircle(needleColor, arcW * 0.55f, c)
    }
}

/** Half the dial's sweep: the needle swings this far either side of straight up. */
private const val HALF_SWEEP = 120f

/** Centre-zero bar for lateral G: fills towards the side the car is turning. Scale +/-[maxG]. */
@Composable
fun CentreBar(value: Float, color: Color, modifier: Modifier = Modifier, maxG: Float = 1.0f) {
    val p = LocalPalette.current
    val animated by animateFloatAsState(value.coerceIn(-maxG, maxG), tween(300), label = "bar")
    val shown = animated + (maxG - animated) * LocalIgnition.current.level
    Canvas(modifier) {
        val h = size.height
        val mid = size.width / 2f
        drawRoundRect(p.ledOff, cornerRadius = CornerRadius(h / 2))
        val len = shown / maxG * mid
        if (abs(len) > 1f) {
            val x0 = if (len > 0) mid else mid + len
            drawRoundRect(color, Offset(x0, 0f), Size(abs(len), h), CornerRadius(h / 2))
        }
        for (g in floatArrayOf(-0.5f, 0.5f)) {
            val x = mid + g / maxG * mid
            drawLine(p.bg.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, h), 2f)
        }
        drawLine(p.text, Offset(mid, -4f), Offset(mid, h + 4f), 3f)
    }
}
