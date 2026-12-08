package com.apexdash.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import com.apexdash.core.Fmt
import com.apexdash.core.motion.Glide
import com.apexdash.core.motion.Sparks
import com.apexdash.core.motion.patternStep
import com.apexdash.core.motion.showSpin
import com.apexdash.ui.components.GlowPen
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.dimmed
import com.apexdash.ui.components.eachFrame
import com.apexdash.ui.components.lightLevel
import com.apexdash.ui.components.rememberMotion
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.led
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private fun polar(c: Offset, r: Float, angle: Float) = Offset(c.x + r * cos(angle), c.y + r * sin(angle))

// --------------------------------------------------------------------------------------- spool

/**
 * A turbo's compressor wheel that spins up and glows as you accelerate, inside an LED ring of
 * acceleration G with a mark at this drive's best, which it spells out when you're off the power.
 * It follows the car's acceleration: Apex has no boost reading.
 */
@Composable
internal fun SpoolWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    val g = ctx.state.gInfo
    val ride = rideOf(ctx.state)
    val scene = remember { SpoolScene(ride) }
    val frame = rememberMotion { dt -> scene.step(ride, dt) }
    val accel = max(0.0, if (ctx.hold) g.holdLon else g.lon)
    val shown = max(accel, LocalIgnition.current.level * SpoolScene.FULL_G.toDouble())
    val best = g.peak.accel
    val (word, color) = when {
        accel > 0.05 -> "ACCEL" to p.green
        best > 0.05 -> "BEST ${Fmt.g(best)}" to p.label
        else -> "READY" to p.label
    }
    Tile(modifier, label = "SPOOL") {
        PictureGauge(Fmt.g(shown), "G", word, color, shape = 1f) {
            eachFrame(frame) { scene.draw(this, p, skin.neon2(p), best.toFloat()) }
        }
    }
}

private class SpoolScene(start: Ride) {
    private val accel = Glide(max(0f, start.lon))
    private val speed = Glide(start.speed)
    private var spin = spinFor(start.speed, max(0f, start.lon))
    private var angle = 0.3f
    private var sweep = 0f
    private val blade = Path()

    init {
        step(start, 0f)
    }

    /** Radians a second. It tops out where the blades would start to flicker, and blurs instead. */
    private fun spinFor(v: Float, a: Float) = min(TOP_SPIN, showSpin(v, 2.4f) + TOP_SPIN * (a / FULL_G).coerceIn(0f, 1f))

    fun step(r: Ride, dt: Float): Boolean {
        val a = accel.step(max(0f, r.lon), dt, r.gSpan)
        val v = speed.step(r.speed, dt, r.speedSpan)
        sweep = r.sweep
        // It spools up quickly and runs down slowly, like the real thing.
        val want = max(spinFor(v, a), r.sweep * TOP_SPIN)
        spin += (want - spin) * (1f - exp(-dt * if (want > spin) 2.2f else 0.9f))
        if (want == 0f && spin < 0.05f) spin = 0f
        angle = (angle + patternStep(spin, dt, 2 * TURN / BLADES)) % TURN // full blades and splitters alternate
        return spin > 0f || !accel.settled
    }

    fun draw(scope: DrawScope, p: Palette, neon2: Color, best: Float) = with(scope) {
        val r = size.minDimension / 2
        val c = center
        val load = max(accel.value / FULL_G, sweep).coerceIn(0f, 1f)
        val light = p.lightLevel()
        if (load > 0.02f) drawCircle(Brush.radialGradient(listOf(neon2.copy(alpha = 0.34f * load), neon2.copy(alpha = 0f)), c, r * 1.05f), r * 1.05f, c)

        // Housing: a glowing lip round a dark throat.
        val lip = lerp(p.label, neon2, load)
        drawCircle(lip, r * 0.75f, c, alpha = 0.05f + 0.1f * load, style = Stroke(r * 0.1f))
        drawCircle(lip, r * 0.75f, c, alpha = 0.45f + 0.5f * load, style = Stroke(max(1.5f, r * 0.022f)))
        drawCircle(lerp(p.tile, Color.Black, 0.55f), r * 0.68f, c)

        // Six full blades and six splitters, curved back, shaded by which way each one faces.
        for (i in 0 until BLADES) {
            val inner = if (i % 2 == 1) 0.43f else 0f
            val turn = angle + i * TURN / BLADES
            fun at(u: Float, thick: Float): Offset {
                val k = inner + (1f - inner) * u
                return polar(c, r * (0.155f + 0.465f * k), turn + 1.05f * k.pow(1.25f) + thick * (0.1f + 0.17f * k))
            }
            blade.rewind()
            for (s in 0..STEPS) at(s / STEPS.toFloat(), 0f).let { if (s == 0) blade.moveTo(it.x, it.y) else blade.lineTo(it.x, it.y) }
            for (s in STEPS downTo 0) at(s / STEPS.toFloat(), 1f).let { blade.lineTo(it.x, it.y) }
            blade.close()
            val facing = 0.5f + 0.5f * cos(turn + 0.9f)
            drawPath(blade, lerp(lerp(STEEL_DARK, STEEL_LIGHT, facing * 0.9f), neon2, load * 0.35f).dimmed(light))
        }
        val blur = 0.24f * (spin / TOP_SPIN)
        for (k in 0 until 3) drawCircle(lerp(STEEL_LIGHT, neon2, load).dimmed(light), r * (0.25f + 0.145f * k), c, alpha = blur, style = Stroke(r * 0.13f))

        // The nut in the middle.
        drawCircle(STEEL_MID.dimmed(light), r * 0.145f, c)
        blade.rewind()
        for (k in 0 until 6) polar(c, r * 0.085f, angle + k * TURN / 6).let { if (k == 0) blade.moveTo(it.x, it.y) else blade.lineTo(it.x, it.y) }
        blade.close()
        drawPath(blade, STEEL_DARK)

        // The LED ring, 270 degrees from the lower left, with a mark at this drive's best.
        val ring = r * 0.94f
        val tl = Offset(c.x - ring, c.y - ring)
        val box = Size(ring * 2, ring * 2)
        val per = 270f / LEDS
        for (i in 0 until LEDS) {
            val f = (i + 0.5f) / LEDS
            val on = f < load
            drawArc(
                if (on) p.led(f) else p.label, 135f + i * per + per * 0.14f, per * 0.72f, false, tl, box,
                alpha = if (on) 1f else 0.15f, style = Stroke(r * if (on) 0.075f else 0.05f, cap = StrokeCap.Butt),
            )
        }
        if (best > 0.05f) {
            val a = (135f + 270f * (best / FULL_G).coerceIn(0f, 1f)) * PI.toFloat() / 180f
            drawLine(p.text, polar(c, r * 0.85f, a), polar(c, r * 0.99f, a), max(2f, r * 0.025f), StrokeCap.Round)
        }
    }

    companion object {
        /** The top of the ring: a hard launch. */
        const val FULL_G = 0.6f
        private const val TOP_SPIN = 9f
        private const val BLADES = 12
        private const val STEPS = 8
        private const val LEDS = 28
        private val STEEL_DARK = Color(0xFF262C36)
        private val STEEL_MID = Color(0xFF788290)
        private val STEEL_LIGHT = Color(0xFFD6DEE8)
    }
}

// ---------------------------------------------------------------------------------- brake glow

/**
 * A drilled brake disc that turns with the road, heats from grey through red to orange as you brake
 * and cools as you drive on, throwing sparks under hard braking. The number is your braking G, then
 * the last braking zone's; the glow is an estimate (see BrakeHeat).
 */
@Composable
internal fun BrakeGlowWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    val s = ctx.state
    val g = s.gInfo
    val ride = rideOf(s)
    val heat = s.brakeHeat
    val scene = remember { BrakeScene(ride, heat) }
    val frame = rememberMotion { dt -> scene.step(ride, heat, dt) }
    val braking = -(if (ctx.hold) g.holdLon else g.lon)
    val last = g.lastBrake
    val (value, word, color) = when {
        braking > 0.05 && s.speedMps > 0.5 -> Triple(braking, "BRAKING", p.red)
        last != null -> Triple(last.peakG, "LAST PEAK", p.label)
        else -> Triple(0.0, "READY", p.label)
    }
    Tile(modifier, label = "BRAKE GLOW") {
        PictureGauge(Fmt.g(max(value, LocalIgnition.current.level * 1.2)), "G", word, color, shape = 1f) {
            eachFrame(frame) { scene.draw(this, p, skin.neon2(p)) }
        }
    }
}

private class BrakeScene(start: Ride, startHeat: Float) {
    private val speed = Glide(start.speed)
    private val brake = Glide(max(0f, -start.lon))
    private val heat = Glide(startHeat)
    private val sparks = Sparks()
    private val pen = GlowPen()
    private val holes = FloatArray(ARMS * RINGS * 4)
    private var angle = 0f
    private var spin = 0f
    private var sweep = 0f

    init {
        // Already braking when the page opens: the sparks are mid-flight.
        repeat(20) { step(start, startHeat, 1 / 30f) }
    }

    fun step(r: Ride, hot: Float, dt: Float): Boolean {
        val v = speed.step(r.speed, dt, r.speedSpan)
        val b = brake.step(max(0f, -r.lon), dt, r.gSpan)
        heat.step(hot, dt, max(r.gSpan, 0.3f))
        sweep = r.sweep
        spin = max(showSpin(v, TOP_SPIN), r.sweep * TOP_SPIN)
        angle = (angle + patternStep(spin, dt, TURN / ARMS)) % TURN
        val hard = b > SPARK_G && v > 3f
        sparks.step(dt, if (hard) 30f + 50f * (b - SPARK_G) else 0f, 1.4f + v * 0.06f)
        return spin > 0f || b > 0f || !heat.settled || sparks.any
    }

    /** The colour of hot iron at [t] (0 cold, 1 glowing). */
    private fun iron(t: Float): Color {
        val x = t.coerceIn(0f, 1f) * (IRON.size - 1)
        val i = min(x.toInt(), IRON.size - 2)
        return lerp(IRON[i], IRON[i + 1], x - i)
    }

    fun draw(scope: DrawScope, p: Palette, paint: Color) = with(scope) {
        val r = size.minDimension / 2 * 0.95f
        val c = center
        val hot = max(heat.value, sweep * 0.9f)
        val light = p.lightLevel()
        if (hot > 0.06f) {
            val halo = iron(hot).dimmed(light)
            drawCircle(Brush.radialGradient(0.66f to halo.copy(alpha = 0.55f * hot.coerceAtMost(1f)), 1f to halo.copy(alpha = 0f), center = c, radius = r * 1.42f), r * 1.42f, c)
        }
        drawCircle(
            Brush.radialGradient(
                0.36f to iron(hot * 0.55f).dimmed(light), 0.7f to iron(hot).dimmed(light), 1f to iron(hot * 0.8f).dimmed(light), center = c, radius = r,
            ), r, c,
        )
        for (k in 1..6) drawCircle(Color.Black, r * (0.4f + 0.088f * k), c, alpha = 0.15f, style = Stroke(max(0.7f, r * 0.008f)))

        // Drilled holes in curved rows, drawn out along the turn as it speeds up.
        var n = 0
        val smear = spin * 0.014f
        for (i in 0 until ARMS) for (j in 0 until RINGS) {
            val hr = r * (0.52f + 0.125f * j)
            val a = angle + i * TURN / ARMS + j * 0.13f
            holes[n++] = c.x + hr * cos(a - smear)
            holes[n++] = c.y + hr * sin(a - smear)
            holes[n++] = c.x + hr * cos(a + smear) + 0.01f
            holes[n++] = c.y + hr * sin(a + smear)
        }
        pen.lines(this, holes, n, Color.Black, r * 0.056f, 0.6f, glow = false, apart = true)

        // The hub and its wheel bolts.
        drawCircle(HUB.dimmed(light), r * 0.375f, c)
        drawCircle(HUB_EDGE.dimmed(light), r * 0.375f, c, style = Stroke(max(1.5f, r * 0.024f)))
        for (k in 0 until 5) drawCircle(BOLT.dimmed(light), r * 0.04f, polar(c, r * 0.225f, angle + k * TURN / 5))
        drawCircle(lerp(p.tile, Color.Black, 0.4f), r * 0.1f, c)

        // The caliper, in the skin's highlight.
        fun band(radius: Float, from: Float, to: Float, width: Float, color: Color, alpha: Float = 1f) {
            val deg = 180f / PI.toFloat()
            drawArc(
                color, from * deg, (to - from) * deg, false, Offset(c.x - radius, c.y - radius), Size(radius * 2, radius * 2),
                alpha = alpha, style = Stroke(width, cap = StrokeCap.Round),
            )
        }
        band(r * 0.86f, -0.72f, 0.5f, r * 0.4f, Color.Black, 0.45f)
        band(r * 0.86f, -0.72f, 0.5f, r * 0.335f, paint)
        band(r * 0.925f, -0.6f, 0.38f, r * 0.036f, lerp(paint, Color.White, 0.5f))

        for (i in 0 until sparks.count) {
            val life = sparks.life[i]
            if (life <= 0f) continue
            val at = Offset(c.x + sparks.x[i] * r, c.y + sparks.y[i] * r)
            drawLine(SPARK.dimmed(light), Offset(at.x - sparks.vx[i] * r * 0.03f, at.y - sparks.vy[i] * r * 0.03f), at, max(1.4f, r * 0.018f), StrokeCap.Round, alpha = (life * 2.4f).coerceIn(0f, 1f))
        }
    }

    private companion object {
        const val TOP_SPIN = 5.5f
        const val SPARK_G = 0.4f
        const val ARMS = 14
        const val RINGS = 4
        val IRON = arrayOf(Color(0xFF3A404A), Color(0xFF561E1A), Color(0xFFD62C14), Color(0xFFFF801C), Color(0xFFFFD678))
        val HUB = Color(0xFF2C323C)
        val HUB_EDGE = Color(0xFF5C6472)
        val BOLT = Color(0xFF96A0AE)
        val SPARK = Color(0xFFFFC85A)
    }
}
