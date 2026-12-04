package com.apexdash.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.apexdash.ui.theme.LedShape
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.TileStyle
import com.apexdash.ui.theme.u
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.apexdash.ui.theme.Palette

/** Where a round dial sits in its box: radius and centre (in whatever units the box was given in). */
class DialFit(val r: Float, val c: Offset)

/**
 * A round dial's face: a plain [plain] disc, or on sunray skins a deep blue face brushed out from
 * the middle that catches the light in two opposite sectors, like a racing chronograph's, inside
 * a thin rim.
 */
fun DrawScope.dialFace(c: Offset, r: Float, p: Palette, sunray: Boolean, plain: Color = p.tileHi) {
    if (!sunray) {
        drawCircle(plain, r, c)
        return
    }
    drawCircle(
        Brush.sweepGradient(
            0f to p.dialFace, 0.14f to p.dialSheen, 0.32f to p.dialFace,
            0.64f to p.dialSheen, 0.82f to p.dialFace, 1f to p.dialFace,
            center = c,
        ),
        r, c,
    )
    val brushing = p.dialSheen.copy(alpha = 0.55f)
    for (i in 0 until SUNRAY_LINES) {
        val a = i * (2 * PI / SUNRAY_LINES)
        val d = Offset(cos(a).toFloat(), sin(a).toFloat())
        drawLine(brushing, c + d * (r * 0.08f), c + d * r, 1f)
    }
    drawCircle(p.label.copy(alpha = 0.8f), r, c, style = Stroke(max(1.5f, r * 0.012f)))
}

private const val SUNRAY_LINES = 96

/**
 * Fits a dial whose arc sweeps [sweepDeg] (centred on straight up) into [w] x [h], with [margin]
 * clear around the arc for marks. A 240-degree arc ends half a radius below the centre and a
 * 270-degree one 0.7 of a radius; [below] keeps at least that much (in radii) under the centre
 * for a readout. The dial is as big as the box allows and centred in it.
 */
fun dialFit(w: Float, h: Float, sweepDeg: Float, margin: Float, below: Float = 0.3f): DialFit {
    val arcBelow = sin(Math.toRadians((sweepDeg / 2f - 90f).toDouble())).toFloat()
    val down = max(below, arcBelow)
    val r = min(w / 2f - margin, (h - 2f * margin) / (1f + down)).coerceAtLeast(1f)
    val top = (h - r * (1f + down)) / 2f
    return DialFit(r, Offset(w / 2f, top + r))
}

/**
 * A needle gauge. The scale runs [min]..[max] over [sweepDeg] degrees centred on straight up,
 * with a tick every [minor] and a number every [major] (spaced out when the dial is too small to
 * number them all). With [fill], the arc is coloured from [fillFrom] to the needle. [marks] are
 * small pointers outside the arc, for the drive's peaks; [ends] label the two ends of the arc.
 * A null [value] parks the needle at [fillFrom] in a faint colour. The start-up sweep swings it
 * to the top of the scale and back.
 */
@Composable
fun NeedleDial(
    value: Float?,
    min: Float,
    max: Float,
    minor: Float,
    major: Float,
    label: (Float) -> String,
    modifier: Modifier = Modifier,
    sweepDeg: Float = 240f,
    fill: Color? = null,
    fillFrom: Float = min,
    marks: List<Float> = emptyList(),
    ends: Pair<String, String>? = null,
    smoothMs: Int = 450,
    linear: Boolean = false,
    below: Float = 0.3f,
) {
    val p = LocalPalette.current
    val bevel = LocalSkin.current.tileStyle == TileStyle.BEVEL
    val measurer = rememberTextMeasurer()
    val numStyle = dashStyle(16f, p.label, FontWeight.SemiBold)
    val endStyle = dashStyle(20f, p.textDim, FontWeight.Bold)
    val animated by animateFloatAsState(
        (value ?: fillFrom).coerceIn(min, max),
        tween(smoothMs, easing = if (linear) LinearEasing else LinearOutSlowInEasing),
        label = "needle",
    )
    val ign = LocalIgnition.current.level
    val shown = animated + (max - animated) * ign
    val arcDp = 12.u
    val needleDp = 4.u
    Canvas(modifier) {
        val arcW = arcDp.toPx()
        val fit = dialFit(size.width, size.height, sweepDeg, arcW * (if (ends != null) 2.6f else 1.6f), below)
        val r = fit.r
        val c = fit.c
        val start = 270f - sweepDeg / 2f
        fun angle(v: Float) = start + (v - min) / (max - min) * sweepDeg
        fun dir(v: Float): Offset {
            val a = Math.toRadians(angle(v).toDouble())
            return Offset(cos(a).toFloat(), sin(a).toFloat())
        }
        val box = Size(2 * r, 2 * r)
        val tl = Offset(c.x - r, c.y - r)
        drawArc(p.ledOff, start, sweepDeg, false, tl, box, style = Stroke(arcW, cap = StrokeCap.Butt))
        if (fill != null) {
            val a0 = angle(fillFrom.coerceIn(min, max))
            val a1 = angle(shown)
            if (abs(a1 - a0) > 0.5f) drawArc(fill, min(a0, a1), abs(a1 - a0), false, tl, box, style = Stroke(arcW, cap = StrokeCap.Butt))
        }
        if (bevel) {
            drawArc(
                p.bevelHi, start, sweepDeg, false, Offset(tl.x - arcW, tl.y - arcW),
                Size(box.width + 2 * arcW, box.height + 2 * arcW), style = Stroke(arcW * 0.18f),
            )
        }
        // Ticks, and numbers as far apart as they need to be to stay readable.
        val steps = ((max - min) / minor).roundToInt()
        val every = (major / minor).roundToInt().coerceAtLeast(1)
        val outer = r - arcW * 0.7f
        val numberR = outer - arcW * 2.4f
        val widest = (0..steps step every).maxOfOrNull { measurer.measure(label(min + it * minor), numStyle).size.width } ?: 0
        val gapPx = numberR * (sweepDeg * every / steps.toFloat() * PI.toFloat() / 180f)
        // Number every major tick, every other one, or every fourth; none if even that's too tight.
        val numberEvery = if (numberR > arcW * 2f) listOf(1, 2, 4).firstOrNull { gapPx * it >= widest * 1.5f } else null
        for (i in 0..steps) {
            val v = min + i * minor
            val isMajor = i % every == 0
            val d = dir(v)
            val inner = outer - (if (isMajor) arcW * 1.3f else arcW * 0.7f)
            drawLine(if (isMajor) p.textDim else p.label.copy(alpha = 0.6f), c + d * inner, c + d * outer, if (isMajor) 3f else 2f)
            if (isMajor && numberEvery != null && (i / every) % numberEvery == 0) {
                val m = measurer.measure(label(v), numStyle)
                val at = c + d * numberR
                drawText(m, topLeft = Offset(at.x - m.size.width / 2f, at.y - m.size.height / 2f))
            }
        }
        if (ends != null) {
            for (left in listOf(true, false)) {
                val m = measurer.measure(if (left) ends.first else ends.second, endStyle)
                val at = c + dir(if (left) min else max) * (r + arcW * 1.6f)
                drawText(m, topLeft = Offset(at.x - m.size.width / 2f, at.y - m.size.height / 2f))
            }
        }
        // The drive's peaks: small pointers just outside the arc.
        for (mark in marks) {
            if (mark <= min || mark > max) continue
            val d = dir(mark)
            val perp = Offset(-d.y, d.x)
            val tip = c + d * (r + arcW * 0.6f)
            val base = c + d * (r + arcW * 1.5f)
            val tri = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(base.x + perp.x * arcW * 0.45f, base.y + perp.y * arcW * 0.45f)
                lineTo(base.x - perp.x * arcW * 0.45f, base.y - perp.y * arcW * 0.45f)
                close()
            }
            drawPath(tri, p.text)
        }
        val d = dir(shown)
        val needleColor = if (value == null && ign <= 0f) p.faint else p.accent
        drawLine(Color.Black.copy(alpha = 0.45f), c, c + d * (r - arcW * 0.2f), needleDp.toPx() * 1.8f, StrokeCap.Round)
        drawLine(needleColor, c, c + d * (r - arcW * 0.2f), needleDp.toPx(), StrokeCap.Round)
        drawCircle(p.tileHi, arcW * 0.9f, c)
        drawCircle(needleColor, arcW * 0.55f, c)
    }
}

/**
 * An arc of LEDs that light from the left as [level] (0..1) rises, through the skin's low, mid
 * and high colours like the LED bar, with segments shaped like the skin's LEDs.
 */
@Composable
fun LedArc(level: Float, modifier: Modifier = Modifier, sweepDeg: Float = 240f, segments: Int = 30, below: Float = 0.3f) {
    val p = LocalPalette.current
    val shape = LocalSkin.current.ledShape
    val animated by animateFloatAsState(level.coerceIn(0f, 1f), tween(220), label = "ledArc")
    val lit = max(animated, LocalIgnition.current.level)
    Canvas(modifier) {
        val first = dialFit(size.width, size.height, sweepDeg, 0f, below)
        val band = (first.r * 0.16f).coerceIn(6f, 60f)
        val fit = dialFit(size.width, size.height, sweepDeg, band * 0.25f, below)
        val rc = fit.r - band / 2f
        val box = Size(2 * rc, 2 * rc)
        val tl = Offset(fit.c.x - rc, fit.c.y - rc)
        val per = sweepDeg / segments
        val gap = per * if (shape == LedShape.BAR) 0.22f else 0.32f
        val start = 270f - sweepDeg / 2f
        for (i in 0 until segments) {
            val pos = (i + 0.5f) / segments
            val on = pos <= lit
            val c = when {
                pos < 0.6f -> p.ledLow
                pos < 0.85f -> p.ledMid
                else -> p.ledHigh
            }
            val a = start + i * per + gap / 2f
            if (on && (shape == LedShape.BAR || shape == LedShape.VFD)) {
                drawArc(c.copy(alpha = 0.25f), a - gap * 0.4f, per - gap * 0.2f, false, tl, box, style = Stroke(band * 1.35f))
            }
            drawArc(if (on) c else p.ledOff, a, per - gap, false, tl, box, style = Stroke(band, cap = StrokeCap.Butt))
        }
    }
}

/** A smooth arc that fills to [fraction] (0..1) in [color], with quarter marks. */
@Composable
fun ArcGauge(fraction: Float, color: Color, modifier: Modifier = Modifier, sweepDeg: Float = 270f, below: Float = 0.3f) {
    val p = LocalPalette.current
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(300), label = "arcGauge")
    val shown = max(animated, LocalIgnition.current.level)
    Canvas(modifier) {
        val first = dialFit(size.width, size.height, sweepDeg, 0f, below)
        val band = (first.r * 0.14f).coerceIn(6f, 56f)
        val fit = dialFit(size.width, size.height, sweepDeg, band * 0.6f, below)
        val rc = fit.r - band / 2f
        val box = Size(2 * rc, 2 * rc)
        val tl = Offset(fit.c.x - rc, fit.c.y - rc)
        val start = 270f - sweepDeg / 2f
        drawArc(p.ledOff, start, sweepDeg, false, tl, box, style = Stroke(band, cap = StrokeCap.Round))
        if (shown > 0.005f) drawArc(color, start, sweepDeg * shown, false, tl, box, style = Stroke(band, cap = StrokeCap.Round))
        for (q in 1..3) {
            val a = Math.toRadians((start + sweepDeg * q / 4f).toDouble())
            val d = Offset(cos(a).toFloat(), sin(a).toFloat())
            drawLine(p.bg.copy(alpha = 0.75f), fit.c + d * (rc - band / 2f), fit.c + d * (rc + band / 2f), 3f)
        }
    }
}

/**
 * A round compass card that turns so the way you're heading is at the top, under a fixed pointer,
 * like an aircraft's heading indicator. Letters and numbers (tens of degrees) turn with the card.
 * A null heading leaves the card where it is with the pointer dimmed.
 */
@Composable
fun CompassCard(headingDeg: Double?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val sunray = LocalSkin.current.sunray
    val measurer = rememberTextMeasurer()
    val unwrapped = rememberUnwrapped(headingDeg?.toFloat() ?: 0f)
    val h by animateFloatAsState(unwrapped, tween(600, easing = LinearOutSlowInEasing), label = "rose")
    val spin = LocalIgnition.current.level * 120f
    val letterStyle = dashStyle(22f, p.text, FontWeight.Bold)
    val numStyle = dashStyle(15f, p.label, FontWeight.SemiBold)
    val swDp = 1.5f.u
    val unitDp = 1.u
    Canvas(modifier) {
        val sw = swDp.toPx()
        val r = size.minDimension / 2f - sw * 2f
        val c = center
        val heading = h + spin
        dialFace(c, r, p, sunray)
        if (!sunray) drawCircle(p.tileBorder, r, c, style = Stroke(sw))
        // Letters grow with the card (they're sized for a card about 300 design units across).
        val textScale = (r / unitDp.toPx() / 150f).coerceIn(0.55f, 1.6f)
        for (deg in 0 until 360 step 5) {
            val screen = deg - heading - 90f
            val a = Math.toRadians(screen.toDouble())
            val d = Offset(cos(a).toFloat(), sin(a).toFloat())
            val len = when {
                deg % 30 == 0 -> r * 0.13f
                deg % 10 == 0 -> r * 0.085f
                else -> r * 0.05f
            }
            val outer = r - sw * 2.5f
            drawLine(if (deg % 30 == 0) p.textDim else p.label.copy(alpha = 0.7f), c + d * outer, c + d * (outer - len), if (deg % 30 == 0) 2.5f * sw else 1.4f * sw)
            if (deg % 30 == 0) {
                val letter = when (deg) {
                    0 -> "N"
                    90 -> "E"
                    180 -> "S"
                    270 -> "W"
                    else -> null
                }
                val style = if (letter != null) letterStyle.copy(color = if (deg == 0) p.accent else p.text) else numStyle
                val m = measurer.measure(letter ?: (deg / 10).toString(), style)
                val at = c + d * (outer - r * 0.13f - r * 0.12f)
                rotate(deg - heading, pivot = at) {
                    scale(textScale, at) { drawText(m, topLeft = Offset(at.x - m.size.width / 2f, at.y - m.size.height / 2f)) }
                }
            }
        }
        // The fixed pointer at the top.
        val tw = r * 0.075f
        val tri = Path().apply {
            moveTo(c.x - tw, c.y - r - sw)
            lineTo(c.x + tw, c.y - r - sw)
            lineTo(c.x, c.y - r + r * 0.17f)
            close()
        }
        drawPath(tri, if (headingDeg == null) p.faint else p.accent)
    }
}
