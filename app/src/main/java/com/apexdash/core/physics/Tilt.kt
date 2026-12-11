package com.apexdash.core.physics

import com.apexdash.core.STANDARD_G
import com.apexdash.core.geo.angleDiffDeg
import com.apexdash.core.model.ImuSample
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

enum class TiltSource { SENSOR, GPS, DEMO }

/** How the car is sitting, in degrees: nose up and leaning right are positive. Null where there's no telling. */
data class TiltInfo(val pitchDeg: Double?, val rollDeg: Double?, val source: TiltSource)

/** Which way is up for the head unit (in its own axes) when the car is level. */
@Serializable
data class LevelMark(val up: List<Double>, val stops: Int = 0, val byHand: Boolean = false)

/**
 * How far the car is tipped, from the head unit's motion sensor.
 *
 * A head unit is never mounted quite upright, so first it needs to know what level looks like. It takes
 * the average of the places you stop: some slope one way and some the other, so it settles on level
 * after a few drives. Or park somewhere flat and tell it ([setLevel]).
 *
 * On the move the sensor feels the car's own acceleration as well as gravity, and can't tell one from
 * the other. GPS can, so that's taken off, a second at a time.
 */
class TiltTracker(mark: LevelMark? = null) {
    var mark: LevelMark? = mark
        private set
    var pitchDeg: Double? = null
        private set
    var rollDeg: Double? = null
        private set

    /** The reading at rest, lightly smoothed. */
    private val rest = DoubleArray(3)
    private var restN = 0
    private var lastMs = 0L
    private var stillSince: Long? = null

    /** Everything felt since this stop settled, for its vote on what level is... */
    private val stop = DoubleArray(3)
    private var stopN = 0

    /**
     * ...apart from the last moments, kept back here: GPS takes a second or so to see the car move off, so they
     * may hold the pull-away, which would tip every stop's vote the same way.
     */
    private val recent = ArrayDeque<Chunk>()

    /**
     * Driven somewhere since the last vote. Parked with GPS wandering, one spot mustn't vote again and again;
     * and where a drive starts (home, most days) has no say, only the stops you drive to.
     */
    private var drove = false

    private class Chunk(val fromMs: Long) {
        val sum = DoubleArray(3)
        var n = 0
    }

    /** Everything felt since the fix that started this second. */
    private val felt = DoubleArray(3)
    private var feltN = 0
    private var fromMs: Long? = null
    private var fromSpeed = 0.0
    private var fromHeading: Double? = null

    fun reset() {
        pitchDeg = null
        rollDeg = null
        restN = 0
        stillSince = null
        stopN = 0
        stop.fill(0.0)
        recent.clear()
        drove = false
        startSecond(null, 0.0, null)
    }

    fun forget() {
        mark = null
        reset()
    }

    /** [forward] is the car's forwards in the head unit's axes, once that's been learned. */
    fun onImu(s: ImuSample, stationary: Boolean, forward: DoubleArray?) {
        val a = doubleArrayOf(s.ax, s.ay, s.az)
        val dt = ((s.elapsedMs - lastMs) / 1000.0).coerceIn(0.0, 0.2)
        lastMs = s.elapsedMs
        val k = if (restN == 0) 1.0 else 1 - exp(-dt / REST_TAU_S)
        for (i in 0..2) {
            rest[i] += k * (a[i] - rest[i])
            felt[i] += a[i]
        }
        restN++
        feltN++
        if (!stationary) {
            if (drove && stopN >= MIN_STOP_SAMPLES) {
                vote(unit(stop))
                drove = false
            }
            stillSince = null
            stopN = 0
            stop.fill(0.0)
            recent.clear()
            return
        }
        val since = stillSince ?: s.elapsedMs.also { stillSince = it }
        if (s.elapsedMs - since < SETTLE_MS) return
        val chunk = recent.lastOrNull()?.takeIf { s.elapsedMs - it.fromMs < CHUNK_MS } ?: Chunk(s.elapsedMs).also { recent.addLast(it) }
        for (i in 0..2) chunk.sum[i] += a[i]
        chunk.n++
        while (s.elapsedMs - recent.first().fromMs > HOLD_BACK_MS + CHUNK_MS) {
            val old = recent.removeFirst()
            for (i in 0..2) stop[i] += old.sum[i]
            stopN += old.n
        }
        if (mark == null && stopN >= MIN_STOP_SAMPLES) mark = LevelMark(unit(stop).toList())
        show(rest, 0.0, 0.0, forward, 1.0)
    }

    fun onFix(tMs: Long, speedMps: Double, headingDeg: Double?, forward: DoubleArray?) {
        if (speedMps > DROVE_MPS) drove = true
        val from = fromMs
        if (from == null || tMs - from > MAX_GAP_MS) {
            startSecond(tMs, speedMps, headingDeg)
            return
        }
        val dt = (tMs - from) / 1000.0
        if (dt < 0.9) return
        if (feltN > 5 && speedMps > MOVING_MPS) {
            val lon = (speedMps - fromSpeed) / dt / STANDARD_G
            val h0 = fromHeading
            val lat = if (h0 == null || headingDeg == null) 0.0
            else (speedMps + fromSpeed) / 2 * Math.toRadians(angleDiffDeg(h0, headingDeg)) / dt / STANDARD_G
            show(DoubleArray(3) { felt[it] / feltN }, lon, lat, forward, 1 - exp(-dt / MOVING_TAU_S))
        }
        startSecond(tMs, speedMps, headingDeg)
    }

    /** Parked on the flat: what it reads now is level. False if the car isn't still. */
    fun setLevel(): Boolean {
        // Parked, the last moments are as still as the rest.
        val sum = stop.copyOf()
        var n = stopN
        for (c in recent) {
            for (i in 0..2) sum[i] += c.sum[i]
            n += c.n
        }
        if (n < MIN_STOP_SAMPLES / 2) return false
        mark = LevelMark(unit(sum).toList(), byHand = true)
        return true
    }

    private fun startSecond(tMs: Long?, speed: Double, heading: Double?) {
        fromMs = tMs
        fromSpeed = speed
        fromHeading = heading
        felt.fill(0.0)
        feltN = 0
    }

    /** One stop's say in what level is. A big difference means the head unit has been moved, so it starts again. */
    private fun vote(up: DoubleArray) {
        val m = mark
        val off = m?.let { Math.toDegrees(acos(dot(up, it.up.toDoubleArray()).coerceIn(-1.0, 1.0))) } ?: 180.0
        if (m == null || off > (if (m.byHand) MOVED_BY_HAND_DEG else MOVED_DEG)) {
            mark = LevelMark(up.toList(), 1)
            return
        }
        if (m.byHand) return
        val weight = min(m.stops, MOST_STOPS).toDouble()
        mark = LevelMark(unit(DoubleArray(3) { m.up[it] * weight + up[it] }).toList(), m.stops + 1)
    }

    private fun show(a: DoubleArray, lonG: Double, latG: Double, forward: DoubleArray?, blend: Double) {
        val up = mark?.up?.toDoubleArray() ?: return
        val f = forward ?: return
        val lean = dot(f, up)
        val fwd = unit(DoubleArray(3) { f[it] - up[it] * lean })
        val right = cross(fwd, up)
        // Pointing uphill, gravity pushes back along the nose; leaning right, it pushes away from the right.
        val pitch = Math.toDegrees(asin((dot(a, fwd) / STANDARD_G - lonG).coerceIn(-0.9, 0.9)))
        val roll = -Math.toDegrees(asin((dot(a, right) / STANDARD_G - latG).coerceIn(-0.9, 0.9)))
        pitchDeg = pitchDeg?.let { it + (pitch - it) * blend } ?: pitch
        rollDeg = rollDeg?.let { it + (roll - it) * blend } ?: roll
    }

    private companion object {
        const val REST_TAU_S = 0.4
        const val MOVING_TAU_S = 1.3
        const val SETTLE_MS = 1_200L
        const val HOLD_BACK_MS = 1_500L
        const val CHUNK_MS = 100L
        const val DROVE_MPS = 3.0
        const val MIN_STOP_SAMPLES = 50
        const val MOST_STOPS = 40
        const val MOVED_DEG = 13.0
        const val MOVED_BY_HAND_DEG = 25.0
        const val MOVING_MPS = 1.0
        const val MAX_GAP_MS = 3_000L

        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun unit(a: DoubleArray): DoubleArray {
            val n = sqrt(dot(a, a)).takeIf { it > 1e-9 } ?: 1.0
            return DoubleArray(3) { a[it] / n }
        }
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
            a[1] * b[2] - a[2] * b[1],
            a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0],
        )
    }
}

/**
 * How steep the TILT widget draws a tilt of [deg] degrees. A road car is seldom more than a few degrees
 * off level, which barely turns a picture, so it's drawn about five times as steep near level, easing
 * off so a steep track still fits: 1° looks like 4.5°, 5° like 17°, 10° like 25° and 30° like 37.5°. The
 * marks round the picture are drawn the same way, so they still read true.
 */
fun tiltDrawn(deg: Float): Float = TILT_GAIN * deg / (1f + abs(deg) / TILT_EASE)

private const val TILT_GAIN = 5f
private const val TILT_EASE = 10f
