package com.apexdash.core.motion

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * Carries a value to each new reading in a straight line, over about as long as readings are apart.
 * With once-a-second GPS a gauge keeps moving between fixes instead of jumping or easing to a stop
 * every second; with a motion sensor it follows almost at once.
 */
class Glide(start: Float = 0f) {
    var value = start
        private set
    private var target = start
    private var rate = 0f

    /** True once it has reached the last reading. */
    val settled: Boolean get() = value == target

    fun step(to: Float, dt: Float, spanS: Float): Float {
        if (to != target) {
            target = to
            rate = abs(to - value) / spanS.coerceAtLeast(0.01f)
        }
        val left = target - value
        value = if (abs(left) <= rate * dt) target else value + sign(left) * rate * dt
        return value
    }

    fun jump(to: Float) {
        value = to
        target = to
        rate = 0f
    }
}

/** A [Glide] for a compass heading: it turns the short way round, and stays put without one. */
class HeadingGlide {
    private val glide = Glide()
    private var last: Float? = null
    val settled: Boolean get() = glide.settled

    /** Degrees, running on past 360 or below 0 as the car keeps turning. */
    val value: Float get() = glide.value

    fun step(headingDeg: Float?, dt: Float, spanS: Float): Float {
        if (headingDeg == null) return value
        val from = last
        if (from == null) {
            glide.jump(headingDeg)
            last = headingDeg
            return value
        }
        val to = from + shortestTurn(from, headingDeg)
        last = to
        return glide.step(to, dt, spanS)
    }

    companion object {
        /** The turn from one heading to another, -180 to 180 degrees. */
        fun shortestTurn(from: Float, to: Float): Float = (((to - from) % 360f + 540f) % 360f) - 180f
    }
}

/** A weight on a spring: it swings past its target and settles. Stepped finely, so long frames can't make it fly off. */
class Spring(private val stiffness: Float, private val damping: Float) {
    var x = 0f
        private set
    var v = 0f
        private set

    fun step(target: Float, dt: Float) {
        var left = dt
        while (left > 0f) {
            val h = min(left, MAX_STEP_S)
            v += ((target - x) * stiffness - v * damping) * h
            x += v * h
            left -= h
        }
    }

    /** At rest at [target]. */
    fun settle(target: Float) {
        x = target
        v = 0f
    }

    private companion object {
        const val MAX_STEP_S = 1f / 60f
    }
}

/**
 * Lets through at most [fps] of the display's frames a second. The moving gauges are the only
 * thing on the dash that redraws all the time, and a head unit's graphics chip is modest. If frames
 * keep coming late for several seconds it settles for half as many, so the rest of the dash stays quick.
 */
class FrameGate(fps: Int) {
    private var everyNs = 1_000_000_000L / fps
    private var last = NONE
    private var late = 0

    /** True once it has settled for half the frames. */
    var eased = false
        private set

    /**
     * Seconds since the last frame it let through (at most [MAX_S]), or 0 to skip this one.
     * [moving] is false after a gauge has been idling, when a long gap doesn't mean a slow display.
     */
    fun tick(nowNs: Long, moving: Boolean = true): Float {
        if (last == NONE) {
            last = nowNs
            return 0f
        }
        val gap = nowNs - last
        // A little early counts, or a 60 Hz display's every-other frame could just miss.
        if (gap < everyNs * 9 / 10) return 0f
        last = nowNs
        if (moving && !eased) {
            late = if (gap > everyNs * 14 / 10) late + 1 else max(0, late - 1)
            if (late >= TOO_LATE) {
                eased = true
                everyNs *= 2
            }
        }
        return min(gap / 1e9f, MAX_S)
    }

    companion object {
        /** After a pause (parked, or the page hidden) carry on from where things were. */
        const val MAX_S = 0.1f

        /** Late frames, less the ones on time: five seconds' worth at 20 a second. A stutter as a page opens doesn't count. */
        private const val TOO_LATE = 100
        private const val NONE = Long.MIN_VALUE
    }
}

/**
 * How fast to turn a wheel drawn for show, in radians a second: quicker with speed, but levelling
 * off at [top], because a repeating pattern that turns too far between frames flickers or seems to
 * run backwards.
 */
fun showSpin(speedMps: Float, top: Float): Float = top * (1f - exp(-speedMps.coerceAtLeast(0f) / 9f))

/**
 * How far something with a repeating pattern moves in a frame of [dt] seconds at [rate] a second:
 * never so much of its [spacing] that it would seem to stand still or run backwards, however slow
 * the frames get.
 */
fun patternStep(rate: Float, dt: Float, spacing: Float): Float = min(rate * dt, spacing * 0.42f)
