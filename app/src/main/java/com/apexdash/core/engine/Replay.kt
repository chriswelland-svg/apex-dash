package com.apexdash.core.engine

import com.apexdash.core.analysis.Corner
import com.apexdash.core.analysis.CornerFinder
import com.apexdash.core.analysis.CornerReport
import com.apexdash.core.analysis.LapComparison
import com.apexdash.core.analysis.LapTrace
import com.apexdash.core.aplog.ApOverlay
import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.geo.Vec2
import com.apexdash.core.gforce.GInfo
import com.apexdash.core.gforce.GStats
import com.apexdash.core.laps.GateGeom
import com.apexdash.core.model.SessionMeta
import com.apexdash.core.model.Track
import com.apexdash.core.physics.ZoneClassifier
import com.apexdash.core.storage.Sample
import kotlin.math.abs
import kotlin.math.max

/** G-force summary of a lap (or a whole drive) for the replay's lap table. */
class LapG(
    val peakLat: Double,
    /** Average lateral G while actually cornering (above [CORNERING_G]); null if it never cornered. */
    val avgCornerLat: Double?,
    val peakBrake: Double,
    val peakAccel: Double,
) {
    companion object {
        const val CORNERING_G = 0.25
    }
}

/** A saved session prepared for the replay screen: projected path, zone colours, lap index ranges. */
class ReplayModel(
    val meta: SessionMeta,
    val samples: List<Sample>,
    val projection: LocalProjection,
    val path: PathView,
    val lapRanges: List<IntRange>,
    val gates: List<Pair<Vec2, Vec2>>,
    /** An imported Accessport datalog lined up with this drive, if any. */
    val ap: ApOverlay? = null,
) {
    fun position(i: Int): Vec2 = Vec2(path.xs[i].toDouble(), path.ys[i].toDouble())

    /** Seconds since the drive's first fix (the time base imported logs are lined up against). */
    fun timeS(i: Int): Double =
        if (samples.isEmpty()) 0.0 else (samples[i].fix.elapsedMs - samples[0].fix.elapsedMs) / 1000.0

    val lapG: List<LapG> by lazy { lapRanges.map { gOf(it) } }
    val driveG: LapG by lazy { gOf(samples.indices) }

    /** Corner-by-corner breakdown of the laps (null without a valid lap). */
    val corners: CornerReport? by lazy { CornerReport.of(this) }

    /** Every corner of the whole drive, for drives without laps. */
    val driveCorners: List<Corner> by lazy { CornerFinder.find(samples) }

    private val traces = HashMap<Int, LapTrace?>()
    private val comparisons = HashMap<Long, LapComparison?>()

    /** Lap [lap] as a start-line-to-start-line trace (cached). */
    fun lapTrace(lap: Int): LapTrace? = synchronized(traces) { traces.getOrPut(lap) { LapTrace.of(this, lap) } }

    /** Lap [b] measured against lap [a] (cached). */
    fun compare(a: Int, b: Int): LapComparison? = synchronized(comparisons) {
        comparisons.getOrPut(a.toLong() shl 32 or b.toLong()) {
            val ta = lapTrace(a)
            val tb = lapTrace(b)
            if (ta == null || tb == null) null else LapComparison.of(ta, tb)
        }
    }

    /** The fastest valid lap, or null. */
    val bestLap: Int? get() = meta.laps.withIndex().filter { it.value.valid }.minByOrNull { it.value.timeMs }?.index

    /** Grip shape and maxima for part of the drive (what the replay's G circle shows). */
    fun gInfo(range: IntRange): GInfo {
        val g = GStats()
        for (i in range) {
            if (i !in samples.indices) continue
            val s = samples[i]
            g.onG(s.fix.elapsedMs, s.g, s.fix.speedMps ?: 0.0)
        }
        return g.snapshot()
    }

    private fun gOf(range: IntRange): LapG {
        var peakLat = 0.0
        var peakBrake = 0.0
        var peakAccel = 0.0
        var cornerSum = 0.0
        var cornerN = 0
        for (i in range) {
            if (i !in samples.indices) continue
            val s = samples[i]
            val v = s.fix.speedMps ?: 0.0
            if (v < GStats.MIN_SPEED_MPS || s.g.total > GStats.MAX_PLAUSIBLE_G) continue
            val lat = abs(s.g.lat)
            peakLat = max(peakLat, lat)
            peakBrake = max(peakBrake, -s.g.lon)
            peakAccel = max(peakAccel, s.g.lon)
            if (lat >= LapG.CORNERING_G) {
                cornerSum += lat
                cornerN++
            }
        }
        return LapG(peakLat, if (cornerN > 0) cornerSum / cornerN else null, peakBrake, peakAccel)
    }

    companion object {
        fun build(meta: SessionMeta, samples: List<Sample>, track: Track?, ap: ApOverlay? = null): ReplayModel {
            val first = samples.firstOrNull()?.fix
            val proj = when {
                track != null -> LocalProjection(track.origin.lat, track.origin.lon)
                first != null -> LocalProjection(first.lat, first.lon)
                else -> LocalProjection(0.0, 0.0)
            }
            // Two passes so colours use thresholds learned from the whole drive.
            val zones = ZoneClassifier(memoryS = 1e9)
            var prevMs: Long? = null
            for (s in samples) {
                val dt = prevMs?.let { (s.fix.elapsedMs - it) / 1000.0 } ?: 0.0
                zones.observe(s.g, s.fix.speedMps ?: 0.0, dt)
                prevMs = s.fix.elapsedMs
            }
            val t = zones.thresholds()
            val buf = PathBuffer(samples.size.coerceAtLeast(16))
            for (s in samples) {
                val p = proj.toLocal(s.fix.lat, s.fix.lon)
                buf.add(p.x.toFloat(), p.y.toFloat(), zones.classify(s.g, s.fix.speedMps ?: 0.0, t))
            }
            val ranges = meta.laps.map { lap ->
                val end = lap.startElapsedMs + lap.timeMs
                val a = samples.indexOfFirst { it.fix.elapsedMs >= lap.startElapsedMs }.coerceAtLeast(0)
                val b = samples.indexOfLast { it.fix.elapsedMs <= end }.coerceAtLeast(a)
                a..b
            }
            val gates = track?.let { tr -> (listOf(tr.startFinish) + tr.sectors).map { GateGeom(it, proj).let { g -> g.a to g.b } } } ?: emptyList()
            return ReplayModel(meta, samples, proj, buf.view(), ranges, gates, ap)
        }
    }
}
