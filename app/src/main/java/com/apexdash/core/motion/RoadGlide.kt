package com.apexdash.core.motion

import com.apexdash.core.road.BendFinder
import com.apexdash.core.road.RoadAhead
import com.apexdash.core.road.Stretch
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min

/**
 * Where the car is on the co-driver's road between fixes. It carries on at its last speed, so the road
 * rolls by smoothly with once-a-second GPS, and eases on to each new fix instead of jumping to it.
 */
class RoadGlide {
    private var last: RoadAhead? = null
    private var age = 0f

    var carM = 0.0
        private set

    /** True while the road is going by. */
    fun step(ahead: RoadAhead?, dt: Float): Boolean {
        val prev = last
        last = ahead
        if (ahead == null) return false
        if (prev == null || prev.lock != ahead.lock) {
            carM = ahead.carM
            age = 0f
            return true
        }
        if (prev.atMs != ahead.atMs) age = 0f
        if (age >= MAX_AGE_S) return false // No fix for a while: wait for one.
        age = min(age + dt, MAX_AGE_S)
        carM += ahead.speedMps * dt
        carM += (ahead.carM + ahead.speedMps * age - carM) * (1 - exp(-dt / EASE_S))
        return ahead.speedMps > 0.5
    }

    private companion object {
        const val MAX_AGE_S = 2.5f
        const val EASE_S = 0.35f
    }
}

/** The road's heading [m] metres along, in radians; straight on past either end. */
fun Stretch.headingAt(m: Double): Float {
    val x = ((m - fromM) / BendFinder.STEP_M).coerceIn(0.0, (heading.size - 1).toDouble())
    val i = floor(x).toInt().coerceAtMost(heading.size - 2)
    return heading[i] + (heading[i + 1] - heading[i]) * (x - i).toFloat()
}
