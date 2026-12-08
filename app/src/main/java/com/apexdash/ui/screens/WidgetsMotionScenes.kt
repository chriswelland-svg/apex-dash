package com.apexdash.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import com.apexdash.core.Fmt
import com.apexdash.core.motion.Glide
import com.apexdash.core.motion.HeadingGlide
import com.apexdash.core.motion.NeonRoad
import com.apexdash.core.motion.StarField
import com.apexdash.core.motion.patternStep
import com.apexdash.core.sun.Sun
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.GlowPen
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.dimmed
import com.apexdash.ui.components.eachFrame
import com.apexdash.ui.components.lightLevel
import com.apexdash.ui.components.rememberMotion
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.u
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Darkens the panel's top left corner, softly, as far as the text there reaches ([right], [bottom]),
 * so it reads whatever passes behind it.
 */
private fun DrawScope.shade(color: Color, right: Float, bottom: Float) {
    val c = Offset(right / 2, bottom / 2)
    val reach = right * 1.2f
    scale(1f, bottom / right, c) {
        drawCircle(
            Brush.radialGradient(
                0.42f to color.copy(alpha = 0.88f), 0.6f to color.copy(alpha = 0.62f), 0.8f to color.copy(alpha = 0.2f), 1f to color.copy(alpha = 0f),
                center = c, radius = reach,
            ),
            reach, c,
        )
    }
}

/** The panel's own colour, [down] the way from its top (0) to its bottom (1). */
private fun Palette.tileAt(down: Float): Color = lerp(tileTop, tile, down)

// ----------------------------------------------------------------------------------- neon road

/** Where the sun is: compass bearing and height above the horizon, in degrees. */
private class SunSpot(val bearing: Float, val height: Float)

/**
 * A neon road that rushes by at your speed and bends with your turns, under a horizon that swings
 * round with your heading. The sun is where the real one is (it sets when it really sets), with
 * stars after dark. The grid turns red as you brake.
 */
@Composable
internal fun NeonRoadWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    val s = ctx.state
    val ride = rideOf(s)
    val heading = s.headingDeg?.toFloat()
    val lat = s.lat
    val lon = s.lon
    // Worked out once a minute (and when you've moved a few km), like the sunset countdown.
    val sun = remember(s.utcMs / 60_000, lat?.let { (it * 20).roundToInt() }, lon?.let { (it * 20).roundToInt() }) {
        if (lat == null || lon == null || s.utcMs <= 0) null
        else SunSpot(Sun.azimuthDeg(s.utcMs, lat, lon).toFloat(), Sun.elevationDeg(s.utcMs, lat, lon).toFloat())
    }
    val scene = remember { RoadScene(ride, heading) }
    val frame = rememberMotion { dt -> scene.step(ride, heading, dt) }
    val none = noSpeed(s)
    // How much of the panel is under the title, and how big the number in it is: what to shade.
    var room by remember { mutableIntStateOf(0) }
    var number by remember { mutableStateOf(IntSize.Zero) }
    val unit = 1.u
    Tile(modifier, label = "NEON ROAD", scene = {
        eachFrame(frame) { scene.draw(this, p, skin.neon(p), skin.neon2(p), sun) }
        val u = unit.toPx()
        shade(lerp(p.tile, Color.Black, 0.2f), 16 * u + number.width, size.height - 12 * u - room + number.height)
    }) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onSizeChanged { room = it.height }) {
            val d = LocalDims.current
            val size = fitNumber("188", Fmt.speedUnit(ctx.units), maxWidth.value / d.scale * 0.42f, maxHeight.value / d.scale * 0.42f)
            Row(Modifier.padding(top = 2.u).onSizeChanged { number = it }, verticalAlignment = Alignment.Bottom) {
                Numeric(if (none) "—" else countingSpeed(s, ctx.units).toString(), size, color = if (none) p.faint else p.text)
                HSpace(max(4f, size * 0.06f))
                DText(Fmt.speedUnit(ctx.units), max(14f, size * 0.26f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold, tracking = 0.08f)
            }
        }
    }
}

private class RoadScene(start: Ride, startHeading: Float?) {
    private val lat = Glide(start.lat)
    private val lon = Glide(start.lon)
    private val speed = Glide(start.speed)
    private val bend = Glide(NeonRoad.bend(start.lat, start.speed))
    private val heading = HeadingGlide().apply { step(startHeading, 0f, 1f) }
    private var along = 2f
    private var sweep = 0f
    private val pen = GlowPen()
    private val path = Path()
    private val grid = FloatArray((2 * MAX_LANES + 1) * 4)
    private val edges = FloatArray(2 * 4)
    private val ridge = FloatArray(RIDGE * 4)
    private val starBearing: FloatArray
    private val starHeight: FloatArray

    init {
        val random = Random(11)
        starBearing = FloatArray(STARS) { random.nextFloat() * TURN }
        starHeight = FloatArray(STARS) { random.nextFloat() }
        step(start, startHeading, 0f)
    }

    fun step(r: Ride, to: Float?, dt: Float): Boolean {
        lat.step(r.lat, dt, r.gSpan)
        lon.step(r.lon, dt, r.gSpan)
        val v = speed.step(r.speed, dt, r.speedSpan)
        bend.step(NeonRoad.bend(r.lat, r.speed), dt, r.gSpan)
        heading.step(to, dt, r.speedSpan)
        sweep = r.sweep
        along = (along + patternStep(max(v, r.sweep * 40f), dt, LINE_M)) % REPEAT_M
        return v > 0f || r.sweep > 0f || !lat.settled || !lon.settled || !bend.settled || !heading.settled
    }

    fun draw(scope: DrawScope, p: Palette, neon: Color, neon2: Color, sun: SunSpot?) = with(scope) {
        val w = size.width
        val h = size.height
        val horizon = h * 0.47f
        val mid = w / 2
        val facing = heading.value * PI.toFloat() / 180f
        val perRad = h * 1.1f
        val light = p.lightLevel()
        val braking = (-lon.value * 1.4f).coerceIn(0f, 1f)
        val mesh = lerp(neon2, p.red, braking)
        val dark = lerp(p.tile, Color.Black, 0.5f)
        val height = sun?.height ?: 3f

        rotate(-lat.value.coerceIn(-1.2f, 1.2f) * 3.4f, Offset(mid, horizon)) {
            val left = -w * 0.12f
            val wide = w * 1.24f
            // Sky: a glow along the horizon, stars once the sun's well down.
            drawRect(
                Brush.verticalGradient(listOf(p.tile, lerp(p.tile, neon2, if (height > -8f) 0.22f else 0.08f)), 0f, horizon),
                Offset(left, -h * 0.2f), Size(wide, horizon + h * 0.2f),
            )
            val night = ((-3f - height) / 6f).coerceIn(0f, 1f)
            if (night > 0f) for (i in 0 until STARS) {
                val x = mid + wrap(starBearing[i] - facing) * perRad
                if (x in left..(left + wide)) drawCircle(p.text, h * (0.003f + 0.0022f * (i % 3)), Offset(x, horizon * (0.05f + 0.8f * starHeight[i])), alpha = night * (0.35f + 0.2f * (i % 4)))
            }

            // The sun, at its real bearing. Low, it's big, red and striped; high, small and pale.
            val sunX = mid + (if (sun == null) 0.28f else wrap(sun.bearing * PI.toFloat() / 180f - facing)) * perRad
            val low = 1f - (height / 22f).coerceIn(0f, 1f)
            val r = h * (0.12f + 0.07f * low)
            if (height > -5f && sunX > left - r * 2 && sunX < left + wide + r * 2) {
                val y = horizon - r * 0.36f - (height / 70f).coerceIn(-0.08f, 1f) * (horizon - r * 1.3f)
                val top = lerp(Color(0xFFFFF1C4), Color(0xFFFFD257), low).dimmed(light)
                val bottom = lerp(Color(0xFFFFD98A), Color(0xFFFF4A3D), low).dimmed(light)
                drawCircle(Brush.radialGradient(0.4f to bottom.copy(alpha = 0.4f), 1f to bottom.copy(alpha = 0f), center = Offset(sunX, y), radius = r * 2.1f), r * 2.1f, Offset(sunX, y))
                drawCircle(Brush.verticalGradient(listOf(top, bottom), y - r, y + r), r, Offset(sunX, y))
                if (low > 0.25f) for (k in 0 until 5) drawRect(p.tile, Offset(sunX - r, y - r * 0.2f + k * r * 0.17f), Size(r * 2, r * (0.026f + 0.022f * k)), alpha = low)
            }

            // Hills that stay put in the world as you turn.
            var n = 0
            path.rewind()
            path.moveTo(left, horizon + 2f)
            var px = 0f
            var py = 0f
            for (i in 0..RIDGE) {
                val x = left + wide * i / RIDGE
                val y = horizon - h * (0.015f + 0.135f * NeonRoad.hills(facing + (x - mid) / perRad))
                path.lineTo(x, y)
                if (i > 0) {
                    ridge[n++] = px
                    ridge[n++] = py
                    ridge[n++] = x
                    ridge[n++] = y
                }
                px = x
                py = y
            }
            path.lineTo(left + wide, horizon + 2f)
            path.close()
            drawPath(path, lerp(p.tile, Color.Black, 0.35f))
            pen.lines(this, ridge, n, neon, max(1f, h * 0.005f), 0.6f)

            // The ground: a grid that scrolls with the distance you cover, fading as it goes off.
            val ground = h * 1.08f - horizon
            drawRect(dark, Offset(left, horizon), Size(wide, ground + h * 0.2f))
            val curve = bend.value * h * 0.07f
            fun y(z: Float) = horizon + ground / z
            fun x(z: Float) = mid + curve * (z - 1f)
            for (i in LINES downTo 0) {
                val z = i + 1 - (along / LINE_M) % 1f
                if (z < 0.8f) continue
                drawLine(mesh, Offset(left, y(z)), Offset(left + wide, y(z)), (h * 0.012f / z + 0.6f).coerceAtMost(3.5f), alpha = (1.5f / z + 0.1f).coerceAtMost(1f) * 0.75f)
            }
            val lane = h * 0.37f
            val lanes = ceil(9.5f * w / (1.6f * h)).toInt().coerceIn(6, MAX_LANES)
            for (k in 0 until GRID.size - 1) {
                val a = GRID[k]
                val b = GRID[k + 1]
                n = 0
                for (j in -lanes..lanes) {
                    if (abs(j) <= 1) continue // the road and its edges
                    val xa = x(a) + j * lane / a
                    val xb = x(b) + j * lane / b
                    if (max(xa, xb) < left || min(xa, xb) > left + wide) continue
                    grid[n++] = xa
                    grid[n++] = y(a)
                    grid[n++] = xb
                    grid[n++] = y(b)
                }
                val far = k / (GRID.size - 2f)
                pen.lines(this, grid, n, mesh, max(1f, h * (0.0075f - 0.0045f * far)), 0.52f - 0.36f * far, glow = false)
            }

            // The road itself, its glowing edges (thinner as they go off) and the dashes down the middle.
            path.rewind()
            for (k in ROAD.indices) if (k == 0) path.moveTo(x(ROAD[k]) - lane / ROAD[k], y(ROAD[k])) else path.lineTo(x(ROAD[k]) - lane / ROAD[k], y(ROAD[k]))
            for (k in ROAD.indices.reversed()) path.lineTo(x(ROAD[k]) + lane / ROAD[k], y(ROAD[k]))
            path.close()
            drawPath(path, lerp(p.tile, Color.Black, 0.62f), alpha = 0.95f)
            for (k in 0 until ROAD.size - 1) {
                val a = ROAD[k]
                val b = ROAD[k + 1]
                n = 0
                for (side in -1..1 step 2) {
                    edges[n++] = x(a) + side * lane / a
                    edges[n++] = y(a)
                    edges[n++] = x(b) + side * lane / b
                    edges[n++] = y(b)
                }
                pen.lines(this, edges, n, neon, max(1.3f, h * 0.0155f * THIN[k]), (1.3f - a / 22f).coerceIn(0.35f, 1f))
            }
            for (i in 0 until 9) {
                val z = 1f + (i - (along / DASH_M) % 1f) * 1.6f
                if (z < 0.8f) continue
                drawLine(p.text, Offset(x(z), y(z)), Offset(x(z + 0.6f), y(z + 0.6f)), max(1f, h * 0.02f / z), StrokeCap.Butt, alpha = (2f / z).coerceAtMost(1f))
            }
        }
    }

    /** An angle between two bearings, -pi to pi. */
    private fun wrap(a: Float): Float {
        val x = (a + PI.toFloat()) % TURN
        return (if (x < 0) x + TURN else x) - PI.toFloat()
    }

    private companion object {
        /** Distances ahead, each the same proportion further than the last. The road's edges take more, to curve smoothly. */
        private fun distances(steps: Int) = FloatArray(steps + 1) { 0.8f * (FAR / 0.8f).pow(it / steps.toFloat()) }
        const val FAR = 24f
        val ROAD = distances(48)
        val GRID = distances(18)

        /** How thick the road's edges are at each distance. */
        val THIN = FloatArray(ROAD.size) { ROAD[it].pow(-0.65f) }
        const val LINES = 16
        const val MAX_LANES = 30
        const val RIDGE = 72
        const val STARS = 70
        const val LINE_M = 6f
        const val DASH_M = 8f

        /** A whole number of both, so the pattern never jumps. */
        const val REPEAT_M = 24f
    }
}

// ---------------------------------------------------------------------------------------- warp

/**
 * Streaks of light flying past your speed: longer and quicker the faster you go, leaning into your
 * turns, in the skin's highlight as you accelerate and red as you brake.
 */
@Composable
internal fun WarpWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    val s = ctx.state
    val ride = rideOf(s)
    val scene = remember { WarpScene(ride) }
    val frame = rememberMotion { dt -> scene.step(ride, dt) }
    val none = noSpeed(s)
    val unit = 1.u
    Tile(modifier, label = "WARP", scene = {
        eachFrame(frame) { scene.draw(this, p, skin.neon(p), skin.neon2(p)) }
        shade(p.tileAt(0.05f), 88 * unit.toPx(), 38 * unit.toPx())
    }) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val d = LocalDims.current
            val hU = maxHeight.value / d.scale
            val box = lineBox()
            val unitSize = (hU * 0.1f).coerceIn(14f, 34f)
            val size = box.capNumber(fitNumber("188", null, maxWidth.value / d.scale * 0.62f, hU * 0.72f), hU, 8f + box.bottomLine(unitSize))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box { Numeric(if (none) "—" else countingSpeed(s, ctx.units).toString(), size, color = if (none) p.faint else p.text) }
                VSpace(8f)
                DText(Fmt.speedUnit(ctx.units), unitSize, color = p.label, weight = FontWeight.SemiBold, tracking = 0.36f)
            }
        }
    }
}

private class WarpScene(start: Ride) {
    private val lat = Glide(start.lat)
    private val lon = Glide(start.lon)
    private val speed = Glide(start.speed)
    private val field = StarField(STREAKS)
    private var sweep = 0f
    private val pen = GlowPen()

    /**
     * Streaks sorted into a few batches by how near they are and whether they're the bright kind.
     * Each is drawn [TAPER] times over, shorter, thicker and brighter every time, so it tapers away behind.
     */
    private val batch = Array(BANDS * 2 * TAPER) { FloatArray(STREAKS * 4) }
    private val used = IntArray(BANDS * 2)

    init {
        step(start, 0f)
    }

    fun step(r: Ride, dt: Float): Boolean {
        lat.step(r.lat, dt, r.gSpan)
        lon.step(r.lon, dt, r.gSpan)
        val v = speed.step(r.speed, dt, r.speedSpan)
        sweep = r.sweep
        field.step(dt, max(v, r.sweep * 60f))
        return v > 0f || r.sweep > 0f || !lat.settled || !lon.settled
    }

    fun draw(scope: DrawScope, p: Palette, neon: Color, neon2: Color) = with(scope) {
        val h = size.height
        val v = max(speed.value, sweep * 60f)
        val unit = h * 0.14f
        val stretch = (size.width / h / 1.4f).coerceIn(1f, 3.5f)
        // The tunnel leads where you're going: into the turn, up as you power on.
        val cx = size.width / 2 + lat.value.coerceIn(-1f, 1f) * h * 0.17f
        val cy = h * 0.53f - lon.value.coerceIn(-1f, 1f) * h * 0.07f
        used.fill(0)
        for (i in 0 until STREAKS) {
            val z = field.depth[i]
            val far = field.tail(z, v)
            val r1 = field.radius[i] * unit / far
            val r2 = field.radius[i] * unit / z
            val dx = cos(field.angle[i]) * stretch
            val dy = sin(field.angle[i]) * 0.78f
            // Off the panel altogether.
            if (abs(dx * r1) > size.width * 0.75f || abs(dy * r1) > h * 0.75f) continue
            val k = min(BANDS - 1, ((1f - z) * BANDS).toInt()) * 2 + if (field.radius[i] > 0.9f) 1 else 0
            val n = used[k]
            for (t in 0 until TAPER) {
                val from = r1 + (r2 - r1) * t / TAPER
                val b = batch[k * TAPER + t]
                b[n] = cx + dx * from
                b[n + 1] = cy + dy * from
                b[n + 2] = cx + dx * r2 + 0.01f
                b[n + 3] = cy + dy * r2
            }
            used[k] = n + 4
        }
        val power = (lon.value * 1.6f).coerceIn(0f, 1f)
        val braking = (-lon.value * 1.4f).coerceIn(0f, 1f)
        for (k in used.indices) {
            val near = (k / 2 + 0.5f) / BANDS
            val base = lerp(neon, p.text, if (k % 2 == 1) 0.7f else 0.12f)
            val color = lerp(lerp(base, neon2, power * 0.8f), p.red, braking)
            val width = h * (0.004f + 0.012f * near)
            val alpha = 0.12f + 0.88f * near
            for (t in 0 until TAPER) {
                val part = (t + 1f) / TAPER
                pen.lines(this, batch[k * TAPER + t], used[k], color, width * (0.2f + 0.8f * part), alpha * part, glow = false, apart = t == TAPER - 1 && near > 0.4f)
            }
        }
        // Keep the middle clear for the number.
        val clear = Offset(size.width / 2, h * 0.56f)
        val reach = min(h * 0.46f, size.width * 0.36f)
        val back = p.tileAt(0.56f)
        drawCircle(Brush.radialGradient(0.3f to back.copy(alpha = 0.94f), 1f to back.copy(alpha = 0f), center = clear, radius = reach), reach, clear)
    }

    private companion object {
        const val STREAKS = 150
        const val BANDS = 5
        const val TAPER = 4
    }
}
