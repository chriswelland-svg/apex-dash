package com.apexdash.core.physics

import com.apexdash.core.STANDARD_G
import com.apexdash.core.model.GVec
import com.apexdash.core.model.ImuSample
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Learned mounting orientation of the head unit, persisted so the IMU is ready on the next drive. */
@Serializable
data class ImuCalibration(
    val up: List<Double>,      // unit vector, device axes
    val forward: List<Double>, // unit vector, device axes, perpendicular to up
)

enum class ImuState { NONE, LEVELING, LEARNING, READY, UNUSABLE }

/**
 * Turns raw accelerometer readings from a head unit mounted at an unknown angle into
 * car-frame G-forces, with no user calibration:
 *  1. "Up" is the average reading while the car is stopped (gravity).
 *  2. "Forward" is learned by correlating the horizontal acceleration with GPS-measured
 *     speed changes while driving in a straight line.
 * Until both are known (or if the sensor looks broken) the app keeps using GPS-derived G.
 * A slow GPS-referenced bias correction removes hill slope and small mounting errors.
 */
class ImuAligner(calibration: ImuCalibration? = null) {

    var state: ImuState = ImuState.NONE
        private set

    private var up: DoubleArray? = calibration?.up?.toDoubleArray()
    private var fwd: DoubleArray? = calibration?.forward?.toDoubleArray()

    // Gravity estimate while stationary
    private val gSum = DoubleArray(3)
    private var gCount = 0
    private var stillSinceMs: Long? = null

    /** Gravity readings waiting to be used: GPS takes a second or so to see the car pull away, so the newest may hold the launch. */
    private val pendingUp = ArrayDeque<Pair<Long, DoubleArray>>()

    // Forward-axis learning: sum of (gpsLonAccel * horizontalImuAccel)
    private val corr = DoubleArray(3)
    private var corrSamples = 0

    // Short running average of linear accel (device frame) between GPS fixes
    private val linSum = DoubleArray(3)
    private var linCount = 0

    // Output filter
    private var outLon = 0.0
    private var outLat = 0.0
    private var lastMs: Long? = null
    private var biasLon = 0.0
    private var biasLat = 0.0
    private var magnitudeSamples = 0
    private var magnitudeSum = 0.0

    init {
        if (up != null && fwd != null) state = ImuState.READY
    }

    val calibration: ImuCalibration?
        get() {
            val u = up ?: return null
            val f = fwd ?: return null
            return ImuCalibration(u.toList(), f.toList())
        }

    /** The car's forwards in the head unit's axes, once it has been learned. */
    val forwardAxis: DoubleArray? get() = fwd

    /** Feed every accelerometer sample. [stationary] comes from GPS speed. Returns car-frame G when READY. */
    fun onSample(s: ImuSample, stationary: Boolean): GVec? {
        if (state == ImuState.UNUSABLE) return null
        if (state == ImuState.NONE) state = ImuState.LEVELING

        val a = doubleArrayOf(s.ax, s.ay, s.az)
        val mag = norm(a)
        magnitudeSum += mag
        magnitudeSamples++
        if (magnitudeSamples == 200) {
            val avg = magnitudeSum / magnitudeSamples
            // A real accelerometer at rest/driving averages ~1 g. Anything else is a stub sensor.
            if (avg < 0.6 * STANDARD_G || avg > 1.4 * STANDARD_G) {
                state = ImuState.UNUSABLE
                return null
            }
        }

        // 1. Gravity (up) while the car is still for > 1.5 s. Each reading waits HOLD_BACK_MS before it's used, and
        //    goes unused if the car was moving off by then: a hard launch would tip "up" by 20 degrees or more.
        if (stationary) {
            val since = stillSinceMs ?: s.elapsedMs.also { stillSinceMs = it }
            if (s.elapsedMs - since > 1500) {
                for (i in 0..2) gSum[i] += a[i]
                gCount++
                if (gCount >= 50) {
                    pendingUp.addLast(s.elapsedMs to normalized(gSum))
                    gSum.fill(0.0)
                    gCount = 0
                }
                while (pendingUp.isNotEmpty() && s.elapsedMs - pendingUp.first().first > HOLD_BACK_MS) level(pendingUp.removeFirst().second)
            }
        } else {
            stillSinceMs = null
            gSum.fill(0.0)
            gCount = 0
            pendingUp.clear()
        }

        val u = up ?: return null
        // Linear acceleration (specific force minus gravity), horizontal part only.
        val lin = DoubleArray(3) { a[it] - u[it] * STANDARD_G }
        val vertical = dot(lin, u)
        val horiz = DoubleArray(3) { lin[it] - u[it] * vertical }
        for (i in 0..2) linSum[i] += horiz[i]
        linCount++

        val f = fwd ?: return null
        val right = cross(f, u) // forward x up = right
        val gLon = dot(horiz, f) / STANDARD_G
        val gLat = dot(horiz, right) / STANDARD_G

        val dt = lastMs?.let { (s.elapsedMs - it) / 1000.0 }?.coerceIn(0.0, 0.2) ?: 0.0
        lastMs = s.elapsedMs
        val alpha = if (dt == 0.0) 1.0 else 1.0 - exp(-dt / OUTPUT_TAU_S)
        outLon += alpha * (gLon - outLon)
        outLat += alpha * (gLat - outLat)
        state = ImuState.READY
        return GVec(outLon + biasLon, outLat + biasLat)
    }

    /**
     * Feed each GPS-derived acceleration (once per fix). Used to learn the forward axis and to
     * slowly pull the IMU towards GPS (removes hill slope and residual mounting error).
     */
    fun onGps(gps: GVec, speedMps: Double, dtS: Double) {
        val avg = if (linCount > 0) DoubleArray(3) { linSum[it] / linCount } else null
        linSum.fill(0.0)
        linCount = 0
        if (avg == null || up == null) return

        if (fwd == null) {
            val straight = abs(gps.lat) < 0.06 && abs(gps.lon) > 0.08 && speedMps > 3.0
            if (straight) {
                for (i in 0..2) corr[i] += gps.lon * avg[i]
                corrSamples++
                if (corrSamples >= 12 && norm(corr) > 0.6 * STANDARD_G) {
                    val u = up!!
                    val c = corr.copyOf()
                    val v = dot(c, u)
                    fwd = normalized(DoubleArray(3) { c[it] - u[it] * v })
                    state = ImuState.READY
                }
            }
            return
        }

        if (state == ImuState.READY && speedMps > 3.0 && dtS > 0) {
            val k = 1.0 - exp(-dtS / BIAS_TAU_S)
            biasLon += k * ((gps.lon - outLon) - biasLon)
            biasLat += k * ((gps.lat - outLat) - biasLat)
            biasLon = biasLon.coerceIn(-0.25, 0.25)
            biasLat = biasLat.coerceIn(-0.25, 0.25)
        }
    }

    private fun level(newUp: DoubleArray) {
        val oldUp = up
        up = newUp
        // If the unit was re-mounted (up moved > ~10 deg), forget the forward axis.
        if (oldUp != null && dot(oldUp, newUp) < 0.985) {
            fwd = null
            corr.fill(0.0)
            corrSamples = 0
        }
        if (state == ImuState.LEVELING) state = if (fwd == null) ImuState.LEARNING else ImuState.READY
    }

    fun forget() {
        pendingUp.clear()
        up = null
        fwd = null
        corr.fill(0.0)
        corrSamples = 0
        biasLon = 0.0
        biasLat = 0.0
        state = ImuState.NONE
    }

    private companion object {
        const val OUTPUT_TAU_S = 0.12
        const val BIAS_TAU_S = 8.0
        const val HOLD_BACK_MS = 1_500L

        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun norm(a: DoubleArray) = sqrt(dot(a, a))
        fun normalized(a: DoubleArray): DoubleArray {
            val n = norm(a).takeIf { it > 1e-9 } ?: 1.0
            return DoubleArray(3) { a[it] / n }
        }
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
            a[1] * b[2] - a[2] * b[1],
            a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0],
        )
    }
}
