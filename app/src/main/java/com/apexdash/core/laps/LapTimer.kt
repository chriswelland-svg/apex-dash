package com.apexdash.core.laps

import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.geo.Vec2
import com.apexdash.core.model.Fix
import com.apexdash.core.model.LapSummary
import com.apexdash.core.model.Track

/**
 * Gate-crossing lap timer. Feed it every fix; it reports lap and sector completions.
 * Sectors only count on laps that started after the sectors existed, so adding
 * auto-sectors mid-session never produces half-measured splits.
 */
class LapTimer(track: Track) {

    sealed interface Event {
        data class LapStarted(val atMs: Long, val number: Int) : Event
        data class LapCompleted(val lap: LapSummary) : Event
        data class SectorCompleted(val index: Int, val splitMs: Long) : Event
    }

    var track: Track = track
        private set

    val projection = LocalProjection(track.origin.lat, track.origin.lon)
    private var sf = GateGeom(track.startFinish, projection)
    private var sectorGates = track.sectors.map { GateGeom(it, projection) }

    var lapStartMs: Long? = null
        private set
    /** 1-based number of the lap in progress, 0 before the first crossing (out-lap). */
    var lapNumber = 0
        private set
    val laps = mutableListOf<LapSummary>()
    val currentSplits = mutableListOf<Long>()

    private var sectorsThisLap = false
    private var nextSector = 0
    private var sectorStartMs = 0L
    private var prevPoint: Vec2? = null
    private var prevFix: Fix? = null
    private var prevSpeed = 0.0
    private var lastCrossMs = Long.MIN_VALUE / 2
    private var lapMaxSpeed = 0.0
    private var gapInLap = false

    /**
     * Replace the gate set (e.g. auto-sectors were created). The lap in progress keeps running;
     * with [applyToCurrentLap] the new sectors also time the current lap, which is only correct
     * when it has just started (no sector line crossed yet).
     */
    fun updateTrack(newTrack: Track, applyToCurrentLap: Boolean = false) {
        track = newTrack
        sf = GateGeom(newTrack.startFinish, projection)
        sectorGates = newTrack.sectors.map { GateGeom(it, projection) }
        sectorsThisLap = applyToCurrentLap && lapStartMs != null && sectorGates.isNotEmpty() && currentSplits.isEmpty()
        nextSector = 0
    }

    fun onFix(fix: Fix, speedMps: Double): List<Event> {
        val cur = projection.toLocal(fix.lat, fix.lon)
        val p = prevPoint
        val pf = prevFix
        val pv = prevSpeed
        prevPoint = cur
        prevFix = fix
        prevSpeed = speedMps
        if (p == null || pf == null) return emptyList()
        val dt = fix.elapsedMs - pf.elapsedMs
        if (dt <= 0) return emptyList()
        if (dt > MAX_GAP_MS) gapInLap = true
        if (speedMps > lapMaxSpeed) lapMaxSpeed = speedMps

        val events = ArrayList<Event>(2)

        if (lapStartMs != null && sectorsThisLap && nextSector < sectorGates.size) {
            sectorGates[nextSector].crossing(p, cur, pf, fix, pv, speedMps)?.let { t ->
                val split = t - sectorStartMs
                currentSplits += split
                sectorStartMs = t
                events += Event.SectorCompleted(nextSector, split)
                nextSector++
            }
        }

        sf.crossing(p, cur, pf, fix, pv, speedMps)?.let { t ->
            if (t - lastCrossMs < MIN_LAP_MS) return@let
            lastCrossMs = t
            val start = lapStartMs
            if (start != null) {
                val lapMs = t - start
                val allSectors = sectorsThisLap && nextSector == sectorGates.size && sectorGates.isNotEmpty()
                val splits = if (allSectors) currentSplits + (t - sectorStartMs) else emptyList()
                val missedSector = sectorsThisLap && sectorGates.isNotEmpty() && nextSector < sectorGates.size
                val lap = LapSummary(
                    number = lapNumber,
                    timeMs = lapMs,
                    sectorMs = splits,
                    startElapsedMs = start,
                    maxSpeedMps = lapMaxSpeed,
                    valid = !gapInLap && !missedSector && lapMs < MAX_LAP_MS,
                )
                laps += lap
                events += Event.LapCompleted(lap)
                if (splits.isNotEmpty()) events += Event.SectorCompleted(sectorGates.size, splits.last())
            }
            lapStartMs = t
            lapNumber++
            sectorsThisLap = sectorGates.isNotEmpty()
            nextSector = 0
            sectorStartMs = t
            currentSplits.clear()
            gapInLap = false
            lapMaxSpeed = speedMps
            events += Event.LapStarted(t, lapNumber)
        }
        return events
    }

    val sectorCount: Int get() = if (sectorGates.isEmpty()) 0 else sectorGates.size + 1
    val sectorsActiveThisLap: Boolean get() = sectorsThisLap
    val nextSectorIndex: Int get() = nextSector

    fun bestLap(): LapSummary? = laps.filter { it.valid }.minByOrNull { it.timeMs }

    /** Best time for each sector this session (only from laps with full splits). */
    fun bestSectors(): List<Long?> {
        val n = sectorCount
        if (n == 0) return emptyList()
        return (0 until n).map { i -> laps.mapNotNull { it.sectorMs.getOrNull(i) }.minOrNull() }
    }

    companion object {
        const val MIN_LAP_MS = 15_000L
        const val MAX_LAP_MS = 30 * 60_000L
        const val MAX_GAP_MS = 5_000L
    }
}
