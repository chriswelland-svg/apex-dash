package com.apexdash.core.trip

import com.apexdash.core.geo.haversineM
import com.apexdash.core.model.Fix
import com.apexdash.core.model.GVec
import kotlin.math.max

data class PeakG(
    val brake: Double = 0.0,
    val accel: Double = 0.0,
    val left: Double = 0.0,
    val right: Double = 0.0,
    val combined: Double = 0.0,
)

data class TripInfo(
    val distanceM: Double = 0.0,
    val movingMs: Long = 0,
    val durationMs: Long = 0,
    val maxSpeedMps: Double = 0.0,
) {
    val avgMovingMps: Double get() = if (movingMs < 1000) 0.0 else distanceM / (movingMs / 1000.0)
}

/** Distance, moving time, average/max speed and peak G for the current drive. */
class TripComputer {
    private var prev: Fix? = null
    private var prevSpeed = 0.0
    private var startMs: Long? = null
    private var distance = 0.0
    private var moving = 0L
    private var maxSpeed = 0.0
    private var duration = 0L
    var peak = PeakG()
        private set

    fun reset() {
        prev = null
        startMs = null
        distance = 0.0
        moving = 0
        maxSpeed = 0.0
        duration = 0
        peak = PeakG()
    }

    fun onFix(fix: Fix, speedMps: Double) {
        val p = prev
        if (startMs == null) startMs = fix.elapsedMs
        if (p != null) {
            val dtMs = fix.elapsedMs - p.elapsedMs
            if (dtMs in 1..10_000) {
                // Doppler speed integrates far cleaner than summing noisy positions.
                val d = if (fix.speedMps != null) (prevSpeed + speedMps) / 2.0 * dtMs / 1000.0
                else haversineM(p.lat, p.lon, fix.lat, fix.lon)
                if (speedMps > 0.7 || prevSpeed > 0.7) {
                    distance += d
                    moving += dtMs
                }
            }
        }
        if (speedMps > maxSpeed) maxSpeed = speedMps
        duration = fix.elapsedMs - (startMs ?: fix.elapsedMs)
        prev = fix
        prevSpeed = speedMps
    }

    fun onG(g: GVec, speedMps: Double) {
        if (speedMps < 3.0) return
        val c = peak
        peak = PeakG(
            brake = max(c.brake, -g.lon),
            accel = max(c.accel, g.lon),
            left = max(c.left, -g.lat),
            right = max(c.right, g.lat),
            combined = max(c.combined, g.total),
        )
    }

    fun info() = TripInfo(distance, moving, duration, maxSpeed)
}
