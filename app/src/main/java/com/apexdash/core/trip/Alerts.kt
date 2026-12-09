package com.apexdash.core.trip

import com.apexdash.core.MPH_TO_MPS
import com.apexdash.core.UnitSystem
import kotlin.math.ceil
import kotlin.math.floor

/** Says so once as you go over a speed, and not again until you've dropped back below it. */
class SpeedAlarm {
    var over = false
        private set

    /** True at the moment you go over. */
    fun onSpeed(speedMps: Double, limitMps: Double): Boolean {
        if (over) {
            if (speedMps < limitMps - BACK_UNDER_MPS) over = false
            return false
        }
        over = speedMps > limitMps
        return over
    }

    companion object {
        private const val BACK_UNDER_MPS = 1.3

        /** The next limit up or down: a multiple of 5 mph or 10 km/h, from 20 mph to 160. */
        fun step(limitMps: Double, up: Boolean, units: UnitSystem): Double {
            val unit = if (units == UnitSystem.IMPERIAL) 5 * MPH_TO_MPS else 10 / 3.6
            val n = limitMps / unit
            val next = if (up) floor(n + 0.01) + 1 else ceil(n - 0.01) - 1
            return next.coerceIn(ceil(MIN_MPS / unit), floor(MAX_MPS / unit)) * unit
        }

        private const val MIN_MPS = 8.9
        private const val MAX_MPS = 71.6
    }
}

/**
 * How long you've been driving without a proper break. Traffic lights and filling up don't count as one:
 * it takes ten minutes standing still. After two hours it's time to stop, and it says so again every half hour.
 */
class BreakTimer {
    /** When this spell of driving began, on the engine's clock. */
    var sinceMs: Long? = null
        private set
    private var stillSince: Long? = null
    private var told = 0

    fun reset() {
        sinceMs = null
        stillSince = null
        told = 0
    }

    /** True at the moment a break is due. */
    fun onFix(tMs: Long, speedMps: Double): Boolean {
        if (speedMps < MOVING_MPS) {
            if (stillSince == null) stillSince = tMs
            return false
        }
        val still = stillSince
        if (sinceMs == null || (still != null && tMs - still >= BREAK_MS)) {
            sinceMs = tMs
            told = 0
        }
        stillSince = null
        if (tMs - sinceMs!! < DUE_MS + told * AGAIN_MS) return false
        told++
        return true
    }

    companion object {
        const val DUE_MS = 2 * 60 * 60_000L
        const val AGAIN_MS = 30 * 60_000L
        const val BREAK_MS = 10 * 60_000L
        private const val MOVING_MPS = 1.5
    }
}
