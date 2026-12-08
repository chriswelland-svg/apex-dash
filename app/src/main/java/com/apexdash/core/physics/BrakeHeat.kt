package com.apexdash.core.physics

import kotlin.math.exp

/**
 * How hot the brakes look, 0 (cold) to 1 (glowing), for the BRAKE GLOW gauge. There's no sensor on
 * the discs: this adds up the speed your braking scrubs off, which is the energy that ends up in
 * them, and lets them cool in the airflow. It's exaggerated for show: one hard stop from 60 mph
 * glows orange here, where real discs need lap after lap.
 */
class BrakeHeat {
    var level = 0.0
        private set
    private var lastT: Long? = null

    /** The car's G at [tMs]; [lonG] is negative under braking. */
    fun onG(tMs: Long, lonG: Double, speedMps: Double) {
        val prev = lastT
        if (prev != null && tMs <= prev) return
        lastT = tMs
        if (prev == null) return
        val dt = (tMs - prev) / 1000.0
        level *= exp(-dt * (COOL_PARKED + COOL_PER_MPS * speedMps))
        // After a gap in the readings there's no telling how the braking went, so it only cools.
        if (dt <= MAX_GAP_S) level = (level + GAIN * (-lonG - COASTING_G).coerceAtLeast(0.0) * speedMps * dt).coerceAtMost(1.0)
    }

    fun reset() {
        level = 0.0
        lastT = null
    }

    companion object {
        /** Slowing this gently is drag and engine braking, not the brakes. */
        const val COASTING_G = 0.06
        private const val GAIN = 0.027
        private const val COOL_PARKED = 0.06
        private const val COOL_PER_MPS = 0.002
        private const val MAX_GAP_S = 3.0
    }
}
