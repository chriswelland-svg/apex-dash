package com.apexdash.core.sun

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Solar elevation from date/time and position (low-precision almanac, ~0.01 deg).
 * Lets the app switch to its dimmed night palette at dusk with no network or light sensor.
 */
object Sun {
    fun elevationDeg(utcMs: Long, lat: Double, lon: Double): Double = position(utcMs, lat, lon) { dec, hourAngle, latR ->
        Math.toDegrees(asin(sin(latR) * sin(dec) + cos(latR) * cos(dec) * cos(hourAngle)))
    }

    /** The compass direction of the sun: 90 in the east at an equinox sunrise, 180 due south, 270 in the west. */
    fun azimuthDeg(utcMs: Long, lat: Double, lon: Double): Double = position(utcMs, lat, lon) { dec, hourAngle, latR ->
        norm360(Math.toDegrees(atan2(-sin(hourAngle) * cos(dec), sin(dec) * cos(latR) - cos(dec) * cos(hourAngle) * sin(latR))))
    }

    /** The sun's declination and hour angle (both radians, west positive) and the latitude in radians. */
    private inline fun position(utcMs: Long, lat: Double, lon: Double, then: (Double, Double, Double) -> Double): Double {
        val n = utcMs / 86_400_000.0 + 2_440_587.5 - 2_451_545.0 // days since J2000
        val meanLon = norm360(280.460 + 0.9856474 * n)
        val g = Math.toRadians(norm360(357.528 + 0.9856003 * n))
        val lambda = Math.toRadians(meanLon + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val eps = Math.toRadians(23.439 - 0.0000004 * n)
        val ra = atan2(cos(eps) * sin(lambda), cos(lambda))
        val dec = asin(sin(eps) * sin(lambda))
        val gmstHours = ((18.697374558 + 24.06570982441908 * n) % 24 + 24) % 24
        val hourAngle = Math.toRadians(gmstHours * 15 + lon) - ra
        return then(dec, hourAngle, Math.toRadians(lat))
    }

    /** Night once the sun is a little below the horizon (civil dusk), so the dash dims as headlights go on. */
    fun isNight(utcMs: Long, lat: Double, lon: Double): Boolean = elevationDeg(utcMs, lat, lon) < -2.0

    /** The next sunrise or sunset after [utcMs]: when, and which. */
    data class Event(val utcMs: Long, val sunset: Boolean)

    /**
     * The next time the sun's upper edge crosses the horizon (elevation -0.833 degrees, which
     * allows for refraction): a sunset if it's up now, a sunrise if it's down. Found by stepping
     * forward 10 minutes at a time and then halving to within 15 seconds. Null where the sun
     * doesn't rise or set in the next 36 hours (polar summer or winter).
     */
    fun nextEvent(utcMs: Long, lat: Double, lon: Double): Event? {
        fun above(t: Long) = elevationDeg(t, lat, lon) > HORIZON_DEG
        val upNow = above(utcMs)
        var lo = utcMs
        var hi = utcMs
        var found = false
        while (hi - utcMs < 36 * 3_600_000L) {
            hi += STEP_MS
            if (above(hi) != upNow) {
                found = true
                break
            }
            lo = hi
        }
        if (!found) return null
        while (hi - lo > 15_000L) {
            val mid = (lo + hi) / 2
            if (above(mid) == upNow) lo = mid else hi = mid
        }
        return Event(hi, sunset = upNow)
    }

    private const val HORIZON_DEG = -0.833
    private const val STEP_MS = 10 * 60_000L

    private fun norm360(d: Double) = ((d % 360) + 360) % 360
}
