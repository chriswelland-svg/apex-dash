package com.apexdash.core.perf

import kotlinx.serialization.Serializable

/** The slip a drag strip hands you after a run. Times are milliseconds from the car leaving the line. */
@Serializable
data class TimeSlip(
    val utcMs: Long = 0,
    /** From the green light to moving off; negative if you went early. Null if the lights weren't run. */
    val reactionMs: Long? = null,
    /** The motion sensor timed the start, so it's good to hundredths. From GPS alone it's only good to tenths. */
    val sharp: Boolean = false,
    val sixtyFt: Long? = null,
    val threeThirtyFt: Long? = null,
    val eighth: Long? = null,
    val eighthMps: Double? = null,
    val thousandFt: Long? = null,
    val quarter: Long? = null,
    val quarterMps: Double? = null,
    /** Which run it was, counting from when you first used it. */
    val number: Int = 0,
)

/** A drag strip's starting lights: three ambers half a second apart, then green. */
object StartLights {
    const val AMBER_MS = 500L

    /** From tapping the button to the first amber: never quite the same, so you can't learn it. */
    const val MIN_WAIT_MS = 1_200L
    const val MAX_WAIT_MS = 2_400L

    /** The lights go out again if you don't go. */
    const val STAY_MS = 8_000L

    /** How many ambers have come on, 0 to 3, and then green: 4. Each goes out as the next comes on. */
    fun lit(greenAtMs: Long, nowMs: Long): Int = when {
        nowMs >= greenAtMs -> 4
        nowMs >= greenAtMs - AMBER_MS -> 3
        nowMs >= greenAtMs - 2 * AMBER_MS -> 2
        nowMs >= greenAtMs - 3 * AMBER_MS -> 1
        else -> 0
    }
}

/**
 * Feels the instant the car moves off, from its motion sensor: a push forwards that lasts. Working it out
 * from GPS speed is only good to a few tenths of a second.
 */
class LaunchSensor {
    private var base = 0.0
    private var samples = 0
    private var risingSince = 0L
    private var rising = 0

    var feltMs: Double? = null
        private set

    fun reset() {
        samples = 0
        rising = 0
        feltMs = null
    }

    /** Every reading while the car waits on the line. */
    fun onG(tMs: Long, lonG: Double) {
        if (samples == 0) base = lonG
        val push = lonG - base
        if (push >= PUSH_G) {
            if (rising++ == 0) risingSince = tMs
            if (rising >= SURE && feltMs == null) feltMs = (risingSince - LAG_MS).toDouble()
        } else {
            rising = 0
            // Rocked, or someone got in: it settled again without going anywhere.
            feltMs?.let { if (push < PUSH_G / 2 && tMs - it > SETTLE_MS) feltMs = null }
            base += (lonG - base) * (if (samples < 25) 0.2 else 0.02)
        }
        samples++
    }

    private companion object {
        const val PUSH_G = 0.07
        const val SURE = 4

        /** The sensor's smoothing, and the time it takes to push this hard. */
        const val LAG_MS = 140L
        const val SETTLE_MS = 900L
    }
}
