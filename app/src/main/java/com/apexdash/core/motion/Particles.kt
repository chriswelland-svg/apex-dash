package com.apexdash.core.motion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * The streaks on the WARP gauge: points spread through a tunnel that come towards you at the car's
 * speed. A point's depth runs from 1 (far away) down to [NEAREST], then it starts again far off
 * somewhere else. Seeded, so renders always come out the same.
 */
class StarField(val count: Int, seed: Int = 7) {
    private val random = Random(seed)
    val angle = FloatArray(count) { random.nextFloat() * TAU }

    /** Distance from the middle of the tunnel. */
    val radius = FloatArray(count) { newRadius() }
    val depth = FloatArray(count) { NEAREST + random.nextFloat() * (1f - NEAREST) }

    private fun newRadius() = 0.3f + random.nextFloat() * 0.9f

    fun step(dt: Float, speedMps: Float) {
        val by = dt * speedMps * DEPTH_PER_M
        if (by <= 0f) return
        for (i in 0 until count) {
            depth[i] -= by
            if (depth[i] < NEAREST) {
                depth[i] = 1f
                angle[i] = random.nextFloat() * TAU
                radius[i] = newRadius()
            }
        }
    }

    /** Where the far end of a streak at [z] is: longer the faster you go. */
    fun tail(z: Float, speedMps: Float): Float = (z * (1.02f + speedMps * 0.0139f)).coerceAtMost(1.15f)

    companion object {
        const val NEAREST = 0.05f
        private const val DEPTH_PER_M = 0.028f
        private const val TAU = (2 * PI).toFloat()
    }
}

/**
 * Sparks off the brake disc on BRAKE GLOW, in units of the disc's radius from its middle. They
 * leave the bottom of the caliper the way the disc turns and fall. A fixed number, reused.
 */
class Sparks(val count: Int = 44, seed: Int = 3) {
    private val random = Random(seed)
    val x = FloatArray(count)
    val y = FloatArray(count)
    val vx = FloatArray(count)
    val vy = FloatArray(count)

    /** Seconds left to live; 0 or less when out. */
    val life = FloatArray(count)
    private var next = 0
    private var owed = 0f

    val any: Boolean get() = life.any { it > 0f }

    /** [rate] is sparks a second, [throwSpeed] how fast they leave, in disc radii a second. */
    fun step(dt: Float, rate: Float, throwSpeed: Float) {
        for (i in 0 until count) {
            if (life[i] <= 0f) continue
            life[i] -= dt
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
            vy[i] += GRAVITY * dt
        }
        owed = if (rate > 0f) owed + rate * dt else 0f
        while (owed >= 1f) {
            owed -= 1f
            val a = 0.74f + random.nextFloat() * 0.14f
            x[next] = cos(a) * 0.95f
            y[next] = sin(a) * 0.95f
            val away = throwSpeed * (0.7f + random.nextFloat() * 0.6f)
            vx[next] = -sin(a) * away - random.nextFloat() * 0.6f
            vy[next] = cos(a) * away * (0.4f + random.nextFloat() * 0.6f)
            life[next] = LIFE_S
            next = (next + 1) % count
        }
    }

    companion object {
        const val LIFE_S = 0.5f
        private const val GRAVITY = 4.2f
    }
}
