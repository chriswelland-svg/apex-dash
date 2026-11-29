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
    fun elevationDeg(utcMs: Long, lat: Double, lon: Double): Double {
        val n = utcMs / 86_400_000.0 + 2_440_587.5 - 2_451_545.0 // days since J2000
        val meanLon = norm360(280.460 + 0.9856474 * n)
        val g = Math.toRadians(norm360(357.528 + 0.9856003 * n))
        val lambda = Math.toRadians(meanLon + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val eps = Math.toRadians(23.439 - 0.0000004 * n)
        val ra = atan2(cos(eps) * sin(lambda), cos(lambda))
        val dec = asin(sin(eps) * sin(lambda))
        val gmstHours = ((18.697374558 + 24.06570982441908 * n) % 24 + 24) % 24
        val hourAngle = Math.toRadians(gmstHours * 15 + lon) - ra
        val latR = Math.toRadians(lat)
        return Math.toDegrees(asin(sin(latR) * sin(dec) + cos(latR) * cos(dec) * cos(hourAngle)))
    }

    /** Night once the sun is a little below the horizon (civil dusk), so the dash dims as headlights go on. */
    fun isNight(utcMs: Long, lat: Double, lon: Double): Boolean = elevationDeg(utcMs, lat, lon) < -2.0

    private fun norm360(d: Double) = ((d % 360) + 360) % 360
}
