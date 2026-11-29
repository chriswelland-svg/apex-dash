package com.apexdash.core.physics

import com.apexdash.core.STANDARD_G
import com.apexdash.core.geo.angleDiffDeg
import com.apexdash.core.geo.bearingDeg
import com.apexdash.core.geo.haversineM
import com.apexdash.core.model.Fix
import com.apexdash.core.model.GVec
import kotlin.math.abs
import kotlin.math.exp

/**
 * Derives car acceleration from GPS alone, so G-forces work on head units with no motion sensor:
 *  - longitudinal = change in Doppler speed over time
 *  - lateral      = speed x rate of change of heading (centripetal acceleration)
 * Values are lightly smoothed with a time-constant filter so 1 Hz and 25 Hz receivers behave alike.
 */
class GpsDynamics(private val smoothingTauS: Double = 0.35) {

    private var prev: Fix? = null
    private var prevSpeed = 0.0
    private var prevHeading: Double? = null
    private var lon = 0.0
    private var lat = 0.0

    /** Speed in m/s for the most recent fix (Doppler when available, otherwise from positions). */
    var speedMps = 0.0
        private set

    /** Course over ground for the most recent fix, or null when stationary/unknown. */
    var headingDeg: Double? = null
        private set

    var lastG: GVec = GVec.ZERO
        private set

    fun reset() {
        prev = null
        prevHeading = null
        prevSpeed = 0.0
        lon = 0.0
        lat = 0.0
        speedMps = 0.0
        headingDeg = null
        lastG = GVec.ZERO
    }

    fun update(fix: Fix): GVec {
        val p = prev
        val dt = if (p == null) 0.0 else (fix.elapsedMs - p.elapsedMs) / 1000.0
        val moved = if (p == null) 0.0 else haversineM(p.lat, p.lon, fix.lat, fix.lon)

        val speed = fix.speedMps ?: if (p != null && dt > 0) moved / dt else 0.0
        val heading = when {
            fix.bearingDeg != null && speed > MIN_HEADING_SPEED -> fix.bearingDeg
            p != null && moved > 2.0 && speed > MIN_HEADING_SPEED -> bearingDeg(p.lat, p.lon, fix.lat, fix.lon)
            else -> null
        }

        if (p == null || dt <= 0.0 || dt > MAX_GAP_S) {
            // First fix or a long gap (tunnel, head unit sleep): restart the derivatives.
            prev = fix
            prevSpeed = speed
            prevHeading = heading
            speedMps = speed
            headingDeg = heading
            lon = 0.0
            lat = 0.0
            lastG = GVec.ZERO
            return lastG
        }

        var aLon = (speed - prevSpeed) / dt
        var aLat = 0.0
        val ph = prevHeading
        if (heading != null && ph != null && speed > MIN_HEADING_SPEED && prevSpeed > MIN_HEADING_SPEED) {
            val dHeadingRad = Math.toRadians(angleDiffDeg(ph, heading))
            aLat = (speed + prevSpeed) / 2.0 * dHeadingRad / dt
        }

        // Reject physically impossible spikes from multipath / bad fixes.
        aLon = aLon.coerceIn(-MAX_ACCEL, MAX_ACCEL)
        aLat = aLat.coerceIn(-MAX_ACCEL, MAX_ACCEL)
        if (speed < 0.5 && prevSpeed < 0.5) {
            aLon = 0.0
            aLat = 0.0
        }

        val alpha = 1.0 - exp(-dt / smoothingTauS)
        lon += alpha * (aLon / STANDARD_G - lon)
        lat += alpha * (aLat / STANDARD_G - lat)

        prev = fix
        prevSpeed = speed
        if (heading != null) prevHeading = heading
        speedMps = speed
        headingDeg = heading ?: if (speed > MIN_HEADING_SPEED) headingDeg else null
        lastG = GVec(lon, lat)
        return lastG
    }

    companion object {
        const val MIN_HEADING_SPEED = 2.5 // m/s; GPS course is noise below ~5 mph
        const val MAX_GAP_S = 5.0
        const val MAX_ACCEL = 2.2 * STANDARD_G
    }
}

/** True when two headings are within [tolDeg] of each other. */
fun headingsAgree(a: Double, b: Double, tolDeg: Double): Boolean = abs(angleDiffDeg(a, b)) <= tolDeg
