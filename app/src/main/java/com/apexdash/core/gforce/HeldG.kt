package com.apexdash.core.gforce

import com.apexdash.core.storage.Sample
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The most G held for each of [HeldG.SECONDS] this drive, and what the car has held up to this moment. */
class HeldInfo(val best: FloatArray, val now: FloatArray) {
    companion object {
        val EMPTY = HeldInfo(FloatArray(HeldG.SECONDS.size), FloatArray(HeldG.SECONDS.size))
    }
}

/**
 * The most G you've kept up, and for how long: for each of [SECONDS], the highest G the car didn't
 * drop below for that long. A pothole or one bad fix can set a peak, but only grip can hold one.
 */
class HeldG {
    private val t = LongArray(CAP)
    private val g = FloatArray(CAP)
    private var head = 0
    private var size = 0

    /** Readings between two kept ones: the lowest counts, so thinning them out can't flatter. */
    private var lowest = Float.MAX_VALUE

    private val best = FloatArray(SECONDS.size)
    private val now = FloatArray(SECONDS.size)
    private var cached: HeldInfo? = HeldInfo.EMPTY

    fun reset() {
        head = 0
        size = 0
        lowest = Float.MAX_VALUE
        best.fill(0f)
        now.fill(0f)
        cached = HeldInfo.EMPTY
    }

    fun onG(tMs: Long, lat: Double, lon: Double, speedMps: Double) {
        if (size > 0 && tMs <= time(size - 1)) return
        val total = hypot(lat, lon)
        val held = if (speedMps < GStats.MIN_SPEED_MPS || total > GStats.MAX_PLAUSIBLE_G) 0f else total.toFloat()
        lowest = min(lowest, held)
        if (size > 0) {
            val gap = tMs - time(size - 1)
            if (gap < STEP_MS) return
            if (gap > MAX_GAP_MS) size = 0
        }
        t[head] = tMs
        g[head] = lowest
        lowest = Float.MAX_VALUE
        head = (head + 1) % CAP
        if (size < CAP) size++
        measure(tMs)
    }

    /** Walks back from the latest reading, keeping the lowest so far: that's what has been held since then. */
    private fun measure(tMs: Long) {
        var low = Float.MAX_VALUE
        var j = size - 1
        for (i in SECONDS.indices) {
            val from = tMs - (SECONDS[i] * 1000).toLong()
            while (j >= 0 && time(j) >= from) low = min(low, value(j--))
            now[i] = when {
                j + 1 < size && time(j + 1) == from -> low
                j < 0 -> 0f
                else -> {
                    val f = (from - time(j)).toFloat() / (time(j + 1) - time(j))
                    min(low, value(j) + (value(j + 1) - value(j)) * f)
                }
            }
            best[i] = max(best[i], now[i])
        }
        cached = null
    }

    fun snapshot(): HeldInfo = cached ?: HeldInfo(best.copyOf(), now.copyOf()).also { cached = it }

    private fun time(i: Int) = t[(head - size + i + CAP) % CAP]
    private fun value(i: Int) = g[(head - size + i + CAP) % CAP]

    companion object {
        val SECONDS = floatArrayOf(1f, 1.5f, 2f, 2.5f, 3f, 4f, 5f, 6f, 8f, 10f)

        /** The one the gauge leads with: three seconds, about as long as a proper corner. */
        const val HEADLINE = 4

        private const val CAP = 256
        private const val STEP_MS = 48L
        private const val MAX_GAP_MS = 2_500L

        /** What a saved drive held. */
        fun of(samples: List<Sample>): List<Float> {
            val h = HeldG()
            for (s in samples) h.onG(s.fix.elapsedMs, s.g.lat, s.g.lon, s.fix.speedMps ?: 0.0)
            return h.best.toList()
        }
    }
}
