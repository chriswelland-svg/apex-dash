package com.apexdash.core.physics

import kotlin.math.ceil
import kotlin.math.hypot

/** How much is left in the cup (0 to 1), how often you've spilled it, and whether it's going over now. */
data class CupInfo(val level: Float = 1f, val spills: Int = 0, val spilling: Boolean = false)

/**
 * A cup of water on the dash, the old test of a smooth driver. What tips it over is how suddenly the
 * G changes: the water swings past and slops over the rim. Build the G up gently and it leans and stays
 * in, even at 0.8 G; snap to half a G and some goes. It holds less as it empties, so it spills less easily.
 */
class WaterCup {
    var level = 1.0
        private set
    var spills = 0
        private set
    var spilling = false
        private set

    // How far the water leans each way, in G, and how fast it's moving.
    private var x = 0.0
    private var vx = 0.0
    private var y = 0.0
    private var vy = 0.0
    private var dryS = 0.0

    private var lastT = NONE
    private var lastLat = 0.0
    private var lastLon = 0.0

    fun reset() {
        refill()
        spills = 0
        x = 0.0
        vx = 0.0
        y = 0.0
        vy = 0.0
        lastT = NONE
    }

    /** Full again, with the spills forgotten. */
    fun refill() {
        level = 1.0
        spills = 0
        spilling = false
        dryS = 0.0
    }

    val info: CupInfo get() = CupInfo(level.toFloat(), spills, spilling)

    fun onG(tMs: Long, latG: Double, lonG: Double, speedMps: Double) {
        if (lastT != NONE && tMs <= lastT) return
        val gap = if (lastT == NONE) 0L else tMs - lastT
        if (gap in 1..MAX_GAP_MS) {
            val steps = ceil(gap / 1000.0 / STEP_S).toInt().coerceAtLeast(1)
            val dt = gap / 1000.0 / steps
            for (i in 1..steps) {
                val f = i.toDouble() / steps
                step(dt, lastLat + (latG - lastLat) * f, lastLon + (lonG - lastLon) * f)
            }
        } else if (gap > MAX_GAP_MS) {
            x = latG
            y = lonG
            vx = 0.0
            vy = 0.0
        }
        lastT = tMs
        lastLat = latG
        lastLon = lonG
    }

    private fun step(dt: Double, lat: Double, lon: Double) {
        vx += ((lat - x) * STIFF - vx * DAMP) * dt
        x += vx * dt
        vy += ((lon - y) * STIFF - vy * DAMP) * dt
        y += vy * dt
        // A steady lean counts for about half: it's the swing that spills.
        val over = hypot(x - (1 - STEADY) * lat, y - (1 - STEADY) * lon) - (ROOM_G + MORE_ROOM_G * (1 - level))
        if (over > 0 && level > 0) {
            level = (level - over * POUR * dt).coerceAtLeast(0.0)
            if (!spilling) spills++
            spilling = true
            dryS = 0.0
        } else if (spilling) {
            dryS += dt
            if (dryS > ONE_SPILL_S) spilling = false
        }
    }

    companion object {
        /** The water's swing: the same spring LIQUID G uses. */
        const val STIFF = 34.0
        const val DAMP = 2.1
        const val STEADY = 0.55

        /** How far it can lean before it's over the rim: full, and how much further when it's empty. */
        const val ROOM_G = 0.5
        const val MORE_ROOM_G = 0.6
        private const val POUR = 1.2

        /** Slops closer together than this are one spill. */
        private const val ONE_SPILL_S = 0.9
        private const val STEP_S = 0.02
        private const val MAX_GAP_MS = 2_500L
        private const val NONE = Long.MIN_VALUE
    }
}
