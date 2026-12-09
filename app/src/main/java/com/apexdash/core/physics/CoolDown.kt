package com.apexdash.core.physics

import com.apexdash.core.STANDARD_G
import kotlin.math.exp
import kotlin.math.ln

/** [coolAtMs]: when the turbo should be cool enough to switch off, on the engine's clock; null if it already is. */
data class CoolInfo(val coolAtMs: Long? = null)

/**
 * How long to let the turbo cool before switching off, like the turbo timers of old: those guessed it from
 * how you'd been driving, and so does this. There's no temperature sensor here. It works out how hard the
 * engine has been pulling from the car's acceleration, speed and the hill it's on, lets that heat the
 * turbo, and cools it whenever you drive gently or idle.
 */
class CoolDown {
    /** 0 is cold, 1 as hot as it gets. */
    var heat = 0.0
        private set
    private var lastT: Long? = null

    fun reset() {
        heat = 0.0
        lastT = null
    }

    fun onG(tMs: Long, lonG: Double, speedMps: Double, gradePct: Double?) {
        val prev = lastT
        if (prev != null && tMs <= prev) return
        lastT = tMs
        if (prev == null) return
        val dt = (tMs - prev) / 1000.0
        heat *= exp(-dt / COOLS_IN_S)
        if (dt > MAX_GAP_S) return
        // Power at the wheels for every kilogram of car: to speed up, climb, and push through the air.
        val climbing = STANDARD_G * (gradePct ?: 0.0).coerceIn(-15.0, 15.0) / 100
        val power = speedMps * (lonG * STANDARD_G + climbing + DRAG * speedMps * speedMps + ROLLING)
        heat = (heat + GAIN * (power - CRUISING).coerceAtLeast(0.0) * dt).coerceAtMost(1.0)
    }

    val secondsLeft: Double get() = if (heat <= COOL) 0.0 else COOLS_IN_S * ln(heat / COOL)

    val info: CoolInfo get() = CoolInfo(lastT?.let { t -> secondsLeft.takeIf { it > 0 }?.let { t + (it * 1000).toLong() } })

    companion object {
        /** Full heat to cool enough takes a minute and a half. */
        const val MOST_S = 90.0
        private const val COOLS_IN_S = 60.0
        private val COOL = exp(-MOST_S / COOLS_IN_S)

        /** Watts per kilogram the engine can make without getting the turbo hot. */
        private const val CRUISING = 25.0
        private const val GAIN = 0.0015
        private const val DRAG = 0.00042
        private const val ROLLING = 0.12
        private const val MAX_GAP_S = 3.0
    }
}
