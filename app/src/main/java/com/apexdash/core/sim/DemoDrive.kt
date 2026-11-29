package com.apexdash.core.sim

import com.apexdash.core.STANDARD_G
import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.geo.Vec2
import com.apexdash.core.geo.angleDiffDeg
import com.apexdash.core.laps.Gates
import com.apexdash.core.model.Fix
import com.apexdash.core.model.Track
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/** A ~3.5 km closed circuit built from a centripetal Catmull-Rom spline (local metres, x east / y north). */
class DemoCircuit {
    private val ctrl = listOf(
        Vec2(-60.0, 0.0), Vec2(0.0, 0.0), Vec2(400.0, 0.0), Vec2(1000.0, 0.0),
        Vec2(1130.0, 45.0), Vec2(1170.0, 170.0), Vec2(1120.0, 290.0), Vec2(990.0, 330.0),
        Vec2(860.0, 280.0), Vec2(740.0, 330.0), Vec2(640.0, 440.0), Vec2(500.0, 500.0),
        Vec2(330.0, 480.0), Vec2(180.0, 430.0), Vec2(60.0, 470.0), Vec2(-60.0, 430.0),
        Vec2(-160.0, 330.0), Vec2(-200.0, 200.0), Vec2(-170.0, 80.0), Vec2(-120.0, 20.0),
    )

    val step = 2.0
    val xs: DoubleArray
    val ys: DoubleArray
    val headings: DoubleArray
    val curvature: DoubleArray
    val length: Double

    init {
        val dense = ArrayList<Vec2>()
        val n = ctrl.size
        for (i in 0 until n) {
            val p0 = ctrl[(i - 1 + n) % n]
            val p1 = ctrl[i]
            val p2 = ctrl[(i + 1) % n]
            val p3 = ctrl[(i + 2) % n]
            val t1 = (p1 - p0).length.pow(0.5)
            val t2 = t1 + (p2 - p1).length.pow(0.5)
            val t3 = t2 + (p3 - p2).length.pow(0.5)
            for (k in 0 until 120) {
                val t = t1 + (t2 - t1) * k / 120.0
                dense += catmull(p0, p1, p2, p3, 0.0, t1, t2, t3, t)
            }
        }
        // Resample the closed curve at a constant spacing.
        val cum = DoubleArray(dense.size + 1)
        for (i in 1..dense.size) cum[i] = cum[i - 1] + (dense[i % dense.size] - dense[i - 1]).length
        length = cum.last()
        val count = floor(length / step).toInt()
        xs = DoubleArray(count)
        ys = DoubleArray(count)
        var j = 0
        for (k in 0 until count) {
            val s = k * step
            while (j < dense.size - 1 && cum[j + 1] < s) j++
            val a = dense[j]
            val b = dense[(j + 1) % dense.size]
            val u = ((s - cum[j]) / (cum[j + 1] - cum[j]).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
            xs[k] = a.x + (b.x - a.x) * u
            ys[k] = a.y + (b.y - a.y) * u
        }
        headings = DoubleArray(count) { k ->
            val nx = (k + 1) % count
            Vec2(xs[nx] - xs[k], ys[nx] - ys[k]).let { Math.toDegrees(kotlin.math.atan2(it.x, it.y)).let { d -> (d + 360) % 360 } }
        }
        val w = 4 // smooth curvature over +/- 8 m
        curvature = DoubleArray(count) { k ->
            val a = headings[(k - w + count) % count]
            val b = headings[(k + w) % count]
            Math.toRadians(angleDiffDeg(a, b)) / (2 * w * step)
        }
    }

    private fun idx(s: Double): Pair<Int, Double> {
        val m = ((s % length) + length) % length
        val f = m / step
        val i = floor(f).toInt() % xs.size
        return Pair(i, f - floor(f))
    }

    fun pointAt(s: Double): Vec2 {
        val (i, u) = idx(s)
        val n = (i + 1) % xs.size
        return Vec2(xs[i] + (xs[n] - xs[i]) * u, ys[i] + (ys[n] - ys[i]) * u)
    }

    fun headingAt(s: Double): Double = headings[idx(s).first]
    fun curvatureAt(s: Double): Double = curvature[idx(s).first]

    private fun catmull(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2, t0: Double, t1: Double, t2: Double, t3: Double, t: Double): Vec2 {
        val a1 = p0 * ((t1 - t) / (t1 - t0)) + p1 * ((t - t0) / (t1 - t0))
        val a2 = p1 * ((t2 - t) / (t2 - t1)) + p2 * ((t - t1) / (t2 - t1))
        val a3 = p2 * ((t3 - t) / (t3 - t2)) + p3 * ((t - t2) / (t3 - t2))
        val b1 = a1 * ((t2 - t) / (t2 - t0)) + a2 * ((t - t0) / (t2 - t0))
        val b2 = a2 * ((t3 - t) / (t3 - t1)) + a3 * ((t - t1) / (t3 - t1))
        return b1 * ((t2 - t) / (t2 - t1)) + b2 * ((t - t1) / (t2 - t1))
    }
}

/**
 * Endless simulated track session for demo mode and tests: launch from a standstill (so the
 * drag timer fires), [lapsPerBlock] laps with lap-to-lap variation, a hard stop on the main
 * straight (60-0), a short wait, repeat. Speeds come from a grip/power/braking model of a
 * ~230 hp AWD car, and fixes carry realistic GPS noise.
 */
class DemoDrive(
    val rateHz: Double = 1.0,
    private val seed: Long = 7L,
    val lapsPerBlock: Int = 3,
    private val noise: Boolean = true,
) {
    val circuit = DemoCircuit()
    val projection = LocalProjection(ORIGIN_LAT, ORIGIN_LON)

    val track: Track by lazy {
        val (lat, lon) = projection.toLatLon(circuit.pointAt(SF_S))
        Track(
            id = "demo-circuit",
            name = "DEMO CIRCUIT",
            startFinish = Gates.create(lat, lon, circuit.headingAt(SF_S)),
            createdUtc = 0,
            demo = true,
        )
    }

    class Plan(val t: DoubleArray, val sigma: DoubleArray, val v: DoubleArray) {
        val duration: Double get() = t.last()

        fun at(time: Double): Pair<Double, Double> {
            if (time <= 0) return Pair(0.0, 0.0)
            if (time >= duration) return Pair(sigma.last(), 0.0)
            var lo = 0
            var hi = t.size - 1
            while (hi - lo > 1) {
                val mid = (lo + hi) ushr 1
                if (t[mid] <= time) lo = mid else hi = mid
            }
            val u = (time - t[lo]) / (t[hi] - t[lo]).coerceAtLeast(1e-9)
            return Pair(sigma[lo] + (sigma[hi] - sigma[lo]) * u, v[lo] + (v[hi] - v[lo]) * u)
        }

        /** Time (s from launch) when the car reaches path distance [s]. */
        fun timeAt(s: Double): Double {
            var lo = 0
            var hi = sigma.size - 1
            while (hi - lo > 1) {
                val mid = (lo + hi) ushr 1
                if (sigma[mid] <= s) lo = mid else hi = mid
            }
            val u = (s - sigma[lo]) / (sigma[hi] - sigma[lo]).coerceAtLeast(1e-9)
            return t[lo] + (t[hi] - t[lo]) * u
        }
    }

    fun plan(block: Int): Plan {
        val r = Random(seed * 1_000_003 + block)
        val total = lapsPerBlock * circuit.length
        val ds = 2.0
        val n = (total / ds).toInt() + 1
        val mu = 0.86 + 0.05 * r.nextDouble()
        val ph1 = r.nextDouble() * 2 * PI
        val ph2 = r.nextDouble() * 2 * PI
        val lapGain = DoubleArray(lapsPerBlock) { 0.985 + 0.02 * r.nextDouble() }
        val grip = DoubleArray(n) // available grip at each point, m/s^2
        val kappa = DoubleArray(n)
        val vLim = DoubleArray(n) { i ->
            val sigma = i * ds
            val s = LAUNCH_S + sigma
            val lap = min((sigma / circuit.length).toInt(), lapsPerBlock - 1)
            val muLocal = mu * lapGain[lap] *
                (1 + 0.03 * sin(2 * PI * s / 900 + ph1) + 0.02 * sin(2 * PI * s / 350 + ph2))
            val k = abs(circuit.curvatureAt(s)).coerceAtLeast(1e-5)
            grip[i] = muLocal * STANDARD_G
            kappa[i] = k
            min(V_TOP, sqrt(grip[i] / k))
        }
        // Friction circle: whatever grip cornering uses is not available for braking or accelerating,
        // so the car trail-brakes into corners and squeezes the throttle out, like a real driver.
        fun spare(i: Int, speed: Double): Double {
            val lat = speed * speed * kappa[i]
            return sqrt((grip[i] * grip[i] - lat * lat).coerceAtLeast(0.0))
        }
        val v = DoubleArray(n)
        for (i in 0 until n - 1) {
            val a = min(accel(v[i]), spare(i, v[i]).coerceAtLeast(0.05))
            v[i + 1] = min(vLim[i + 1], sqrt(v[i] * v[i] + 2 * a * ds))
        }
        v[n - 1] = 0.0
        for (i in n - 2 downTo 0) {
            val b = min(BRAKE, spare(i + 1, v[i + 1]).coerceAtLeast(0.5))
            v[i] = min(v[i], sqrt(v[i + 1] * v[i + 1] + 2 * b * ds))
        }
        v[0] = 0.0
        val t = DoubleArray(n)
        for (i in 0 until n - 1) t[i + 1] = t[i] + ds / max((v[i] + v[i + 1]) / 2, 0.25)
        return Plan(t, DoubleArray(n) { it * ds }, v)
    }

    /** Exact (noise-free) start/finish crossing times within a block, in seconds from launch. */
    fun crossingTimes(block: Int): List<Double> {
        val p = plan(block)
        val first = ((SF_S - LAUNCH_S) % circuit.length + circuit.length) % circuit.length
        return (0 until lapsPerBlock).map { p.timeAt(first + it * circuit.length) }
    }

    /** Infinite stream of fixes in real-time order. */
    fun fixes(startElapsedMs: Long, startUtcMs: Long): Sequence<Fix> = sequence {
        val r = Random(seed)
        var bx = 0.0
        var by = 0.0
        val dt = 1.0 / rateHz
        var block = 0
        var blockStart = 0.0
        var emitIndex = 0L
        while (true) {
            val plan = plan(block)
            val driveStart = blockStart + HOLD_S
            val blockEnd = driveStart + plan.duration
            while (true) {
                val time = emitIndex * dt
                if (time >= blockEnd) break
                val (sigma, speed) = plan.at(time - driveStart)
                val s = LAUNCH_S + sigma
                if (noise) {
                    bx = bx * (1 - 0.03 * dt) + r.nextGaussian() * 0.12 * sqrt(dt)
                    by = by * (1 - 0.03 * dt) + r.nextGaussian() * 0.12 * sqrt(dt)
                }
                val pos = circuit.pointAt(s) + if (noise) Vec2(bx + r.nextGaussian() * 0.3, by + r.nextGaussian() * 0.3) else Vec2.ZERO
                val (lat, lon) = projection.toLatLon(pos)
                val moving = speed > 0.8
                val headingNoise = if (noise) r.nextGaussian() * 0.6 else 0.0
                val ms = (time * 1000).roundToLong()
                yield(
                    Fix(
                        elapsedMs = startElapsedMs + ms,
                        utcMs = startUtcMs + ms,
                        lat = lat,
                        lon = lon,
                        altM = 412 + 8 * sin(2 * PI * s / circuit.length) + if (noise) r.nextGaussian() * 0.6 else 0.0,
                        speedMps = if (noise) max(0.0, speed + r.nextGaussian() * if (moving) 0.06 else 0.03) else speed,
                        bearingDeg = if (moving) ((circuit.headingAt(s) + headingNoise) % 360 + 360) % 360 else null,
                        accuracyM = if (noise) 3.0 + abs(r.nextGaussian()) * 0.5 else 3.0,
                        satellites = 11,
                    ),
                )
                emitIndex++
            }
            blockStart = blockEnd
            block++
        }
    }

    private fun accel(v: Double): Double =
        (min(TRACTION, POWER_PER_KG / max(v, 1.0)) - DRAG * v * v - ROLLING).coerceAtLeast(0.05)

    companion object {
        const val ORIGIN_LAT = 38.5
        const val ORIGIN_LON = -110.5
        const val SF_S = 160.0      // start/finish, 160 m along the main straight
        const val LAUNCH_S = 380.0  // standing starts and stops happen here
        const val HOLD_S = 5.0
        // Roughly a 2006 WRX on street tyres: ~5.6 s 0-60, ~14 s quarter mile, ~0.9 g grip.
        const val V_TOP = 62.0
        const val TRACTION = 6.0
        const val POWER_PER_KG = 88.0
        const val DRAG = 0.00042
        const val ROLLING = 0.12
        const val BRAKE = 9.0
    }
}
