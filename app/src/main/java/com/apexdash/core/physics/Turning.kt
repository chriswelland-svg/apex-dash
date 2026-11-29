package com.apexdash.core.physics

import com.apexdash.core.STANDARD_G
import kotlin.math.abs

/**
 * How the car is turning, worked out from lateral G and speed (a = v²/r = v·ω). The GT-R shows
 * steering angle; without a steering sensor this shows what the steering achieves: how fast the
 * car is rotating and how tight the corner is.
 */
object Turning {
    const val MIN_SPEED_MPS = 3.0
    /** Below this the car is effectively going straight. */
    const val STRAIGHT_G = 0.04
    const val MAX_RADIUS_M = 2_000.0

    /** Turn rate in degrees per second, positive turning right; null when too slow to tell. */
    fun rateDegS(latG: Double, speedMps: Double): Double? =
        if (speedMps < MIN_SPEED_MPS) null else Math.toDegrees(latG * STANDARD_G / speedMps)

    /** Radius of the turn in metres; null going straight or too slow to tell. */
    fun radiusM(latG: Double, speedMps: Double): Double? {
        if (speedMps < MIN_SPEED_MPS || abs(latG) < STRAIGHT_G) return null
        val r = speedMps * speedMps / (abs(latG) * STANDARD_G)
        return r.takeIf { it <= MAX_RADIUS_M }
    }
}
