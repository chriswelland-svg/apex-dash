package com.apexdash.core.analysis

import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.gforce.GStats
import com.apexdash.core.gforce.HeldG
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.SessionMeta
import com.apexdash.core.storage.Sample
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max

/** Where a G or speed best happened: [at] indexes the drive's thinned [DriveSummary.pathX]/[DriveSummary.pathY]. */
@Serializable
data class GSpot(
    val value: Double,
    val at: Int,
    val utcMs: Long,
    val speedMps: Double,
    val right: Boolean = false,
)

/** A timed run and the stretch of the drive it covered ([from]..[to] index the thinned path). */
@Serializable
data class PerfSpot(
    val kind: PerfKind,
    val timeMs: Long,
    val distanceM: Double,
    val trapSpeedMps: Double? = null,
    val utcMs: Long,
    val from: Int,
    val to: Int,
)

/**
 * Everything the records page needs from one saved drive, so it never has to reopen the drive:
 * its grip shape, its G and speed bests with where they happened, its timed runs, and a thinned
 * copy of the route (metres east/north of the first fix) for the mini maps.
 */
@Serializable
data class DriveSummary(
    val id: String,
    val startUtc: Long,
    val demo: Boolean,
    /** Sample count when summarised; a different count means the drive changed. */
    val samples: Int,
    val envelope: List<Float>,
    val peakCombined: Double,
    val corner: GSpot? = null,
    val brake: GSpot? = null,
    val accel: GSpot? = null,
    val topSpeed: GSpot? = null,
    val perf: List<PerfSpot> = emptyList(),
    val pathX: List<Float> = emptyList(),
    val pathY: List<Float> = emptyList(),
    /** The most G held for each of [HeldG.SECONDS]. */
    val held: List<Float> = emptyList(),
    val version: Int = VERSION,
) {
    companion object {
        const val VERSION = 2
        const val MAX_PATH = 240

        /**
         * G is cleaned exactly as on the G screen (same light smoothing, nothing under walking pace,
         * nothing over [GStats.MAX_PLAUSIBLE_G]), so a record always matches a maximum you could
         * have seen on the dash.
         */
        fun of(meta: SessionMeta, samples: List<Sample>): DriveSummary {
            val env = FloatArray(GStats.BINS)
            if (samples.isEmpty()) {
                return DriveSummary(meta.id, meta.startUtc, meta.demo, 0, env.toList(), 0.0)
            }
            val n = samples.size
            val stride = max(1, (n + MAX_PATH - 1) / MAX_PATH)
            val proj = LocalProjection(samples[0].fix.lat, samples[0].fix.lon)
            val px = ArrayList<Float>()
            val py = ArrayList<Float>()
            var i = 0
            while (i < n) {
                val p = proj.toLocal(samples[i].fix.lat, samples[i].fix.lon)
                px += p.x.toFloat()
                py += p.y.toFloat()
                i += stride
            }
            if ((n - 1) % stride != 0) {
                val p = proj.toLocal(samples[n - 1].fix.lat, samples[n - 1].fix.lon)
                px += p.x.toFloat()
                py += p.y.toFloat()
            }
            fun pathIdx(sample: Int) = (sample / stride).coerceIn(0, px.size - 1)

            var sLat = 0.0
            var sLon = 0.0
            var lastT = Long.MIN_VALUE
            var corner: GSpot? = null
            var brake: GSpot? = null
            var accel: GSpot? = null
            var top: GSpot? = null
            var combined = 0.0
            for ((k, s) in samples.withIndex()) {
                val t = s.fix.elapsedMs
                if (lastT != Long.MIN_VALUE && t <= lastT) continue
                val a = if (lastT == Long.MIN_VALUE || t - lastT > MAX_SMOOTH_GAP_MS) 1.0 else 1.0 - exp(-(t - lastT) / 1000.0 / GStats.SMOOTH_TAU_S)
                lastT = t
                sLat += a * (s.g.lat - sLat)
                sLon += a * (s.g.lon - sLon)
                val v = s.fix.speedMps ?: 0.0
                if (v > (top?.value ?: 0.0)) top = GSpot(v, pathIdx(k), s.fix.utcMs, v)
                val total = hypot(sLat, sLon)
                if (v < GStats.MIN_SPEED_MPS || total > GStats.MAX_PLAUSIBLE_G) continue
                if (total > combined) combined = total
                if (abs(sLat) > (corner?.value ?: 0.0)) corner = GSpot(abs(sLat), pathIdx(k), s.fix.utcMs, v, right = sLat > 0)
                if (-sLon > (brake?.value ?: 0.0)) brake = GSpot(-sLon, pathIdx(k), s.fix.utcMs, v)
                if (sLon > (accel?.value ?: 0.0)) accel = GSpot(sLon, pathIdx(k), s.fix.utcMs, v)
                if (total >= ENVELOPE_MIN_G) {
                    val bin = GStats.binOf(sLat, sLon)
                    if (total > env[bin]) env[bin] = total.toFloat()
                }
            }

            fun sampleAtUtc(utc: Long): Int {
                var lo = 0
                var hi = n - 1
                while (lo < hi) {
                    val mid = (lo + hi) ushr 1
                    if (samples[mid].fix.utcMs < utc) lo = mid + 1 else hi = mid
                }
                return lo
            }
            val perf = meta.perf.map { r ->
                PerfSpot(r.kind, r.timeMs, r.distanceM, r.trapSpeedMps, r.utcMs,
                    pathIdx(sampleAtUtc(r.utcMs - r.timeMs)), pathIdx(sampleAtUtc(r.utcMs)))
            }
            return DriveSummary(
                id = meta.id,
                startUtc = meta.startUtc,
                demo = meta.demo,
                samples = n,
                envelope = env.toList(),
                peakCombined = combined,
                corner = corner,
                brake = brake,
                accel = accel,
                topSpeed = top,
                perf = perf,
                pathX = px,
                pathY = py,
                // Measured live it saw every reading; worked out afterwards it only has the recorded ones.
                held = meta.held.ifEmpty { HeldG.of(samples) },
            )
        }

        private const val MAX_SMOOTH_GAP_MS = 500L
        private const val ENVELOPE_MIN_G = 0.08
    }
}

enum class RecordKind(val title: String) {
    CORNER("HARDEST CORNER"),
    BRAKE("HARDEST BRAKING"),
    ACCEL("HARDEST LAUNCH"),
    TOP_SPEED("TOP SPEED"),
    ZERO_60("BEST 0–60"),
    QUARTER("BEST 1/4 MILE"),
}

/** One record and the drive it came from. Exactly one of [spot] / [run] is set. */
class RecordEntry(val kind: RecordKind, val drive: DriveSummary, val spot: GSpot?, val run: PerfSpot?) {
    val utcMs: Long get() = spot?.utcMs ?: run?.utcMs ?: drive.startUtc
}

/**
 * All-time bests across saved drives. Demo drives only count while there are no real ones, so
 * the page can be tried out while parked without the demo ever beating your real records.
 */
class Records(
    /** The drives counted, oldest first. */
    val drives: List<DriveSummary>,
    val demo: Boolean,
    val entries: Map<RecordKind, RecordEntry>,
    /** The grip shape of every drive combined. */
    val allTime: FloatArray,
    /** The most G ever held for each of [HeldG.SECONDS]. */
    val held: FloatArray = FloatArray(HeldG.SECONDS.size),
) {
    val first: DriveSummary? get() = drives.firstOrNull()
    val latest: DriveSummary? get() = drives.lastOrNull()
    val bestCombined: Double get() = drives.maxOfOrNull { it.peakCombined } ?: 0.0

    companion object {
        val EMPTY = Records(emptyList(), false, emptyMap(), FloatArray(GStats.BINS))

        fun of(all: Collection<DriveSummary>): Records {
            val real = all.filter { !it.demo }
            val use = (if (real.isNotEmpty()) real else all.toList()).sortedBy { it.startUtc }
            if (use.isEmpty()) return EMPTY
            val env = FloatArray(GStats.BINS)
            for (d in use) for (b in 0 until minOf(env.size, d.envelope.size)) if (d.envelope[b] > env[b]) env[b] = d.envelope[b]
            val held = FloatArray(HeldG.SECONDS.size) { i -> use.maxOf { it.held.getOrElse(i) { 0f } } }
            val entries = HashMap<RecordKind, RecordEntry>()
            fun bestSpot(kind: RecordKind, pick: (DriveSummary) -> GSpot?) {
                var best: RecordEntry? = null
                for (d in use) {
                    val s = pick(d) ?: continue
                    if (s.value > 0.01 && (best == null || s.value > best.spot!!.value)) best = RecordEntry(kind, d, s, null)
                }
                best?.let { entries[kind] = it }
            }
            bestSpot(RecordKind.CORNER) { it.corner }
            bestSpot(RecordKind.BRAKE) { it.brake }
            bestSpot(RecordKind.ACCEL) { it.accel }
            bestSpot(RecordKind.TOP_SPEED) { it.topSpeed }
            fun bestRun(kind: RecordKind, perf: PerfKind) {
                var best: RecordEntry? = null
                for (d in use) for (r in d.perf) {
                    if (r.kind != perf) continue
                    if (best == null || r.timeMs < best.run!!.timeMs) best = RecordEntry(kind, d, null, r)
                }
                best?.let { entries[kind] = it }
            }
            bestRun(RecordKind.ZERO_60, PerfKind.ZERO_60)
            bestRun(RecordKind.QUARTER, PerfKind.QUARTER_MILE)
            return Records(use, demo = real.isEmpty(), entries = entries, allTime = env, held = held)
        }
    }
}
