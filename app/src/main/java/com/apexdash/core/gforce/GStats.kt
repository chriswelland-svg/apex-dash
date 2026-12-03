package com.apexdash.core.gforce

import com.apexdash.core.model.GVec
import com.apexdash.core.trip.PeakG
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max

/** A finished corner: the most lateral G it held, which way it turned and the slowest speed through it. */
data class CornerEvent(
    val peakG: Double,
    val right: Boolean,
    val minSpeedMps: Double,
    val durationMs: Long,
    val endMs: Long,
)

/** A finished braking zone: the hardest deceleration and the speeds before and after. */
data class BrakeEvent(
    val peakG: Double,
    val fromSpeedMps: Double,
    val toSpeedMps: Double,
    val durationMs: Long,
    val endMs: Long,
)

/** The last [GStats.TRACE_MS] of smoothed G, oldest first. [t] is the engine's monotonic clock. */
class GTrace(val t: LongArray, val lat: FloatArray, val lon: FloatArray, val count: Int) {
    companion object {
        val EMPTY = GTrace(LongArray(0), FloatArray(0), FloatArray(0), 0)
    }
}

/** Every G point of this drive (thinned) for the friction-circle cloud. Append-only, so a view never changes. */
class GCloud(val lat: FloatArray, val lon: FloatArray, val count: Int) {
    companion object {
        val EMPTY = GCloud(FloatArray(0), FloatArray(0), 0)
    }
}

/** Everything the G screen shows, as one snapshot. */
class GInfo(
    /** Readouts that hold their biggest value for [GStats.HOLD_MS] so they can be read at a glance. */
    val holdLat: Double,
    val holdLon: Double,
    val holdTotal: Double,
    /** Live (lightly smoothed) values. */
    val lat: Double,
    val lon: Double,
    val total: Double,
    /** Maxima since the drive started (or since the last reset). */
    val peak: PeakG,
    /**
     * The "grip shape": the most total G reached in each of [GStats.BINS] directions; 0 = not yet.
     * Bin i covers the angle i..i+1 times (360 / BINS) degrees, measured in (lat, lon) space from
     * +lat (right turn) towards +lon (accelerating).
     */
    val envelope: FloatArray,
    val trace: GTrace,
    val cloud: GCloud,
    val lastCorner: CornerEvent?,
    val lastBrake: BrakeEvent?,
    /** Corners finished since the drive started (or the last reset), their average and best peak G. */
    val corners: Int = 0,
    val avgCornerG: Double? = null,
    val bestCornerG: Double = 0.0,
) {
    /** [g] as a share of this drive's best total G, or null until there's a meaningful best. */
    fun shareOfMax(g: Double): Double? =
        peak.combined.takeIf { it >= MIN_MAX_FOR_SHARE }?.let { (g / it).coerceIn(0.0, 1.0) }

    companion object {
        const val MIN_MAX_FOR_SHARE = 0.3
        val EMPTY = GInfo(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, PeakG(), FloatArray(GStats.BINS), GTrace.EMPTY, GCloud.EMPTY, null, null)
    }
}

/**
 * G-force statistics for the G screen: peak-hold readouts, maxima in every direction, the grip
 * shape, a 30-second trace, the point cloud, and summaries of the last corner and braking zone.
 *
 * Input is smoothed with a short time constant first. At 1 Hz GPS that changes nothing (the
 * fixes are a second apart); with a motion sensor it stops a pothole or a door slam from setting
 * a record. Values beyond [MAX_PLAUSIBLE_G] are treated as glitches and never become maxima.
 */
class GStats {
    var peak = PeakG()
        private set

    /** The smoothed G of the latest sample. */
    var smoothed: GVec = GVec.ZERO
        private set

    var lastCorner: CornerEvent? = null
        private set
    var lastBrake: BrakeEvent? = null
        private set

    private var cornerCount = 0
    private var cornerPeakSum = 0.0
    private var bestCorner = 0.0

    private var lastT = NONE
    private var sLon = 0.0
    private var sLat = 0.0
    private var prevSpeed = 0.0

    private var hLat = 0.0
    private var hLatT = NONE
    private var hLon = 0.0
    private var hLonT = NONE
    private var hTot = 0.0
    private var hTotT = NONE

    private val env = FloatArray(BINS)

    private val trT = LongArray(TRACE_CAP)
    private val trLat = FloatArray(TRACE_CAP)
    private val trLon = FloatArray(TRACE_CAP)
    private var trHead = 0
    private var trSize = 0
    private var lastTraceT = NONE

    private var clLat = FloatArray(1024)
    private var clLon = FloatArray(1024)
    private var clN = 0
    private var clStep = CLOUD_STEP_MS
    private var lastCloudT = NONE

    private var corner: CornerAcc? = null
    private var brake: BrakeAcc? = null

    private var version = 0L
    private var cachedVersion = -1L
    private var cached = GInfo.EMPTY

    fun reset() {
        peak = PeakG()
        smoothed = GVec.ZERO
        lastCorner = null
        lastBrake = null
        cornerCount = 0
        cornerPeakSum = 0.0
        bestCorner = 0.0
        lastT = NONE
        sLon = 0.0
        sLat = 0.0
        prevSpeed = 0.0
        hLat = 0.0; hLatT = NONE
        hLon = 0.0; hLonT = NONE
        hTot = 0.0; hTotT = NONE
        env.fill(0f)
        trHead = 0
        trSize = 0
        lastTraceT = NONE
        clLat = FloatArray(1024)
        clLon = FloatArray(1024)
        clN = 0
        clStep = CLOUD_STEP_MS
        lastCloudT = NONE
        corner = null
        brake = null
        version++
    }

    /** One G reading at [t] ms (monotonic) while travelling at [speedMps]. Out-of-order readings are ignored. */
    fun onG(t: Long, g: GVec, speedMps: Double) {
        val prev = lastT
        if (prev != NONE && t <= prev) return
        lastT = t
        val a = if (prev == NONE || t - prev > MAX_SMOOTH_GAP_MS) 1.0 else 1.0 - exp(-(t - prev) / 1000.0 / SMOOTH_TAU_S)
        sLon += a * (g.lon - sLon)
        sLat += a * (g.lat - sLat)
        smoothed = GVec(sLon, sLat)
        val total = hypot(sLon, sLat)
        version++

        // Peak hold: a bigger value takes over at once; a smaller one only after the hold expires.
        if (abs(sLat) >= abs(hLat)) { hLat = sLat; hLatT = t } else if (t - hLatT > HOLD_MS) hLat = sLat
        if (abs(sLon) >= abs(hLon)) { hLon = sLon; hLonT = t } else if (t - hLonT > HOLD_MS) hLon = sLon
        if (total >= hTot) { hTot = total; hTotT = t } else if (t - hTotT > HOLD_MS) hTot = total

        val plausible = total <= MAX_PLAUSIBLE_G
        if (plausible && speedMps >= MIN_SPEED_MPS) {
            val c = peak
            peak = PeakG(
                brake = max(c.brake, -sLon),
                accel = max(c.accel, sLon),
                left = max(c.left, -sLat),
                right = max(c.right, sLat),
                combined = max(c.combined, total),
            )
            if (total >= ENVELOPE_MIN_G) {
                val bin = binOf(sLat, sLon)
                if (total > env[bin]) env[bin] = total.toFloat()
            }
            if (total >= CLOUD_MIN_G && (lastCloudT == NONE || t - lastCloudT >= clStep)) {
                addCloud(sLat.toFloat(), sLon.toFloat())
                lastCloudT = t
            }
        }
        if (lastTraceT == NONE || t - lastTraceT >= TRACE_STEP_MS) {
            trT[trHead] = t
            trLat[trHead] = sLat.toFloat()
            trLon[trHead] = sLon.toFloat()
            trHead = (trHead + 1) % TRACE_CAP
            if (trSize < TRACE_CAP) trSize++
            lastTraceT = t
        }
        if (plausible) {
            trackCorner(t, sLat, speedMps)
            trackBrake(t, sLon, speedMps)
        }
        prevSpeed = speedMps
    }

    /** The current statistics. Cheap to call repeatedly: rebuilt only after new readings. */
    fun snapshot(): GInfo {
        if (cachedVersion == version) return cached
        val info = GInfo(
            holdLat = hLat,
            holdLon = hLon,
            holdTotal = hTot,
            lat = sLat,
            lon = sLon,
            total = hypot(sLon, sLat),
            peak = peak,
            envelope = env.copyOf(),
            trace = traceSnapshot(),
            cloud = GCloud(clLat, clLon, clN),
            lastCorner = lastCorner,
            lastBrake = lastBrake,
            corners = cornerCount,
            avgCornerG = if (cornerCount > 0) cornerPeakSum / cornerCount else null,
            bestCornerG = bestCorner,
        )
        cached = info
        cachedVersion = version
        return info
    }

    // ------------------------------------------------------------------ internals

    private fun traceSnapshot(): GTrace {
        if (trSize == 0) return GTrace.EMPTY
        val newest = lastT
        var n = 0
        val start = (trHead - trSize + TRACE_CAP) % TRACE_CAP
        // Count the samples inside the window (they are in time order around the ring).
        for (i in 0 until trSize) {
            if (newest - trT[(start + i) % TRACE_CAP] <= TRACE_MS) n++
        }
        val t = LongArray(n)
        val lat = FloatArray(n)
        val lon = FloatArray(n)
        var j = 0
        for (i in 0 until trSize) {
            val k = (start + i) % TRACE_CAP
            if (newest - trT[k] <= TRACE_MS) {
                t[j] = trT[k]
                lat[j] = trLat[k]
                lon[j] = trLon[k]
                j++
            }
        }
        return GTrace(t, lat, lon, n)
    }

    private fun addCloud(lat: Float, lon: Float) {
        if (clN == clLat.size) {
            if (clN >= CLOUD_MAX) {
                // Full: keep every other point (in new arrays, so earlier views stay intact).
                val n = clN / 2
                val nl = FloatArray(clLat.size)
                val nn = FloatArray(clLon.size)
                for (i in 0 until n) {
                    nl[i] = clLat[2 * i]
                    nn[i] = clLon[2 * i]
                }
                clLat = nl
                clLon = nn
                clN = n
                clStep *= 2
            } else {
                clLat = clLat.copyOf(clN * 2)
                clLon = clLon.copyOf(clN * 2)
            }
        }
        clLat[clN] = lat
        clLon[clN] = lon
        clN++
    }

    private class CornerAcc(val right: Boolean, val startT: Long, var peak: Double, var minSpeed: Double, var lastAboveT: Long)

    private fun trackCorner(t: Long, lat: Double, speed: Double) {
        val mag = abs(lat)
        val right = lat > 0
        val c = corner
        if (c == null) {
            if (mag >= CORNER_START_G && speed >= EVENT_MIN_SPEED_MPS) corner = CornerAcc(right, t, mag, speed, t)
            return
        }
        if (right == c.right && mag >= CORNER_END_G) {
            if (mag > c.peak) c.peak = mag
            if (speed < c.minSpeed) c.minSpeed = speed
            c.lastAboveT = t
            return
        }
        val flipped = right != c.right && mag >= CORNER_START_G
        if (flipped || t - c.lastAboveT >= QUIET_MS) {
            val duration = c.lastAboveT - c.startT
            if (duration >= MIN_EVENT_MS) {
                lastCorner = CornerEvent(c.peak, c.right, c.minSpeed, duration, c.lastAboveT)
                cornerCount++
                cornerPeakSum += c.peak
                if (c.peak > bestCorner) bestCorner = c.peak
            }
            // An S-bend: the next corner starts straight away.
            corner = if (flipped && speed >= EVENT_MIN_SPEED_MPS) CornerAcc(right, t, mag, speed, t) else null
        }
    }

    private class BrakeAcc(val startT: Long, val fromSpeed: Double, var peak: Double, var minSpeed: Double, var lastAboveT: Long)

    private fun trackBrake(t: Long, lon: Double, speed: Double) {
        val decel = -lon
        val b = brake
        if (b == null) {
            // The speed before this reading is the better "from" speed: braking had already begun.
            val from = max(speed, prevSpeed)
            if (decel >= BRAKE_START_G && from >= EVENT_MIN_SPEED_MPS) brake = BrakeAcc(t, from, decel, speed, t)
            return
        }
        if (speed < b.minSpeed) b.minSpeed = speed
        if (decel >= BRAKE_END_G) {
            if (decel > b.peak) b.peak = decel
            b.lastAboveT = t
            return
        }
        if (t - b.lastAboveT >= QUIET_MS) {
            val duration = b.lastAboveT - b.startT
            if (duration >= MIN_EVENT_MS) lastBrake = BrakeEvent(b.peak, b.fromSpeed, b.minSpeed, duration, b.lastAboveT)
            brake = null
        }
    }

    companion object {
        private const val NONE = Long.MIN_VALUE

        const val BINS = 36
        const val HOLD_MS = 1_500L
        const val TRACE_MS = 30_000L
        const val TRACE_STEP_MS = 50L
        private const val TRACE_CAP = 1024

        const val SMOOTH_TAU_S = 0.15
        private const val MAX_SMOOTH_GAP_MS = 500L
        const val MAX_PLAUSIBLE_G = 1.8
        const val MIN_SPEED_MPS = 3.0
        private const val ENVELOPE_MIN_G = 0.08
        private const val CLOUD_MIN_G = 0.05
        private const val CLOUD_STEP_MS = 200L
        private const val CLOUD_MAX = 12_288

        const val CORNER_START_G = 0.25
        const val CORNER_END_G = 0.12
        const val BRAKE_START_G = 0.20
        const val BRAKE_END_G = 0.08
        const val EVENT_MIN_SPEED_MPS = 5.0
        const val MIN_EVENT_MS = 800L
        const val QUIET_MS = 600L

        /** Which envelope bin a (lat, lon) direction falls in. */
        fun binOf(lat: Double, lon: Double): Int {
            var a = atan2(lon, lat)
            if (a < 0) a += 2 * PI
            return ((a / (2 * PI)) * BINS).toInt().coerceIn(0, BINS - 1)
        }

        /** Centre angle of an envelope bin, radians, same convention as [binOf]. */
        fun binAngle(i: Int): Double = (i + 0.5) * 2 * PI / BINS
    }
}
