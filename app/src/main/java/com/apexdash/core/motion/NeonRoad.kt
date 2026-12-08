package com.apexdash.core.motion

import kotlin.math.sin
import kotlin.math.tanh

/** The scenery on the NEON ROAD gauge. */
object NeonRoad {
    /**
     * How sharply the road ahead bends, -1 (hard left) to 1 (hard right), from how tight the turn
     * is (cornering G over speed squared). So a slow hairpin bends more than a fast sweeper at the
     * same G. Fades out at a crawl, where the G says nothing about the road.
     */
    fun bend(latG: Float, speedMps: Float): Float {
        val v = speedMps.coerceAtLeast(4f)
        return tanh(latG * 9.81f / (v * v) * 60f) * (speedMps / 4f).coerceIn(0f, 1f)
    }

    /** Height of the hills on the horizon, 0 to 1, in the direction [bearingRad]. Joins up all the way round. */
    fun hills(bearingRad: Float): Float =
        (0.5f + 0.18f * sin(bearingRad * 3) + 0.16f * sin(bearingRad * 7 + 1f) + 0.1f * sin(bearingRad * 17) + 0.06f * sin(bearingRad * 31)).coerceIn(0f, 1f)
}
