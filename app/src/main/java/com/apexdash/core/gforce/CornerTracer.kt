package com.apexdash.core.gforce

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * The path the G took through one corner, from the brakes to the exit. Plotted on the friction circle
 * a good one is a smooth D: brakes, easing off as you turn in, then round to the throttle.
 */
class CornerTrace(
    val lat: FloatArray,
    val lon: FloatArray,
    val count: Int,
    /** Which way it goes; null while you're still braking in a straight line. */
    val right: Boolean?,
    val peakG: Float,
    /** Seconds spent slowing down with neither pedal doing much. */
    val coastS: Float,
    /** How much of the braking was done while turning, 0 to 1; null if there wasn't any. */
    val trail: Float?,
    /** Still in it. */
    val live: Boolean,
    /** Goes up with every corner. */
    val number: Int,
)

/**
 * Follows the G through each corner. It starts when you brake or turn, and ends once you've stopped
 * doing either for half a second or start turning the other way. Readings can be a second apart
 * (GPS alone), so it fills in between them in a straight line.
 */
class CornerTracer {
    private var lat = FloatArray(FIRST_SIZE)
    private var lon = FloatArray(FIRST_SIZE)
    private var n = 0
    private var stepS = STEP_S
    private var sinceAdded = 0.0

    private var on = false
    private var way = 0
    private var number = 0
    private var peak = 0.0
    private var coastS = 0.0
    private var brakeS = 0.0
    private var trailS = 0.0
    private var lengthS = 0.0
    private var quietS = 0.0

    private var lastT = NONE
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var last: CornerTrace? = null
    private var cached: CornerTrace? = null
    private var stale = false

    fun reset() {
        on = false
        n = 0
        number = 0
        lastT = NONE
        last = null
        cached = null
        stale = false
    }

    fun onG(tMs: Long, latG: Double, lonG: Double, speedMps: Double) {
        if (lastT != NONE && tMs <= lastT) return
        val gap = if (lastT == NONE) 0L else tMs - lastT
        if (gap in 1..MAX_GAP_MS) {
            val steps = ceil(gap / 1000.0 / STEP_S).toInt().coerceAtLeast(1)
            val dt = gap / 1000.0 / steps
            for (i in 1..steps) {
                val f = i.toDouble() / steps
                step(dt, lastLat + (latG - lastLat) * f, lastLon + (lonG - lastLon) * f, speedMps)
            }
        } else if (on) {
            finish()
        }
        lastT = tMs
        lastLat = latG
        lastLon = lonG
    }

    private fun step(dt: Double, latG: Double, lonG: Double, speedMps: Double) {
        val turning = abs(latG) >= TURN_G
        val braking = lonG <= -BRAKE_G
        if (!on) {
            if (speedMps < GStats.EVENT_MIN_SPEED_MPS || !(turning || braking)) return
            begin()
        }
        val side = if (latG > 0) 1 else -1
        if (turning && way != 0 && side != way) {
            // An S-bend: straight into the next one.
            finish()
            begin()
        }
        if (turning) way = side
        stale = true
        sinceAdded += dt
        if (n == 0 || sinceAdded >= stepS - 1e-6) {
            add(latG.toFloat(), lonG.toFloat())
            sinceAdded = 0.0
        }
        lengthS += dt
        peak = max(peak, abs(latG))
        if (braking) {
            brakeS += dt
            if (turning) trailS += dt
        } else if (lonG < -COAST_G) {
            coastS += dt
        }
        quietS = if (turning || braking) 0.0 else quietS + dt
        if (quietS >= QUIET_S || speedMps < 1.0) finish()
    }

    private fun begin() {
        on = true
        n = 0
        stepS = STEP_S
        sinceAdded = 0.0
        way = 0
        peak = 0.0
        coastS = 0.0
        brakeS = 0.0
        trailS = 0.0
        lengthS = 0.0
        quietS = 0.0
        number++
    }

    private fun finish() {
        on = false
        stale = true
        // Braking for a junction, or a twitch of the wheel, isn't a corner: the last real one stays up.
        if (way != 0 && peak >= GStats.CORNER_START_G && lengthS >= MIN_S) last = trace(live = false)
    }

    private fun add(latG: Float, lonG: Float) {
        if (n == MAX_POINTS) {
            // A very long one: keep every other point.
            for (i in 0 until n / 2) {
                lat[i] = lat[2 * i]
                lon[i] = lon[2 * i]
            }
            n /= 2
            stepS *= 2
        }
        if (n == lat.size) {
            lat = lat.copyOf(n * 2)
            lon = lon.copyOf(n * 2)
        }
        lat[n] = latG
        lon[n] = lonG
        n++
    }

    private fun trace(live: Boolean) = CornerTrace(
        lat.copyOf(n), lon.copyOf(n), n,
        right = if (way == 0) null else way > 0,
        peakG = peak.toFloat(), coastS = coastS.toFloat(), trail = if (brakeS < MIN_BRAKE_S) null else (trailS / brakeS).toFloat(),
        live = live, number = number,
    )

    /** The corner you're in, or the last one you finished. */
    fun snapshot(): CornerTrace? {
        if (stale) {
            stale = false
            cached = if (on && (way != 0 || brakeS >= SHOW_BRAKES_S)) trace(live = true) else last
        }
        return cached
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val TURN_G = 0.14
        const val BRAKE_G = 0.10

        /** Slowing by more than this but less than [BRAKE_G] is drag and engine braking. */
        const val COAST_G = 0.02
        const val QUIET_S = 0.5
        const val MIN_S = 0.8
        const val MIN_BRAKE_S = 0.2
        const val SHOW_BRAKES_S = 0.5
        const val STEP_S = 0.05
        const val MAX_GAP_MS = 2_500L
        const val FIRST_SIZE = 128
        const val MAX_POINTS = 320
    }
}
