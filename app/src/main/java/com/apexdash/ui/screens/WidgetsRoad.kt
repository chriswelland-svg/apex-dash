package com.apexdash.ui.screens

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.apexdash.core.Fmt
import com.apexdash.core.M_TO_FT
import com.apexdash.core.UnitSystem
import com.apexdash.core.motion.RoadGlide
import com.apexdash.core.motion.headingAt
import com.apexdash.core.physics.TiltSource
import com.apexdash.core.physics.tiltDrawn
import com.apexdash.core.road.Bend
import com.apexdash.core.road.BendFinder
import com.apexdash.core.road.BendShape
import com.apexdash.core.road.RoadAhead
import com.apexdash.core.road.RoadInfo
import com.apexdash.core.road.Stretch
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.eachFrame
import com.apexdash.ui.components.glowPath
import com.apexdash.ui.components.rememberMotion
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.u
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** True in the widget picker: a widget with nothing to show yet shows what it would look like. */
val LocalWidgetSample = staticCompositionLocalOf { false }

// ----------------------------------------------------------------------------------- co-driver

/** What CO-DRIVER is saying. [distance] is empty once you're in the bend. */
private data class PaceCall(
    val word: String,
    val grade: Int,
    val distance: String = "",
    val note: String? = null,
    val then: String? = null,
)

private fun sideOf(b: Bend) = if (b.right) "RIGHT" else "LEFT"

private fun nameOf(b: Bend) = when {
    b.hairpin -> "HAIRPIN ${sideOf(b)}"
    b.square -> "SQUARE ${sideOf(b)}"
    else -> sideOf(b)
}

/** To the nearest ten feet or five metres (fifty feet or ten metres further off), so it counts down instead of flickering. */
private fun roadDistance(m: Double, units: UnitSystem): String {
    val v = max(0.0, if (units == UnitSystem.IMPERIAL) m * M_TO_FT else m)
    val step = if (units == UnitSystem.IMPERIAL) (if (v >= 600) 50 else 10) else (if (v >= 200) 10 else 5)
    return ((v / step).roundToInt() * step).toString()
}

private fun paceCall(ahead: RoadAhead, carM: Double, units: UnitSystem): PaceCall? {
    val i = ahead.bends.indexOfFirst { it.endM > carM }
    if (i < 0) return null
    val b = ahead.bends[i]
    val next = ahead.bends.getOrNull(i + 1)
    val note = when {
        b.shape == BendShape.TIGHTENS -> "TIGHTENS"
        b.shape == BendShape.OPENS -> "OPENS"
        b.long -> "LONG"
        else -> null
    }
    return PaceCall(
        nameOf(b), b.grade, if (b.startM > carM) roadDistance(b.startM - carM, units) else "", note,
        next?.let { "THEN ${nameOf(it)}${if (it.grade > 1) " ${it.grade}" else ""}" },
    )
}

/** How serious a bend is: red for the tight ones, amber for the middling, green for the quick. */
private fun gradeColor(p: Palette, grade: Int): Color = when {
    grade <= 2 -> p.red
    grade <= 4 -> p.amber
    else -> p.green
}

/**
 * A rally co-driver: the next bend before you get to it, on any road you've driven before. Which way it goes,
 * how tight it is (1 for a hairpin to 6 for barely a bend), how far off it is and what comes after, beside the
 * road itself unrolling in front of the car. It stops at a junction where you've gone both ways, because it
 * can't know which you'll take. VOICE reads the bends out.
 */
@Composable
internal fun CoDriverWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val units = ctx.units
    val info = ctx.state.road
    val ahead = info?.ahead ?: if (LocalWidgetSample.current) SampleRoad else null
    val scene = remember { PaceScene(ahead) }
    // Set as the picture moves, but only when the words change, so the panel isn't laid out afresh every frame.
    var call by remember { mutableStateOf(ahead?.let { paceCall(it, scene.carM, units) }) }
    val frame = rememberMotion { dt ->
        val moving = scene.step(ahead, dt)
        val now = ahead?.let { paceCall(it, scene.carM, units) }
        if (now != call) call = now
        moving
    }
    val unit = 1.u
    Tile(
        modifier, label = "CO-DRIVER", labelRight = if (ctx.coDriverVoice) "VOICE ON" else "VOICE OFF",
        labelRightColor = if (ctx.coDriverVoice) p.accent else p.textDim, onLabelRight = ctx.actions.toggleCoDriverVoice,
        scene = { eachFrame(frame) { scene.draw(this, p, unit.toPx()) } },
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val textW = wU * TEXT_SHARE
            val small = (hU * 0.08f).coerceIn(13f, 21f)
            val said = call
            Column(Modifier.width(textW.u).fillMaxHeight()) {
                when {
                    ahead == null -> {
                        val (title, body) = when {
                            info?.loading == true -> "READING" to "Going over your saved drives."
                            ctx.state.speedMps < 3.0 -> "READY" to "Calls the bends on roads you've driven before."
                            else -> "NEW ROAD" to "Drive it once and it'll call the bends next time."
                        }
                        VSpace(4f)
                        DText(title, fitWord("NEW ROAD", textW, hU * 0.24f), color = p.textDim, weight = FontWeight.ExtraBold, tracking = 0.03f)
                        VSpace(6f)
                        DText(body, (hU * 0.1f).coerceIn(15f, 22f), color = p.textDim, weight = FontWeight.Medium, maxLines = 5)
                        Spacer(Modifier.weight(1f))
                        val known = info?.knownM ?: 0.0
                        if (known > 800) DText("KNOWS ${Fmt.distance(known, units)} ${Fmt.distanceUnit(units)}", small, color = p.label, weight = FontWeight.SemiBold, tracking = 0.04f)
                    }
                    said == null -> {
                        VSpace(4f)
                        DText("CLEAR", fitWord("CLEAR", textW, hU * 0.3f), color = p.green, weight = FontWeight.ExtraBold, tracking = 0.03f)
                        VSpace(6f)
                        DText(if (ahead.road.toFork) "As far as the next junction." else "No bends coming up.", (hU * 0.1f).coerceIn(15f, 22f), color = p.textDim, weight = FontWeight.Medium, maxLines = 3)
                    }
                    else -> PaceWords(said, units, textW, hU, small)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.PaceWords(c: PaceCall, units: UnitSystem, wU: Float, hU: Float, small: Float) {
    val p = LocalPalette.current
    val color = gradeColor(p, c.grade)
    val box = lineBox()
    val word = min(fitWord(c.word, wU, hU * 0.17f), 40f)
    val distance = (hU * 0.17f).coerceIn(20f, 64f)
    val number = box.capNumber(min(hU * 0.56f, wU * 0.95f), hU, box.line(word) + box.line(distance) + box.line(small) + 8f)
    DText(c.word, word, color = color, weight = FontWeight.ExtraBold, tracking = 0.03f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Numeric(c.grade.toString(), number, color = p.text)
        if (c.note != null) {
            HSpace(8f)
            DText(c.note, min(small * 1.15f, (wU - number * 0.6f) / (c.note.length * 0.68f)).coerceAtLeast(11f), color = color, weight = FontWeight.Bold, tracking = 0.03f)
        }
    }
    Spacer(Modifier.weight(1f))
    if (c.distance.isEmpty()) {
        DText("NOW", distance, color = color, weight = FontWeight.ExtraBold, tracking = 0.04f)
    } else {
        Row(verticalAlignment = Alignment.Bottom) {
            Numeric(c.distance, distance, color = p.text)
            HSpace(4f)
            DText(if (units == UnitSystem.IMPERIAL) "FT" else "M", max(13f, distance * 0.42f), Modifier.padding(bottom = (distance * 0.08f).u), p.label, FontWeight.SemiBold)
        }
    }
    VSpace(3f)
    DText(c.then ?: " ", min(small, wU / ((c.then?.length ?: 1) * 0.6f)).coerceAtLeast(11f), color = p.label, weight = FontWeight.SemiBold, tracking = 0.03f)
}

/** The share of the panel the words take; the road has the rest. */
private const val TEXT_SHARE = 0.5f

/** The road from above, unrolling past the car, with each bend in the colour of its grade. */
private class PaceScene(start: RoadAhead?) {
    private val glide = RoadGlide()
    private var ahead: RoadAhead? = null
    private var viewM = DEFAULT_VIEW_M

    /** The road from the car on, in metres across (right positive) and ahead, as it lies from the driver's seat. */
    private val across = FloatArray(POINTS)
    private val onward = FloatArray(POINTS)
    private var count = 0
    private var stepM = 1f

    /** How far the picture is moved across, in metres, to keep the road in the middle of its half. */
    private var shiftM = 0f
    private val band = Path()
    private val piece = Path()
    private val layer = Paint()

    val carM: Double get() = glide.carM

    init {
        if (start != null) viewM = viewFor(start)
        step(start, 0f)
        shiftM = middleM()
    }

    /** Seven seconds of road, so there's more of it the faster you go. */
    private fun viewFor(a: RoadAhead) = (a.speedMps.toFloat() * 7f).coerceIn(105f, 250f)

    fun step(a: RoadAhead?, dt: Float): Boolean {
        ahead = a
        val want = if (a == null) DEFAULT_VIEW_M else viewFor(a)
        viewM += (want - viewM) * min(1f, dt * 1.5f)
        val moving = glide.step(a, dt)
        walk()
        val shift = middleM()
        shiftM += (shift - shiftM) * min(1f, dt * 1.8f)
        return moving || abs(want - viewM) > 1f || abs(shift - shiftM) > 0.3f
    }

    /** Goes up the road from the car, turning as it turns. */
    private fun walk() {
        val a = ahead
        stepM = viewM * 1.12f / (POINTS - 1)
        count = 0
        var x = 0f
        var y = 0f
        val facing = a?.road?.headingAt(glide.carM) ?: 0f
        for (i in 0 until POINTS) {
            val m = glide.carM + i * stepM
            if (a != null && m > a.road.endM) break
            across[count] = x
            onward[count] = y
            count++
            val turn = if (a == null) 0f else a.road.headingAt(m + stepM / 2) - facing
            x += sin(turn) * stepM
            y += cos(turn) * stepM
        }
    }

    /** What to move the picture by so the road in view is centred: left for a right-hand bend. */
    private fun middleM(): Float {
        var left = 0f
        var right = 0f
        for (i in 0 until count) {
            left = min(left, across[i])
            right = max(right, across[i])
        }
        return -(left + right) / 2
    }

    fun draw(scope: DrawScope, p: Palette, u: Float) = with(scope) {
        val w = size.width
        val h = size.height
        val edge = w * TEXT_SHARE
        val half = (w - edge) / 2
        val carY = h * 0.84f
        val scale = (carY - 16 * u) / viewM
        val wide = (scale * 8f).coerceIn(11 * u, 26 * u)
        val carX = edge + half + (shiftM * scale).coerceIn(-(half - wide - 8 * u).coerceAtLeast(0f), (half - wide - 8 * u).coerceAtLeast(0f))
        val a = ahead
        val n = count
        if (n < 2) return@with
        fun x(i: Int) = carX + across[i] * scale
        fun y(i: Int) = carY - onward[i] * scale
        // On a layer of its own, so it can fade away at the top and behind the words whatever the panel looks like there.
        drawContext.canvas.saveLayer(Rect(edge * 0.5f, 0f, w, h), layer)
        band.rewind()
        band.moveTo(carX, h + wide)
        for (i in 0 until n) band.lineTo(x(i), y(i))
        // The tarmac, between its edges, fading out where the view (or the memory) ends.
        val kerb = lerp(p.tile, p.label, if (a == null) 0.18f else 0.34f)
        val tarmac = lerp(p.tile, Color.Black, 0.45f)
        drawPath(band, kerb, style = Stroke(wide + 3.5f * u, cap = StrokeCap.Butt, join = StrokeJoin.Round))
        drawPath(band, tarmac, style = Stroke(wide, cap = StrokeCap.Butt, join = StrokeJoin.Round))

        // Down the middle: a faint line on the straights, and each bend lit up in its own colour.
        var from = 0
        while (from < n - 1) {
            val bend = bendAt(a, glide.carM + (from + 0.5) * stepM)
            var to = from + 1
            while (to < n - 1 && bendAt(a, glide.carM + (to + 0.5) * stepM) === bend) to++
            piece.rewind()
            piece.moveTo(x(from), y(from))
            for (i in from + 1..to) piece.lineTo(x(i), y(i))
            if (bend == null) drawPath(piece, p.label, if (a == null) 0.25f else 0.5f, Stroke(1.6f * u, join = StrokeJoin.Round))
            else glowPath(piece, gradeColor(p, bend.grade), (wide * 0.26f).coerceAtLeast(3 * u))
            from = to
        }
        drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = h * 0.05f, endY = h * 0.26f), size = Size(w, h * 0.26f), blendMode = BlendMode.DstOut)
        drawRect(Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = edge * 0.62f, endX = edge * 1.04f), size = Size(edge * 1.04f, h), blendMode = BlendMode.DstOut)
        drawContext.canvas.restore()

        // The car: an arrowhead.
        val c = (wide * 0.62f).coerceIn(9 * u, 17 * u)
        val arrow = Path().apply {
            moveTo(carX, carY - c * 1.1f)
            lineTo(carX + c * 0.85f, carY + c)
            lineTo(carX, carY + c * 0.55f)
            lineTo(carX - c * 0.85f, carY + c)
            close()
        }
        drawPath(arrow, Color.Black, alpha = 0.5f, style = Stroke(5 * u, join = StrokeJoin.Round))
        drawPath(arrow, p.text)
    }

    private fun bendAt(a: RoadAhead?, m: Double): Bend? = a?.bends?.firstOrNull { m >= it.startM && m <= it.endM }

    private companion object {
        const val POINTS = 64
        const val DEFAULT_VIEW_M = 130f
    }
}

/** For the widget picker: a right 4 coming up, then a hairpin left. */
private val SampleRoad: RoadAhead by lazy {
    val step = BendFinder.STEP_M
    var turned = 0.0
    val heading = FloatArray(90) { i ->
        val m = i * step
        val curve = when {
            m in 100.0..200.0 -> 1 / 92.0
            m in 245.0..300.0 -> -1 / 18.0
            else -> 0.0
        }
        turned += curve * step
        turned.toFloat()
    }
    RoadAhead(0, 0L, 55.0, 0.0, BendFinder.find(0.0, heading), Stretch(0.0, heading, 400.0, toFork = false))
}

// ---------------------------------------------------------------------------------------- tilt

/** The car side on (backwards to forwards, up) and from behind (across, up), in metres. */
private val SIDE_ON = floatArrayOf(
    -2.2f, 0.36f, -2.25f, 0.8f, -2.1f, 1.0f, -1.5f, 1.05f, -0.75f, 1.42f, 0.2f, 1.42f, 0.98f, 1.0f, 2.02f, 0.82f, 2.22f, 0.55f, 2.15f, 0.36f,
)
private val SIDE_WINDOW = floatArrayOf(-1.32f, 1.08f, -0.7f, 1.34f, 0.16f, 1.34f, 0.78f, 1.04f)
private val FROM_BEHIND = floatArrayOf(
    -0.84f, 0.32f, -0.88f, 0.75f, -0.8f, 1.0f, -0.56f, 1.42f, 0.56f, 1.42f, 0.8f, 1.0f, 0.88f, 0.75f, 0.84f, 0.32f,
)
private val REAR_WINDOW = floatArrayOf(-0.68f, 1.04f, -0.5f, 1.34f, 0.5f, 1.34f, 0.68f, 1.04f)

/** Real tilts, in degrees, that get a mark beside the picture: 10 and 20 longer. */
private val TILT_MARKS = floatArrayOf(2f, 5f, 10f, 15f, 20f, 30f)

/**
 * How the car is sitting: nose up or down, and leaning left or right, as an off-roader's display shows it.
 * It needs the head unit's motion sensor. Without one, GPS height still gives the hill, but not the lean.
 * Parked somewhere flat, SET LEVEL tells it what level looks like.
 */
@Composable
internal fun TiltWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val t = s.tilt
    val sensor = t?.source == TiltSource.SENSOR
    val parked = sensor && s.speedMps < 0.5
    Tile(
        modifier, label = "TILT",
        labelRight = when {
            parked -> "SET LEVEL"
            t?.source == TiltSource.GPS -> "GPS"
            else -> null
        },
        labelRightColor = if (parked) null else p.textDim,
        onLabelRight = if (parked) ctx.actions.setLevel else null,
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val tall = maxHeight.value > maxWidth.value * 1.15f
            val ms = if (sensor) 220 else 900
            val pitch: @Composable (Modifier) -> Unit = { m ->
                TiltView(t?.pitchDeg, side = true, if ((t?.pitchDeg ?: 0.0) > 0) "NOSE UP" else "NOSE DOWN", "WAITING", ms, m)
            }
            val roll: @Composable (Modifier) -> Unit = { m ->
                TiltView(t?.rollDeg, side = false, if ((t?.rollDeg ?: 0.0) > 0) "LEANS RIGHT" else "LEANS LEFT", "NO SENSOR", ms, m)
            }
            if (tall) {
                Column(Modifier.fillMaxSize(), Arrangement.spacedBy(8.u)) {
                    pitch(Modifier.weight(1f).fillMaxWidth())
                    roll(Modifier.weight(1f).fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxSize(), Arrangement.spacedBy((maxWidth.value / d.scale * 0.04f).u)) {
                    pitch(Modifier.weight(1f).fillMaxHeight())
                    roll(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

/**
 * One half of TILT: the car side on (nose up or down) or from behind (leaning), standing on its slope
 * across a dashed level line. It's drawn steeper than it is ([tiltDrawn]) so that a degree or two
 * shows, and an arc at each end sweeps from level to the slope against marks that read true. Under
 * it, the real angle to a tenth of a degree. [angle] is in degrees, nose up or leaning right positive.
 */
@Composable
private fun TiltView(angle: Double?, side: Boolean, word: String, missing: String, ms: Int, modifier: Modifier) {
    val p = LocalPalette.current
    // Only read while drawing, so the picture turns without being laid out again.
    val settling = animateFloatAsState(angle?.toFloat() ?: 0f, tween(ms, easing = LinearOutSlowInEasing), label = "tilt")
    val ign = LocalIgnition.current
    val tenths = angle?.let { (abs(it) * 10).roundToInt() }
    val warn = when {
        tenths == null -> null
        tenths >= 300 -> p.red
        tenths >= 200 -> p.amber
        else -> null
    }
    val unit = 1.u
    val body = remember { Path() }
    BoxWithConstraints(modifier) {
        val d = LocalDims.current
        val wU = maxWidth.value / d.scale
        val hU = maxHeight.value / d.scale
        val box = lineBox()
        val small = min((hU * 0.075f).coerceIn(12f, 19f), wU / ("LEANS RIGHT".length * 0.62f)).coerceAtLeast(11f)
        val number = min((hU * 0.2f).coerceIn(24f, 74f), wU * 0.9f / 2.3f)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.weight(1f).fillMaxWidth()) {
                val u = unit.toPx()
                val r = min(size.width / 2 - 13 * u, size.height * 0.42f / 0.68f).coerceAtLeast(8 * u)
                val mid = Offset(size.width / 2, size.height * 0.56f)
                val drawn = tiltDrawn(settling.value) + ign.level * 26f * sin(ign.phase * TURN) // the start-up sweep rocks the car
                val turn = if (side) -drawn else drawn
                val known = angle != null || ign.level > 0f
                val ground = if (known) warn ?: p.accent else p.faint
                val ink = if (known) p.text else p.faint
                clipRect {
                    // Level: a dashed line straight across, with marks either side of it at each end.
                    drawLine(p.label, Offset(0f, mid.y), Offset(size.width, mid.y), 1.4f * u, alpha = 0.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * u, 5 * u)))
                    for (end in 0..1) {
                        val out = if (end == 0) 1f else -1f
                        fun at(deg: Float, from: Float, to: Float): Pair<Offset, Offset> {
                            val a = deg * PI.toFloat() / 180
                            val way = Offset(out * cos(a), -sin(a))
                            return (mid + way * (r + from)) to (mid + way * (r + to))
                        }
                        val (a0, b0) = at(0f, -4 * u, 12 * u)
                        drawLine(p.text, a0, b0, 2.4f * u, alpha = if (known) 1f else 0.5f)
                        for (m in TILT_MARKS) for (sign in -1..1 step 2) {
                            val major = m == 10f || m == 20f
                            val (a, b) = at(sign * tiltDrawn(m), 4 * u, (if (major) 11 else 8) * u)
                            drawLine(p.label, a, b, (if (major) 1.8f else 1.2f) * u, alpha = 0.85f)
                        }
                    }

                    // The slope, fading away under it, and the car on it.
                    rotate(turn, mid) {
                        val deep = r * 0.6f
                        drawRect(
                            Brush.verticalGradient(listOf(ground.copy(alpha = 0.3f), ground.copy(alpha = 0f)), mid.y, mid.y + deep),
                            Offset(mid.x - r, mid.y), Size(2 * r, deep),
                        )
                        drawLine(ground, Offset(mid.x - r - 12 * u, mid.y), Offset(mid.x + r + 12 * u, mid.y), 2.6f * u)
                        translate(mid.x, mid.y) {
                            val z = if (side) r * 1.5f / 4.47f else r * 1.0f / 1.76f
                            val line = max(1.6f * u, r * 0.024f)
                            val dark = lerp(p.tile, Color.Black, 0.35f)
                            fun outline(shape: FloatArray, close: Boolean = true) {
                                body.rewind()
                                for (i in 0 until shape.size / 2) {
                                    val x = shape[i * 2] * z
                                    val y = -shape[i * 2 + 1] * z
                                    if (i == 0) body.moveTo(x, y) else body.lineTo(x, y)
                                }
                                if (close) body.close()
                            }
                            outline(if (side) SIDE_ON else FROM_BEHIND)
                            drawPath(body, dark)
                            drawPath(body, ink, style = Stroke(line, join = StrokeJoin.Round))
                            outline(if (side) SIDE_WINDOW else REAR_WINDOW, close = false)
                            drawPath(body, ink, alpha = 0.55f, style = Stroke(line * 0.8f, join = StrokeJoin.Round))
                            val lamp = if (known) p.red else p.faint
                            if (side) {
                                for (x in floatArrayOf(-1.3f, 1.35f)) {
                                    val hub = Offset(x * z, -0.33f * z)
                                    drawCircle(dark, 0.33f * z, hub)
                                    drawCircle(if (known) p.label else p.faint, 0.33f * z, hub, style = Stroke(line))
                                    drawCircle(if (known) p.label else p.faint, 0.12f * z, hub)
                                }
                                // Which way it faces: a tail light at the back, a headlight at the front.
                                drawLine(lamp, Offset(-2.2f * z, -0.92f * z), Offset(-2.18f * z, -0.74f * z), line * 1.8f, StrokeCap.Round)
                                drawLine(if (known) p.amber else p.faint, Offset(2.08f * z, -0.66f * z), Offset(2.16f * z, -0.6f * z), line * 1.8f, StrokeCap.Round)
                            } else {
                                for (x in floatArrayOf(-0.68f, 0.68f)) {
                                    drawRect(if (known) p.label else p.faint, Offset((x - 0.12f) * z, -0.34f * z), Size(0.24f * z, 0.34f * z))
                                    drawRect(lamp, Offset((x * 0.92f - 0.15f) * z, -0.9f * z), Size(0.3f * z, 0.12f * z))
                                }
                            }
                        }
                    }

                    // From level to the slope, at each end.
                    if (known) for (start in floatArrayOf(0f, 180f)) {
                        drawArc(ground, start, turn, useCenter = false, topLeft = mid - Offset(r, r), size = Size(2 * r, 2 * r), style = Stroke(6 * u))
                    }
                }
            }
            VSpace(2f)
            Row(verticalAlignment = Alignment.Top) {
                Numeric(tenths?.let(::tiltText) ?: "—", box.capNumber(number, hU, hU * 0.45f), color = warn ?: if (tenths == null) p.faint else p.text)
                if (tenths != null) DText("°", number * 0.56f, color = p.label, weight = FontWeight.SemiBold)
            }
            VSpace(2f)
            DText(
                when {
                    tenths == null -> missing
                    tenths < 5 -> "LEVEL"
                    else -> word
                },
                small, color = if (tenths == null) p.label else p.accent, weight = FontWeight.Bold, tracking = 0.04f, align = TextAlign.Center,
            )
        }
    }
}

/** A tilt to a tenth of a degree up to 10°, and to the degree from there. */
private fun tiltText(tenths: Int): String = if (tenths < 100) "${tenths / 10}.${tenths % 10}" else "${(tenths + 5) / 10}"
