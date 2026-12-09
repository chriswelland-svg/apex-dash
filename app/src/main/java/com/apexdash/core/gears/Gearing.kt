package com.apexdash.core.gears

import com.apexdash.core.aplog.ApLog
import com.apexdash.core.aplog.ApRole
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/** One gear: the engine speed it gives for every metre per second of road speed. */
@Serializable
data class Gear(
    val number: Int,
    val rpmPerMps: Double,
    /** False if the log never used it and it was filled in from a gearbox that matches the gears it did. */
    val measured: Boolean = true,
) {
    fun rpm(speedMps: Double): Double = rpmPerMps * speedMps
}

/** Your car's gears, lowest first, as learned from an Accessport log. */
@Serializable
data class Gearing(val gears: List<Gear>, val from: String = "", val learnedUtc: Long = 0) {
    val measured: Int get() = gears.count { it.measured }

    /** The lowest gear with room left to pull before [redline], which is the one that pulls hardest; null if they're all past it. */
    fun bestPull(speedMps: Double, redline: Int): Gear? = gears.firstOrNull { it.rpm(speedMps) <= redline * PULLS_TO }

    companion object {
        private const val PULLS_TO = 0.88

        /** For the demo drive, so the ladder can be tried without a log: a typical WRX five-speed. */
        val DEMO = Gearing(GearFit.BOXES[0].mapIndexed { i, r -> Gear(i + 1, r * 119.0, measured = false) }, "DEMO")
    }
}

/**
 * Works out a car's gears from a datalog. In gear with the clutch up, engine speed over road speed is the
 * same number all the time, a different one for each gear; so the log bunches up around one value per
 * gear. This finds the bunches. It needs no figures for the car, and takes tyre size and final drive into account by itself.
 */
object GearFit {
    /** Five-speeds Subaru fitted to WRXs. Only used to number the gears a log shows and fill in any it doesn't. */
    internal val BOXES = listOf(
        doubleArrayOf(3.166, 1.882, 1.296, 0.972, 0.738),
        doubleArrayOf(3.454, 1.947, 1.366, 0.972, 0.738),
    )

    private const val MIN_RPM = 1_100f
    private const val MIN_SPEED_MPS = 3f

    /** Changing gear or slipping the clutch, the ratio moves by far more than this in half a second. */
    private const val STEADY = 0.045
    private const val WINDOW_S = 0.25

    /** A gear has to be used for this long in all. */
    private const val MIN_GEAR_S = 0.7

    /** How closely a gearbox has to match the gears seen, and the final drives and tyres that make sense. */
    private const val MATCH = 0.016
    private val DRIVES = 95.0..150.0

    private const val BIN = 0.01
    private val LOW = ln(20.0)
    private const val BINS = 400

    /** Null if the log has no RPM or speed, or uses fewer than two gears. [speedScale] makes its speed agree with GPS. */
    fun learn(log: ApLog, speedScale: Double, from: String, nowUtc: Long): Gearing? {
        val rpm = log.channel(ApRole.RPM)?.values ?: return null
        val speed = log.speedMps() ?: return null
        val n = log.size
        val ratio = DoubleArray(n) { i ->
            val v = speed[i] * speedScale
            if (rpm[i].isNaN() || speed[i].isNaN() || rpm[i] < MIN_RPM || v < MIN_SPEED_MPS) Double.NaN else rpm[i] / v
        }
        // Only the moments it isn't changing, and how long each lasted.
        val at = ArrayList<Int>()
        val lasted = ArrayList<Double>()
        var a = 0
        var b = 0
        for (i in 0 until n) {
            if (ratio[i].isNaN()) continue
            while (log.timesS[a] < log.timesS[i] - WINDOW_S) a++
            while (b < n - 1 && log.timesS[b + 1] <= log.timesS[i] + WINDOW_S) b++
            var low = Double.MAX_VALUE
            var high = 0.0
            for (j in a..b) {
                if (ratio[j].isNaN()) {
                    low = 0.0
                    break
                }
                low = minOf(low, ratio[j])
                high = maxOf(high, ratio[j])
            }
            if (b - a < 2 || low <= 0 || high / low - 1 > STEADY) continue
            at += i
            lasted += (if (i > 0) log.timesS[i] - log.timesS[i - 1] else 0f).toDouble().coerceIn(0.0, 0.5)
        }
        val numbered = byLoggedGear(log, ratio, at, lasted)
        val seen = numbered?.values?.toList() ?: bunches(ratio, at, lasted)
        if (seen.size < 2) return null
        val box = BOXES.mapNotNull { match(it, seen, numbered?.keys?.toList()) }.minByOrNull { it.error }
        val gears = when {
            box != null -> box.ratios.mapIndexed { i, r ->
                val k = box.gears.indexOf(i)
                if (k >= 0) Gear(i + 1, seen[k]) else Gear(i + 1, r * box.drive, measured = false)
            }
            numbered != null -> numbered.map { (g, r) -> Gear(g, r) }
            seen.size >= 4 -> seen.mapIndexed { i, r -> Gear(i + 1, r) }
            else -> return null // Two or three gears of an unknown box: there's no telling which they are.
        }
        return Gearing(gears, from, nowUtc)
    }

    /** With the log's own gear number, if it has one that makes sense. */
    private fun byLoggedGear(log: ApLog, ratio: DoubleArray, at: List<Int>, lasted: List<Double>): Map<Int, Double>? {
        val gear = log.channel(ApRole.GEAR)?.values ?: return null
        val out = LinkedHashMap<Int, Double>()
        for (g in 1..7) {
            val mine = at.indices.filter { !gear[at[it]].isNaN() && gear[at[it]].roundToInt() == g }
            if (mine.sumOf { lasted[it] } < MIN_GEAR_S) continue
            out[g] = mine.map { ratio[at[it]] }.sorted().let { it[it.size / 2] }
        }
        val falls = out.values.zipWithNext().all { (low, high) -> high < low * 0.93 }
        return out.takeIf { it.size >= 2 && falls }
    }

    /** The values the ratio bunches up around, lowest gear (highest ratio) first. */
    private fun bunches(ratio: DoubleArray, at: List<Int>, lasted: List<Double>): List<Double> {
        val bins = DoubleArray(BINS)
        fun bin(r: Double) = ((ln(r) - LOW) / BIN).toInt().coerceIn(0, BINS - 1)
        for (i in at.indices) bins[bin(ratio[at[i]])] += lasted[i]
        val smooth = DoubleArray(BINS) { i ->
            var sum = 0.0
            for (o in -2..2) sum += bins.getOrElse(i + o) { 0.0 } * (3 - abs(o)) / 3.0
            sum
        }
        val out = ArrayList<Double>()
        while (out.size < 7) {
            val top = smooth.indices.maxBy { smooth[it] }
            val near = at.indices.filter { abs(bin(ratio[at[it]]) - top) <= 3 }
            if (smooth[top] <= 0 || near.sumOf { lasted[it] } < MIN_GEAR_S) break
            out += near.map { ratio[at[it]] }.sorted().let { it[it.size / 2] }
            for (i in max(0, top - 9)..minOf(BINS - 1, top + 9)) smooth[i] = 0.0
        }
        return out.sortedDescending()
    }

    private class Match(val ratios: DoubleArray, val gears: List<Int>, val drive: Double, val error: Double)

    /** Which of the box's gears [seen] are, if their steps match. */
    private fun match(box: DoubleArray, seen: List<Double>, numbers: List<Int>?): Match? {
        var best: Match? = null
        fun tryGears(gears: List<Int>) {
            val logs = gears.mapIndexed { k, g -> ln(seen[k] / box[g]) }
            val drive = logs.average()
            val error = logs.maxOf { abs(it - drive) }
            if (error < MATCH && exp(drive) in DRIVES && error < (best?.error ?: 1.0)) best = Match(box, gears, exp(drive), error)
        }
        fun pick(chosen: List<Int>, from: Int) {
            if (chosen.size == seen.size) tryGears(chosen) else for (g in from until box.size) pick(chosen + g, g + 1)
        }
        if (numbers == null) pick(emptyList(), 0) else if (numbers.all { it <= box.size }) tryGears(numbers.map { it - 1 })
        return best
    }
}
