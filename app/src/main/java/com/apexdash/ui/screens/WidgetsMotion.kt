package com.apexdash.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.apexdash.core.Fmt
import com.apexdash.core.engine.DashState
import com.apexdash.core.model.GSource
import com.apexdash.core.model.Zone
import com.apexdash.core.motion.Glide
import com.apexdash.core.motion.Spring
import com.apexdash.core.motion.WireCar
import com.apexdash.core.motion.patternStep
import com.apexdash.core.motion.showSpin
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.GlowPen
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.dashStyle
import com.apexdash.ui.components.eachFrame
import com.apexdash.ui.components.heat
import com.apexdash.ui.components.rememberMotion
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.u
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random

internal const val TURN = (2 * PI).toFloat()

/**
 * What the moving gauges follow: the latest reading, and how long to take getting to it ([gSpan],
 * [speedSpan]: about as long as readings are apart). [sweep] is the start-up sweep, 0 to 1 and back.
 */
internal class Ride(
    val lat: Float,
    val lon: Float,
    val speed: Float,
    val gSpan: Float,
    val speedSpan: Float,
    val sweep: Float,
    val sweepPhase: Float,
)

@Composable
internal fun rideOf(s: DashState): Ride {
    val ign = LocalIgnition.current
    val gap = if (s.gps.hz >= 0.5) (0.95 / s.gps.hz).toFloat().coerceIn(0.1f, 0.95f) else 0.95f
    // A motion sensor never reads quite zero, and a parked gauge should be still.
    fun still(g: Double) = if (abs(g) < 0.02) 0f else g.toFloat()
    return Ride(
        lat = still(s.gInfo.lat), lon = still(s.gInfo.lon),
        speed = if (s.speedMps < 0.3) 0f else s.speedMps.toFloat(),
        gSpan = if (s.gSource == GSource.IMU) 0.1f else gap, speedSpan = gap,
        sweep = ign.level, sweepPhase = ign.phase,
    )
}

/** What the car is doing, in DRIVING STATE's words and colours, and which way it's turning. */
@Composable
internal fun doing(s: DashState): Pair<String, Color> {
    val p = LocalPalette.current
    return when {
        s.speedMps < 1.0 -> "STOPPED" to p.label
        s.zone == Zone.BRAKE -> "BRAKING" to p.red
        s.zone == Zone.THROTTLE -> "THROTTLE" to p.green
        s.zone == Zone.CORNER -> (side(s.gInfo.lat) ?: "CORNERING") to p.amber
        else -> "COASTING" to p.label
    }
}

/**
 * A strip under a [PictureGauge]'s word, drawn by [draw], with [ends] named under its two ends
 * where there's room.
 */
internal class GaugeBar(val ends: Pair<String, String>, val draw: DrawScope.() -> Unit)

/**
 * A moving picture with its reading. The number goes at the bottom left beside the picture, or in a
 * row under it, whichever lets the picture ([shape] is its width over its height) be bigger. A
 * [bar] goes under the word.
 */
@Composable
internal fun ColumnScope.PictureGauge(
    value: String,
    unit: String,
    word: String,
    wordColor: Color,
    shape: Float,
    bar: GaugeBar? = null,
    picture: DrawScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val d = LocalDims.current
        val wU = maxWidth.value / d.scale
        val hU = maxHeight.value / d.scale
        val box = lineBox()
        val sideW = (wU * 0.3f).coerceIn(84f, 230f)
        val rowH = (hU * 0.24f).coerceIn(38f, 96f)
        val beside = min((wU - sideW - 8f) / shape, hU)
        val above = min(wU / shape, hU - rowH - 4f)
        val words = remember(word) { word.split(' ') }
        val wordEm = widestEm(listOf(word))
        val partEm = widestEm(words)

        /** How tall the bar comes out [thick], with the gap above it and its ends named [nameSize] (null: not named). */
        fun barRoom(thick: Float, nameSize: Float?) =
            if (bar == null) 0f else BAR_GAP + thick + (if (nameSize != null) BAR_NAME_GAP + box.line(nameSize) else 0f)
        if (beside >= above) {
            Canvas(Modifier.align(Alignment.CenterEnd).width((wU - sideW - 8f).u).fillMaxHeight(), picture)
            val wordSize = min((sideW * 0.2f).coerceIn(14f, 24f), sideW / wordEm)
            val thick = (sideW * 0.07f).coerceIn(8f, 16f)
            val nameSize = (sideW * 0.075f).coerceIn(13f, 16f)
            val size = box.capNumber(fitNumber("0.00", unit, sideW, hU * 0.5f), hU, 6f + box.line(wordSize) + barRoom(thick, nameSize))
            Column(Modifier.align(Alignment.BottomStart)) {
                Reading(value, unit, size)
                VSpace(6f)
                DText(word, wordSize, color = wordColor, weight = FontWeight.Bold, tracking = WORD_TRACKING)
                if (bar != null) BarStrip(bar, sideW, thick, nameSize)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Canvas(Modifier.weight(1f).fillMaxWidth(), picture)
                VSpace(4f)
                Row(Modifier.fillMaxWidth().height(rowH.u), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Reading(value, unit, box.capNumber(fitNumber("0.00", unit, wU * 0.58f, rowH), rowH, 0f))
                    // The bar's ends are only named where that leaves the word room to be read.
                    val thick = (rowH * 0.15f).coerceIn(8f, 16f)
                    val nameSize = (rowH * 0.18f).coerceIn(13f, 16f).takeIf { rowH >= 56f }
                    val wordRoom = rowH - barRoom(thick, nameSize)
                    // Two words go one above the other where on one line they'd be too small to read.
                    val most = min((rowH * 0.36f).coerceIn(13f, 26f), wordRoom / box.line(1f))
                    val oneLine = min(most, wU * 0.4f / wordEm)
                    val stack = words.size > 1 && oneLine < 15f
                    val wordSize = if (stack) min(min(most, wordRoom / box.line(2f)), wU * 0.4f / partEm) else oneLine
                    Column(horizontalAlignment = Alignment.End) {
                        for (line in if (stack) words else listOf(word)) DText(line, wordSize, color = wordColor, weight = FontWeight.Bold, tracking = WORD_TRACKING)
                        if (bar != null) BarStrip(bar, wU * 0.4f, thick, nameSize)
                    }
                }
            }
        }
    }
}

/** A [GaugeBar] [wU] wide and [thick], with the gap above it and its ends named under it at [nameSize] (null: not named). */
@Composable
private fun BarStrip(bar: GaugeBar, wU: Float, thick: Float, nameSize: Float?) {
    VSpace(BAR_GAP)
    Canvas(Modifier.width(wU.u).height(thick.u), onDraw = bar.draw)
    if (nameSize != null) {
        VSpace(BAR_NAME_GAP)
        Row(Modifier.width(wU.u)) {
            Label(bar.ends.first, size = nameSize)
            Spacer(Modifier.weight(1f))
            Label(bar.ends.second, size = nameSize)
        }
    }
}

private const val WORD_TRACKING = 0.06f
private const val BAR_GAP = 6f
private const val BAR_NAME_GAP = 3f

/** How wide the widest of [words] comes out in the skin's typeface, for a size of 1. */
@Composable
private fun widestEm(words: List<String>): Float {
    val measurer = rememberTextMeasurer()
    val style = dashStyle(100f, Color.White, FontWeight.Bold, WORD_TRACKING)
    val px = with(LocalDensity.current) { 100.u.toPx() }
    return remember(words, style, px) { words.maxOf { measurer.measure(it, style).size.width } / px }
}

@Composable
private fun Reading(value: String, unit: String, size: Float) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.Bottom) {
        Numeric(value, size, color = p.text)
        HSpace(max(3f, size * 0.05f))
        DText(unit, max(13f, size * 0.28f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold, tracking = 0.06f)
    }
}

/** Total G for a gauge's number: held if the readouts hold their peaks, counting up with the start-up sweep. */
@Composable
private fun totalG(ctx: WidgetContext): String {
    val g = ctx.state.gInfo
    return Fmt.g(max(if (ctx.hold) g.holdTotal else g.total, LocalIgnition.current.level * 1.2))
}

// ------------------------------------------------------------------------------- weight shift

/**
 * A glowing wireframe car that leans, dives and squats with the G on it, over four patches that
 * swell and heat up as the weight moves onto each tyre. The brake lights come on when you brake.
 * A bar under the word shows braking and acceleration: red to the left, green to the right, as
 * the pedals sit.
 */
@Composable
internal fun WeightShiftWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val neon = LocalSkin.current.neon(p)
    val ride = rideOf(ctx.state)
    val scene = remember { WeightScene(ride) }
    val frame = rememberMotion { dt -> scene.step(ride, dt) }
    val (word, color) = doing(ctx.state)
    val bar = GaugeBar("BRAKE" to "ACCEL") { eachFrame(frame) { scene.drawBar(this, p) } }
    Tile(modifier, label = "WEIGHT SHIFT") {
        PictureGauge(totalG(ctx), "G", word, color, shape = 2 * WireCar.REACH_X / (WireCar.REACH_UP + WireCar.REACH_DOWN), bar = bar) {
            eachFrame(frame) { scene.draw(this, p, neon) }
        }
    }
}

private class WeightScene(start: Ride) {
    private val car = WireCar()
    private val pen = GlowPen()
    private val patch = Path()
    private val track = Path()
    private val lat = Glide(start.lat)
    private val lon = Glide(start.lon)
    private val speed = Glide(start.speed)
    private var wheel = 0.4f
    private var sway = 0f
    private var rock = 0f
    private var sweep = 0f

    init {
        step(start, 0f)
    }

    fun step(r: Ride, dt: Float): Boolean {
        lat.step(r.lat, dt, r.gSpan)
        lon.step(r.lon, dt, r.gSpan)
        val v = speed.step(r.speed, dt, r.speedSpan)
        wheel = (wheel + patternStep(showSpin(v, 8f), dt, TURN / 4)) % TURN
        sway = (sway + 0.3f * min(1f, v / 5f) * dt) % TURN // the view drifts a little while you drive
        rock = r.sweep * sin(r.sweepPhase * 2 * TURN) // the start-up sweep rocks the car on its springs
        sweep = r.sweep
        return v > 0f || !lat.settled || !lon.settled || r.sweep > 0f
    }

    /**
     * Braking fills the bar left from the zero mark in red, accelerating fills it right in green.
     * Both run on one scale, so the same length is the same G, and the bar is full just where the
     * car stops diving (a G of braking) or squatting ([SQUAT_FULL]). The start-up sweep fills both ways.
     */
    fun drawBar(scope: DrawScope, p: Palette) = with(scope) {
        val w = size.width
        val h = size.height
        val thick = h * 0.7f
        val top = (h - thick) / 2
        val zero = w * DIVE_FULL / (DIVE_FULL + SQUAT_FULL)
        val g = lon.value
        val braking = max((-g / DIVE_FULL).coerceIn(0f, 1f), sweep) * zero
        val accel = max((g / SQUAT_FULL).coerceIn(0f, 1f), sweep) * (w - zero)
        // A soft glow round the lit part, then the bar itself, cut to a rounded track.
        if (braking > 1f) drawRoundRect(p.red, Offset(zero - braking - top, 0f), Size(braking + top, h), CornerRadius(h / 2), alpha = 0.22f)
        if (accel > 1f) drawRoundRect(p.green, Offset(zero, 0f), Size(accel + top, h), CornerRadius(h / 2), alpha = 0.22f)
        track.rewind()
        track.addRoundRect(RoundRect(0f, top, w, top + thick, CornerRadius(thick / 2)))
        clipPath(track) {
            drawRect(p.ledOff)
            if (braking > 0f) drawRect(p.red, Offset(zero - braking, top), Size(braking, thick))
            if (accel > 0f) drawRect(p.green, Offset(zero, top), Size(accel, thick))
            // A notch every quarter of a G.
            val notch = max(1.5f, thick * 0.16f)
            var q = -DIVE_FULL + 0.25f
            while (q < SQUAT_FULL - 0.01f) {
                if (abs(q) > 0.01f) {
                    val x = zero + q / (DIVE_FULL + SQUAT_FULL) * w
                    drawLine(p.bg.copy(alpha = 0.7f), Offset(x, top), Offset(x, top + thick), notch)
                }
                q += 0.25f
            }
        }
        drawLine(p.text, Offset(zero, 0f), Offset(zero, h), max(2f, h * 0.18f), cap = StrokeCap.Round)
    }

    fun draw(scope: DrawScope, p: Palette, neon: Color) = with(scope) {
        val m = min(size.width / (2 * WireCar.REACH_X), size.height / (WireCar.REACH_UP + WireCar.REACH_DOWN))
        val top = (size.height - m * (WireCar.REACH_UP + WireCar.REACH_DOWN)) / 2
        car.pose((lat.value + rock).coerceIn(-1.2f, 1.2f), lon.value.coerceIn(-DIVE_FULL, SQUAT_FULL), wheel, 0.6f + 0.1f * sin(sway), m, size.width / 2, top + m * WireCar.REACH_UP)
        val line = (m * 0.027f).coerceAtLeast(1.2f)
        val n = WireCar.PATCH_POINTS
        for (i in 0 until 4) {
            val load = car.loads[i]
            val hot = heat(neon, p.amber, p.red, (load - 1f) / 0.75f)
            patch.rewind()
            for (k in 0 until n) {
                val x = car.patches[(i * n + k) * 2]
                val y = car.patches[(i * n + k) * 2 + 1]
                if (k == 0) patch.moveTo(x, y) else patch.lineTo(x, y)
            }
            patch.close()
            drawPath(patch, hot, alpha = (0.1f + 0.2f * load).coerceIn(0.05f, 0.5f))
            val edge = (0.2f + 0.45f * load).coerceIn(0.2f, 1f)
            drawPath(patch, hot, 0.1f * edge, Stroke(line * 6f, join = StrokeJoin.Round))
            drawPath(patch, hot, 0.22f * edge, Stroke(line * 2.9f, join = StrokeJoin.Round))
            drawPath(patch, hot, edge, Stroke(line * 1.2f, join = StrokeJoin.Round))
        }
        pen.lines(this, car.wheels, car.wheels.size, lerp(p.text, p.tile, 0.35f), line * 0.9f, 0.8f, glow = false)
        pen.lines(this, car.body, car.body.size, neon, line)
        val braking = (-lon.value * 1.4f).coerceIn(0f, 1f)
        pen.lines(this, car.brakeLights, car.brakeLights.size, p.red, line * (1.4f + 2.2f * braking), 0.35f + 0.65f * braking)
    }

    private companion object {
        /** The G of braking that dives the car (and fills the bar) all the way, and of accelerating that squats it. */
        const val DIVE_FULL = 1f
        const val SQUAT_FULL = 0.6f
    }
}

// ------------------------------------------------------------------------------------ liquid G

/**
 * A porthole half full of glowing liquid. It climbs the side as you corner, exactly as a glass of
 * water would, so its surface meets the rim at your cornering G; braking lifts it and accelerating
 * drops it. It sloshes past and settles, and heats from the skin's colour to red as the G builds.
 */
@Composable
internal fun LiquidGWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val neon = LocalSkin.current.neon(p)
    val ride = rideOf(ctx.state)
    val scene = remember { LiquidScene(ride) }
    val frame = rememberMotion { dt -> scene.step(ride, dt) }
    val (word, color) = doing(ctx.state)
    val unit = 1.u
    val measurer = rememberTextMeasurer()
    val style = dashStyle(17f, p.label, FontWeight.SemiBold)
    val half = remember(style) { measurer.measure(".5", style) }
    val one = remember(style) { measurer.measure("1", style) }
    Tile(modifier, label = "LIQUID G") {
        PictureGauge(totalG(ctx), "G", word, color, shape = 1.18f) {
            eachFrame(frame) { scene.draw(this, p, neon, unit.toPx(), half, one) }
        }
    }
}

private class LiquidScene(start: Ride) {
    private val lat = Glide(start.lat)
    private val lon = Glide(start.lon)
    private val speed = Glide(start.speed)

    /** The surface's angle (radians) and how far it's lifted (in radii, down positive). */
    private val tilt = Spring(34f, 2.1f).apply { settle(atan(-start.lat)) }
    private val lift = Spring(30f, 2.4f).apply { settle(start.lon * LIFT) }
    private var t = 2f
    private var full = 0f
    private val fill = Path()
    private val glass = Path()
    private val pen = GlowPen()
    private val edge = FloatArray(COLUMNS * 4)
    private val bubbleX: FloatArray
    private val bubbleY: FloatArray
    private val bubbleR: FloatArray

    init {
        val random = Random(5)
        bubbleX = FloatArray(BUBBLES) { random.nextFloat() * 1.6f - 0.8f }
        bubbleY = FloatArray(BUBBLES) { random.nextFloat() }
        bubbleR = FloatArray(BUBBLES) { 0.012f + random.nextFloat() * 0.024f }
        step(start, 0f)
    }

    fun step(r: Ride, dt: Float): Boolean {
        lat.step(r.lat, dt, r.gSpan)
        lon.step(r.lon, dt, r.gSpan)
        val v = speed.step(r.speed, dt, r.speedSpan)
        tilt.step(atan(-lat.value), dt)
        lift.step(lon.value * LIFT, dt)
        full = r.sweep
        val moving = v > 0f || r.sweep > 0f || abs(tilt.v) > 0.004f || abs(lift.v) > 0.004f || !lat.settled || !lon.settled
        if (moving) {
            t += dt
            for (i in 0 until BUBBLES) {
                bubbleY[i] -= dt * (0.08f + bubbleR[i] * 3f + 0.25f * hypot(lat.value, lon.value))
                if (bubbleY[i] < 0f) bubbleY[i] += 1f
            }
        }
        return moving
    }

    /** Ripples die away as the car comes to rest. */
    private fun ripple() = 0.018f * min(1f, speed.value / 4f) + min(0.1f, abs(tilt.v) * 0.036f + abs(lift.v) * 0.03f)

    /** The surface at [x], in radii from the middle, down positive. */
    private fun surface(x: Float, wave: Float, phase: Float): Float =
        LEVEL + lift.x - full * 1.3f - tan(tilt.x.coerceIn(-1.1f, 1.1f)) * x +
            wave * (sin(x * 5.6f + t * 5.2f + phase * 2f) + 0.5f * sin(x * 10.4f - t * 3.7f + phase))

    fun draw(scope: DrawScope, p: Palette, neon: Color, u: Float, half: TextLayoutResult, one: TextLayoutResult) = with(scope) {
        val marked = min(size.width / 2 - 26 * u, size.height / 2 - 4 * u) >= 48 * u
        val r = if (marked) min(size.width / 2 - 26 * u, size.height / 2 - 4 * u) else min(size.width, size.height) / 2 - 4 * u
        val c = center
        val g = hypot(lat.value, lon.value)
        val liquid = heat(neon, p.amber, p.red, (g - 0.35f) / 0.7f)
        val wave = ripple()

        drawCircle(lerp(p.tile, Color.Black, 0.45f), r, c)
        glass.rewind()
        glass.addOval(Rect(c, r))
        clipPath(glass) {
            for (back in 1 downTo 0) {
                fill.rewind()
                fill.moveTo(c.x - r, c.y + 3 * r)
                for (i in 0..COLUMNS) {
                    val x = -1f + 2f * i / COLUMNS
                    fill.lineTo(c.x + x * r, c.y + (surface(x, wave, back.toFloat()) - back * 0.06f) * r)
                }
                fill.lineTo(c.x + r, c.y + 3 * r)
                fill.close()
                if (back == 1) drawPath(fill, lerp(liquid, p.tile, 0.6f))
                else drawPath(fill, Brush.verticalGradient(listOf(liquid, lerp(liquid, p.tile, 0.72f)), c.y - r * 0.4f, c.y + r))
            }
            for (i in 0 until BUBBLES) {
                val x = bubbleX[i]
                val floor = sqrt(1f - x * x)
                val top = surface(x, wave, 0f).coerceIn(-floor, floor)
                if (floor - top > 0.12f) drawCircle(Color.White, bubbleR[i] * r, Offset(c.x + x * r, c.y + (top + bubbleY[i] * (floor - top)) * r), alpha = 0.26f)
            }
            for (i in 0 until COLUMNS) {
                val x1 = -1f + 2f * i / COLUMNS
                val x2 = -1f + 2f * (i + 1) / COLUMNS
                edge[i * 4] = c.x + x1 * r
                edge[i * 4 + 1] = c.y + surface(x1, wave, 0f) * r
                edge[i * 4 + 2] = c.x + x2 * r
                edge[i * 4 + 3] = c.y + surface(x2, wave, 0f) * r
            }
            pen.lines(this, edge, edge.size, lerp(liquid, p.text, 0.5f), max(1.5f, r * 0.02f))
        }

        // The glass: its rim, and a highlight where it catches the light.
        drawCircle(p.label, r + 1.5f * u, c, alpha = 0.16f, style = Stroke(7 * u))
        drawCircle(lerp(p.label, p.tile, 0.2f), r + 1.5f * u, c, style = Stroke(2.2f * u))
        drawArc(
            Color.White, 205f, 48f, false, Offset(c.x - r * 0.86f, c.y - r * 0.86f), Size(r * 1.72f, r * 1.72f),
            alpha = 0.13f, style = Stroke(r * 0.05f, cap = StrokeCap.Round),
        )
        if (!marked) return@with
        // Marks where the surface meets the rim at each quarter of a G.
        for (side in -1..1 step 2) for (q in 0..4) {
            val slope = q / 4f
            val x = (LEVEL * slope + sqrt(LEVEL * LEVEL * slope * slope - (1 + slope * slope) * (LEVEL * LEVEL - 1))) / (1 + slope * slope)
            val y = LEVEL - slope * x
            val big = q % 2 == 0
            val from = r + 6 * u
            val to = r + (if (big) 13 else 10) * u
            drawLine(
                if (big) p.text else p.label, Offset(c.x + side * x * from, c.y + y * from), Offset(c.x + side * x * to, c.y + y * to),
                (if (big) 2.4f else 1.6f) * u,
            )
            val text = when (q) { 2 -> half; 4 -> one; else -> null } ?: continue
            val at = Offset(c.x + side * x * (to + 10 * u), c.y + y * (to + 10 * u))
            drawText(text, topLeft = Offset(at.x - text.size.width / 2f, at.y - text.size.height / 2f))
        }
    }

    private companion object {
        const val COLUMNS = 44
        const val BUBBLES = 12

        /** The surface at rest, a little below the middle, and how far a G of braking lifts it. */
        const val LEVEL = 0.15f
        const val LIFT = 0.48f
    }
}
