package com.apexdash.core.aplog

import kotlinx.serialization.Serializable
import java.io.BufferedReader
import java.io.Reader
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One logged column, e.g. "Boost" in "psi". NaN where a row had no value. */
class ApChannel(val name: String, val unit: String, val values: FloatArray) {
    val header: String get() = if (unit.isEmpty()) name else "$name ($unit)"
}

/**
 * What a channel means. Matched by name, so any Accessport monitor layout works: an exact name
 * match wins, then the first header containing a pattern (patterns are tried in order).
 */
enum class ApRole(val label: String, private val decimals: Int, private val patterns: List<String>) {
    SPEED("SPEED", 0, listOf("vehicle speed", "veh speed", "vehicle spd")),
    BOOST("BOOST", 1, listOf("boost")),
    RPM("RPM", 0, listOf("rpm", "engine speed")),
    THROTTLE("THROTTLE", 0, listOf("throttle pos", "throttle", "accel pos", "accelerator")),
    GEAR("GEAR", 0, listOf("gear position", "gear pos", "gear")),
    COOLANT("COOLANT", 0, listOf("coolant")),
    INTAKE("INTAKE", 0, listOf("intake temp", "intake air temp", "iat", "charge air temp")),
    KNOCK("FB KNOCK", 2, listOf("feedback knock", "fbk")),
    FLKC("FINE KNOCK", 2, listOf("fine knock", "flkc")),
    DAM("DAM", 2, listOf("dyn adv mult", "(dam)")),
    TIMING("TIMING", 1, listOf("ignition timing", "ign timing")),
    AFR("AFR", 1, listOf("af sens 1 ratio", "wideband", "afr")),
    LOAD("LOAD", 2, listOf("calculated load", "engine load", "load"));

    fun find(channels: List<ApChannel>): ApChannel? {
        for (pat in patterns) channels.firstOrNull { it.name.lowercase(Locale.US) == pat }?.let { return it }
        for (pat in patterns) channels.firstOrNull { it.header.lowercase(Locale.US).contains(pat) }?.let { return it }
        return null
    }

    /** "12.4", "−0.70", "5420": the precision tuners expect for this channel, with a true minus sign. */
    fun format(v: Float): String = String.format(Locale.US, "%.${decimals}f", v).replace('-', '−')

    companion object {
        /** What the replay shows, most useful first. */
        val DISPLAY = listOf(BOOST, RPM, THROTTLE, GEAR, COOLANT, INTAKE, KNOCK, DAM, FLKC, TIMING, AFR, LOAD)
    }
}

/** A parsed Accessport datalog: log time (s from its first row) plus every numeric column. */
class ApLog(val timesS: FloatArray, val channels: List<ApChannel>) {
    val size: Int get() = timesS.size
    val durationS: Double get() = if (size < 2) 0.0 else (timesS[size - 1] - timesS[0]).toDouble()

    fun channel(role: ApRole): ApChannel? = role.find(channels)

    /**
     * [ch] at log time [tS]: linear between rows, or the nearest row when [stepwise] (gear).
     * NaN outside the log.
     */
    fun valueAt(ch: ApChannel, tS: Double, stepwise: Boolean = false): Float {
        if (size == 0 || tS < timesS[0] || tS > timesS[size - 1]) return Float.NaN
        var lo = 0
        var hi = size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (timesS[mid] <= tS) lo = mid else hi = mid
        }
        val a = ch.values[lo]
        val b = ch.values[hi]
        val nearLo = tS - timesS[lo] <= timesS[hi] - tS
        if (stepwise || a.isNaN() || b.isNaN()) {
            return when {
                a.isNaN() -> b
                b.isNaN() -> a
                nearLo -> a
                else -> b
            }
        }
        val span = timesS[hi] - timesS[lo]
        val u = if (span <= 0f) 0f else ((tS - timesS[lo]) / span).toFloat()
        return a + (b - a) * u
    }

    /** Logged vehicle speed in m/s, or null if the log has no speed channel. */
    fun speedMps(): FloatArray? {
        val ch = channel(ApRole.SPEED) ?: return null
        val k = when (ch.unit.lowercase(Locale.US).trim()) {
            "km/h", "kph", "kmh" -> 1f / 3.6f
            "m/s" -> 1f
            else -> 0.44704f // mph: the Accessport's US default
        }
        return FloatArray(ch.values.size) { ch.values[it] * k }
    }
}

/**
 * Reads Accessport datalog CSVs: a header row starting with "Time (sec)" and "Name (unit)"
 * columns, one row per sample. The trailing "AP Info:[...]" column is ignored.
 */
object ApLogParser {
    private val NAME_UNIT = Regex("""^(.*?)\s*\(([^()]*)\)\s*$""")

    fun parse(reader: Reader, maxRows: Int = 600_000): ApLog {
        val br = reader as? BufferedReader ?: BufferedReader(reader)
        var header: List<String>? = null
        while (true) {
            val line = br.readLine() ?: break
            val cells = split(line.removePrefix("\uFEFF"))
            if (cells.isNotEmpty() && cells[0].lowercase(Locale.US).startsWith("time")) {
                header = cells
                break
            }
        }
        val h = header ?: throw IllegalArgumentException("No header row starting with Time")
        val timeScale = if (nameUnit(h[0]).second.lowercase(Locale.US) == "ms") 0.001 else 1.0
        val keep = h.indices.filter { i -> i > 0 && h[i].isNotBlank() && !h[i].lowercase(Locale.US).startsWith("ap info") }
        var times = FloatArray(1024)
        var cols = Array(keep.size) { FloatArray(1024) }
        var n = 0
        var lastT = Float.NEGATIVE_INFINITY
        while (n < maxRows) {
            val line = br.readLine() ?: break
            if (line.isBlank()) continue
            val cells = split(line)
            val t = cells.getOrNull(0)?.toDoubleOrNull()?.let { (it * timeScale).toFloat() } ?: continue
            if (t <= lastT) continue
            if (n == times.size) {
                times = times.copyOf(n * 2)
                cols = Array(cols.size) { cols[it].copyOf(n * 2) }
            }
            times[n] = t
            for ((k, i) in keep.withIndex()) cols[k][n] = cells.getOrNull(i)?.toFloatOrNull() ?: Float.NaN
            lastT = t
            n++
        }
        val channels = keep.mapIndexed { k, i ->
            val (name, unit) = nameUnit(h[i])
            ApChannel(name, unit, cols[k].copyOf(n))
        }
        return ApLog(times.copyOf(n), channels)
    }

    fun nameUnit(header: String): Pair<String, String> {
        val m = NAME_UNIT.matchEntire(header.trim())
        return if (m != null) m.groupValues[1].trim() to m.groupValues[2].trim() else header.trim() to ""
    }

    private fun split(line: String): List<String> = line.split(',').map { it.trim().removeSurrounding("\"") }
}

/**
 * Lines a datalog up with a drive by matching its vehicle-speed trace to GPS speed: tries every
 * offset (1 s steps, then 0.05 s around the best) and fits a speed scale so a car whose speed
 * sensor reads a few percent off still matches.
 */
object ApAlign {
    /** Log time s corresponds to drive time s + [offsetS]. */
    class Result(val offsetS: Double, val speedScale: Double, val rmsMps: Double, val overlapS: Double)

    const val MAX_RMS_MPS = 1.6    // ~3.5 mph average mismatch at the best offset
    const val MIN_MOTION_MPS = 2.0 // the overlap must include real speed changes, or any offset "fits"

    fun align(driveT: DoubleArray, driveV: DoubleArray, logT: DoubleArray, logV: DoubleArray): Result? {
        if (driveT.size < 10 || logT.size < 10) return null
        val l0 = logT.first()
        val l1 = logT.last()
        val step = 0.1
        val n = ((l1 - l0) / step).toInt() + 1
        val grid = resample(logT, logV, l0, step, n)
        fun logAt(t: Double): Double {
            val x = (t - l0) / step
            val i = x.toInt().coerceIn(0, n - 1)
            val i2 = min(i + 1, n - 1)
            return grid[i] + (grid[i2] - grid[i]) * (x - i).coerceIn(0.0, 1.0)
        }

        val d0 = driveT.first()
        val d1 = driveT.last()
        val shorter = min(l1 - l0, d1 - d0)
        if (shorter < 15.0) return null
        val minOverlap = max(15.0, 0.8 * shorter)
        val lo = d0 - l1 + minOverlap
        val hi = d1 - l0 - minOverlap
        if (hi < lo) return null

        fun score(off: Double): Result? {
            val a = lowerBound(driveT, l0 + off)
            val b = lowerBound(driveT, l1 + off + 1e-9)
            if (b - a < 10) return null
            val overlap = driveT[b - 1] - driveT[a]
            if (overlap < minOverlap) return null
            var svu = 0.0
            var suu = 0.0
            var svv = 0.0
            for (i in a until b) {
                val v = driveV[i]
                val u = logAt(driveT[i] - off)
                svu += v * u
                suu += u * u
                svv += v * v
            }
            if (suu < 1e-6) return null
            val k = (svu / suu).coerceIn(0.8, 1.25)
            val sse = svv - 2 * k * svu + k * k * suu
            return Result(off, k, sqrt(max(sse, 0.0) / (b - a)), overlap)
        }

        var best: Result? = null
        var off = lo
        while (off <= hi) {
            score(off)?.let { r -> if (best == null || r.rmsMps < best!!.rmsMps) best = r }
            off += 1.0
        }
        val coarse = best ?: return null
        var fine: Result = coarse
        var o = coarse.offsetS - 1.5
        while (o <= coarse.offsetS + 1.5) {
            score(o)?.let { r -> if (r.rmsMps < fine.rmsMps) fine = r }
            o += 0.05
        }
        if (fine.rmsMps > MAX_RMS_MPS) return null
        val a = lowerBound(driveT, l0 + fine.offsetS)
        val b = lowerBound(driveT, l1 + fine.offsetS + 1e-9)
        if (stdDev(driveV, a, b) < MIN_MOTION_MPS) return null
        return fine
    }

    private fun resample(t: DoubleArray, v: DoubleArray, t0: Double, step: Double, n: Int): DoubleArray {
        val out = DoubleArray(n)
        var j = 0
        var last = v.firstOrNull { !it.isNaN() } ?: 0.0
        for (k in 0 until n) {
            val tk = t0 + k * step
            while (j < t.size - 2 && t[j + 1] <= tk) j++
            val j2 = min(j + 1, t.size - 1)
            val a = v[j]
            val b = v[j2]
            val span = t[j2] - t[j]
            val x = when {
                a.isNaN() && b.isNaN() -> last
                a.isNaN() -> b
                b.isNaN() || span <= 0 -> a
                else -> a + (b - a) * ((tk - t[j]) / span).coerceIn(0.0, 1.0)
            }
            out[k] = x
            last = x
        }
        return out
    }

    /** First index with t[i] >= x. */
    private fun lowerBound(t: DoubleArray, x: Double): Int {
        var lo = 0
        var hi = t.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (t[mid] < x) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun stdDev(v: DoubleArray, a: Int, b: Int): Double {
        if (b - a < 2) return 0.0
        var s = 0.0
        var ss = 0.0
        for (i in a until b) {
            s += v[i]
            ss += v[i] * v[i]
        }
        val n = (b - a).toDouble()
        return sqrt(max(ss / n - (s / n) * (s / n), 0.0))
    }
}

/** Where an imported log sits in its drive. Stored next to the drive as ap.json. */
@Serializable
data class ApImport(
    val fileName: String,
    val offsetS: Double,
    val speedScale: Double,
    val rmsMps: Double,
    val importedUtc: Long,
)

/** An imported log lined up with a drive. Drive time = seconds since the drive's first fix. */
class ApOverlay(val log: ApLog, val import: ApImport) {
    /** The roles this log can show, in display order. */
    val roles: List<ApRole> = ApRole.DISPLAY.filter { log.channel(it) != null }

    fun unit(role: ApRole): String = log.channel(role)?.unit ?: ""

    fun valueAt(role: ApRole, driveS: Double): Float? {
        val ch = log.channel(role) ?: return null
        return log.valueAt(ch, driveS - import.offsetS, stepwise = role == ApRole.GEAR).takeIf { !it.isNaN() }
    }
}
