package com.apexdash.core.physics

import com.apexdash.core.model.GVec
import com.apexdash.core.model.Zone
import kotlin.math.abs
import kotlin.math.exp

/**
 * Colours the driving line: braking (red), throttle (green), cornering (amber), coasting.
 *
 * Fixed thresholds (e.g. -0.35 g) leave a street drive almost entirely grey, so thresholds
 * adapt to how hard *this* session is being driven: each is a fraction of the recent
 * 90th-percentile load, clamped between a street floor and a track ceiling.
 */
class ZoneClassifier(private val memoryS: Double = 240.0) {

    private val brake = DecayingHistogram()
    private val accel = DecayingHistogram()
    private val lateral = DecayingHistogram()

    fun observe(g: GVec, speedMps: Double, dtS: Double) {
        if (speedMps < 3.0 || dtS <= 0) return
        val decay = exp(-dtS / memoryS)
        brake.decay(decay)
        accel.decay(decay)
        lateral.decay(decay)
        if (g.lon < -0.03) brake.add(-g.lon, dtS)
        if (g.lon > 0.03) accel.add(g.lon, dtS)
        if (abs(g.lat) > 0.03) lateral.add(abs(g.lat), dtS)
    }

    fun thresholds(): Thresholds = Thresholds(
        brake = (0.45 * brake.quantile(0.9, 0.5)).coerceIn(0.10, 0.35),
        throttle = (0.45 * accel.quantile(0.9, 0.35)).coerceIn(0.07, 0.25),
        corner = (0.50 * lateral.quantile(0.9, 0.6)).coerceIn(0.12, 0.45),
    )

    fun classify(g: GVec, speedMps: Double, t: Thresholds = thresholds()): Zone = when {
        speedMps < 2.0 -> Zone.COAST
        g.lon <= -t.brake -> Zone.BRAKE
        g.lon >= t.throttle -> Zone.THROTTLE
        abs(g.lat) >= t.corner -> Zone.CORNER
        else -> Zone.COAST
    }

    data class Thresholds(val brake: Double, val throttle: Double, val corner: Double)

    /** Weighted histogram of |g| in 0.02 g bins with exponential forgetting. */
    private class DecayingHistogram {
        private val bins = DoubleArray(BINS)
        private var total = 0.0

        fun decay(k: Double) {
            for (i in bins.indices) bins[i] *= k
            total *= k
        }

        fun add(value: Double, weight: Double) {
            val i = (value / BIN_WIDTH).toInt().coerceIn(0, BINS - 1)
            bins[i] += weight
            total += weight
        }

        fun quantile(q: Double, fallback: Double): Double {
            if (total < 5.0) return fallback // need ~5 s of data before adapting
            var acc = 0.0
            val target = q * total
            for (i in bins.indices) {
                acc += bins[i]
                if (acc >= target) return (i + 0.5) * BIN_WIDTH
            }
            return BINS * BIN_WIDTH
        }

        companion object {
            const val BIN_WIDTH = 0.02
            const val BINS = 90
        }
    }
}
