package com.apexdash.core.tyres

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToLong

/**
 * Four made-up sensors for the demo drive, so the tyre widgets can be tried parked. The car has stood
 * for hours, so the tyres start cold; through the session they warm up, the front left most (it's on
 * the outside of the circuit's long right-handers), and the rear left has a slow leak. The rear
 * right's sensor battery is nearly flat. [startUtcMs] is the wall clock at the demo's first fix.
 */
class DemoTyres(private val startUtcMs: Long) {
    private class Tyre(val coldPsi: Double, val gainPsi: Double, val riseC: Double, val lostPsi: Double, val battery: Int)

    private val tyres = mapOf(
        Wheel.FL to Tyre(32.8, 6.6, 24.0, 0.2, 88),
        Wheel.FR to Tyre(33.0, 5.2, 19.0, 0.3, 85),
        Wheel.RL to Tyre(31.2, 3.8, 15.0, 2.0, 82),
        Wheel.RR to Tyre(32.6, 3.4, 13.0, 0.2, 15),
    )

    fun id(w: Wheel): String = "D3:40:5A:1${w.ordinal + 1}:B${w.ordinal + 1}:7${w.ordinal + 1}"

    /** The sensors on their wheels, the car parked for three hours, and when each tyre was last pumped up. */
    val setup: TyreSetup = TyreSetup(
        sensors = Wheel.entries.associateWith { id(it) },
        filled = tyres.mapValues { (_, t) ->
            ColdMark(TyrePhysics.at20(t.coldPsi * KPA_PER_PSI, AMBIENT_C) + t.lostPsi * KPA_PER_PSI, 20.0, startUtcMs - 9 * DAY_MS)
        },
        movedUtc = startUtcMs - 3 * 3_600_000L,
    )

    /** What [w]'s sensor reads [seconds] into the demo. */
    fun reading(w: Wheel, seconds: Double): TpmsReading {
        val t = tyres.getValue(w)
        val warm = if (seconds <= START_S) 0.0 else 1 - exp(-(seconds - START_S) / WARM_S)
        return TpmsReading(
            id = id(w), format = TpmsFormat.TPMSII,
            kpa = (t.coldPsi + t.gainPsi * warm) * KPA_PER_PSI,
            celsius = AMBIENT_C + t.riseC * warm,
            batteryPct = t.battery, number = w.ordinal + 1,
        )
    }

    /**
     * Gives [monitor] what the sensors send after [fromS] and up to [toS] seconds into the demo: each
     * one every [EVERY_S] seconds, taking turns. [startElapsedMs] is elapsed realtime at the first fix.
     */
    fun feed(monitor: TyreMonitor, fromS: Double, toS: Double, startElapsedMs: Long) {
        val due = ArrayList<Pair<Double, Wheel>>()
        for (w in Wheel.entries) {
            val offset = w.ordinal * EVERY_S / 4
            var k = ceil((fromS - offset) / EVERY_S)
            while (true) {
                val at = offset + k * EVERY_S
                if (at > toS) break
                if (at > fromS) due += at to w
                k++
            }
        }
        for ((at, w) in due.sortedBy { it.first }) {
            val ms = (at * 1000).roundToLong()
            monitor.onReading(reading(w, at), startElapsedMs + ms, startUtcMs + ms)
        }
    }

    companion object {
        /** The demo car moves off after standing this long (the demo drive's hold). */
        const val START_S = 5.0

        /** How quickly the tyres warm up. */
        const val WARM_S = 300.0
        const val EVERY_S = 4.0
        const val AMBIENT_C = 17.0
        private const val DAY_MS = 86_400_000L
    }
}
