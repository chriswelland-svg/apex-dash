package com.apexdash.core.engine

import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.gforce.GStats
import com.apexdash.core.geo.Vec2
import com.apexdash.core.geo.haversineM
import com.apexdash.core.laps.DeltaTracker
import com.apexdash.core.laps.GateGeom
import com.apexdash.core.laps.Gates
import com.apexdash.core.laps.LapTimer
import com.apexdash.core.laps.ReferenceLap
import com.apexdash.core.laps.TrackTools
import com.apexdash.core.model.Fix
import com.apexdash.core.model.GSource
import com.apexdash.core.model.GVec
import com.apexdash.core.model.GeoPoint
import com.apexdash.core.model.ImuSample
import com.apexdash.core.model.LapSummary
import com.apexdash.core.model.PerfResult
import com.apexdash.core.model.Track
import com.apexdash.core.model.Zone
import com.apexdash.core.perf.PerfTimer
import com.apexdash.core.perf.RollingTimer
import com.apexdash.core.physics.GpsDynamics
import com.apexdash.core.physics.ImuAligner
import com.apexdash.core.physics.ImuCalibration
import com.apexdash.core.physics.ImuState
import com.apexdash.core.physics.ZoneClassifier
import com.apexdash.core.trip.TripComputer
import kotlin.math.min

/**
 * The whole live pipeline, free of Android: fixes and motion samples in, dashboard state out.
 * Single-threaded by design (the app drives it from the main thread).
 */
class TelemetryEngine(
    settings: Settings = Settings(),
    imuCalibration: ImuCalibration? = null,
) {
    data class Settings(
        val rollout: Boolean = false,
        val gateWidthM: Double = Gates.DEFAULT_WIDTH_M,
        val autoSectors: Boolean = true,
        val deltaVsAllTime: Boolean = true,
    )

    private val dynamics = GpsDynamics()
    val imu = ImuAligner(imuCalibration)
    private val zones = ZoneClassifier()
    private val trip = TripComputer()
    private val gstats = GStats()
    private val climb = com.apexdash.core.physics.ClimbTracker()
    private val brakeHeat = com.apexdash.core.physics.BrakeHeat()
    private val perf = PerfTimer(settings.rollout)
    private val rolling = RollingTimer()
    private val delta = DeltaTracker()

    var settings: Settings = settings
        set(value) {
            field = value
            perf.rollout = value.rollout
            chooseReference()
        }

    var track: Track? = null
        private set
    private var timer: LapTimer? = null
    private var sessionBestRef: ReferenceLap? = null
    private var allTimeRef: ReferenceLap? = null

    // Everything recorded this session (normalised fixes: speed/heading filled in).
    private val fixes = ArrayList<Fix>(4096)
    private val fixG = ArrayList<GVec>(4096)
    private val fixZone = ArrayList<Zone>(4096)
    val sessionFixes: List<Fix> get() = fixes
    val sessionPerf = ArrayList<PerfResult>()

    private var frame: LocalProjection? = null
    private val sessionPath = PathBuffer()
    private val lapPath = PathBuffer()
    private var refPath: PathView? = null

    var lastFix: Fix? = null
        private set
    var speedMps = 0.0
        private set
    var headingDeg: Double? = null
        private set
    var g: GVec = GVec.ZERO
        private set
    var gSource = GSource.GPS
        private set
    var zone = Zone.COAST
        private set
    var gpsHz = 0.0
        private set
    var deltaMs: Long? = null
        private set
    var pendingGate: GeoPoint? = null
        private set
    var mapVersion = 0L
        private set

    private var imuG: GVec? = null
    private var lastImuMs = Long.MIN_VALUE / 2
    private var lastMovingHeading: Double? = null
    private val trail = ArrayDeque<Pair<Long, GVec>>()
    private val events = ArrayList<EngineEvent>()

    /** Events since the last call (laps, results, track changes to persist). */
    fun drainEvents(): List<EngineEvent> {
        if (events.isEmpty()) return emptyList()
        val out = events.toList()
        events.clear()
        return out
    }

    val currentG: GVec get() = g
    val laps: List<LapSummary> get() = timer?.laps?.toList() ?: emptyList()
    val bestLapMs: Long? get() = timer?.bestLap()?.timeMs
    fun tripInfo() = trip.info()

    /** Peak G for the whole drive (kept for the log even if the G screen's maxima are reset). */
    fun peakG() = trip.peak

    /** Clears the G screen's maxima, grip shape and corner/braking summaries. */
    fun resetGStats() = gstats.reset()

    /** True during a launch from a stop (its own pop-ups take priority over rolling times). */
    val launchRunning: Boolean get() = perf.phase == PerfTimer.Phase.RUNNING

    // ------------------------------------------------------------------ input

    fun onFix(raw: Fix) {
        val prev = lastFix
        val dtMs = if (prev == null) 0L else raw.elapsedMs - prev.elapsedMs
        if (prev != null && dtMs <= 0) return
        if (dtMs in 1..5000) {
            val hz = 1000.0 / dtMs
            gpsHz = if (gpsHz == 0.0) hz else gpsHz * 0.85 + hz * 0.15
        }

        val gpsG = dynamics.update(raw)
        speedMps = dynamics.speedMps
        headingDeg = dynamics.headingDeg
        if (headingDeg != null && speedMps > 3.0) lastMovingHeading = headingDeg
        val fix = raw.copy(speedMps = speedMps, bearingDeg = headingDeg)
        lastFix = fix

        imu.onGps(gpsG, speedMps, dtMs / 1000.0)
        val imuFresh = imu.state == ImuState.READY && imuG != null && fix.elapsedMs - lastImuMs < 500
        if (!imuFresh) {
            g = gpsG
            gSource = GSource.GPS
            pushTrail(fix.elapsedMs, g)
            gstats.onG(fix.elapsedMs, g, speedMps)
            trip.onG(gstats.smoothed, speedMps)
            brakeHeat.onG(fix.elapsedMs, gstats.smoothed.lon, speedMps)
        }

        val dtS = dtMs / 1000.0
        zones.observe(g, speedMps, dtS)
        zone = zones.classify(g, speedMps)
        trip.onFix(fix, speedMps)
        climb.onFix(fix)
        for (r in perf.onFix(fix, speedMps, gpsHz) + rolling.onFix(fix.elapsedMs, speedMps, fix.utcMs, gpsHz)) {
            sessionPerf += r
            events += EngineEvent.Perf(r)
        }

        val f = frame ?: (timer?.projection ?: LocalProjection(fix.lat, fix.lon)).also { frame = it }
        fixes += fix
        fixG += g
        fixZone += zone
        val p = f.toLocal(fix.lat, fix.lon)
        sessionPath.add(p.x.toFloat(), p.y.toFloat(), zone)

        // A newly activated track re-times every recorded fix, this one included.
        if (!resolvePendingGate(fix)) timer?.let { processLap(it, fix, fixes.size - 1, replay = false) }
        mapVersion++
    }

    fun onImu(sample: ImuSample) {
        val lf = lastFix
        val stationary = lf != null && speedMps < 0.4 && sample.elapsedMs - lf.elapsedMs < 3000
        val gi = imu.onSample(sample, stationary) ?: return
        imuG = gi
        lastImuMs = sample.elapsedMs
        g = gi
        gSource = GSource.IMU
        gstats.onG(sample.elapsedMs, gi, speedMps)
        trip.onG(gstats.smoothed, speedMps)
        brakeHeat.onG(sample.elapsedMs, gstats.smoothed.lon, speedMps)
        pushTrail(sample.elapsedMs, gi)
    }

    val imuCalibration: ImuCalibration? get() = imu.calibration

    private fun pushTrail(t: Long, v: GVec) {
        val last = trail.lastOrNull()
        if (last != null && t - last.first < 40) return
        trail.addLast(t to v)
        while (trail.isNotEmpty() && t - trail.first().first > TRAIL_MS) trail.removeFirst()
    }

    // ------------------------------------------------------------------ laps

    private fun processLap(t: LapTimer, fix: Fix, index: Int, replay: Boolean) {
        val evs = t.onFix(fix, fix.speedMps ?: 0.0)
        for (e in evs) {
            when (e) {
                is LapTimer.Event.LapCompleted -> onLapCompleted(t, e.lap, replay)
                is LapTimer.Event.LapStarted -> {
                    delta.startLap()
                    lapPath.clear()
                    deltaMs = null
                }
                is LapTimer.Event.SectorCompleted -> Unit
            }
        }
        val start = t.lapStartMs ?: return
        val pos = t.projection.toLocal(fix.lat, fix.lon)
        lapPath.add(pos.x.toFloat(), pos.y.toFloat(), fixZone[index])
        deltaMs = delta.update(pos, fix.elapsedMs - start)
    }

    private fun onLapCompleted(t: LapTimer, lap: LapSummary, replay: Boolean) {
        var tr = track ?: return
        val lapEnd = lap.startElapsedMs + lap.timeMs
        val ref = TrackTools.referenceLap(fixes, t.projection, lap.startElapsedMs, lapEnd)
        val isSessionBest = lap.valid && t.bestLap()?.number == lap.number
        if (isSessionBest && ref != null) sessionBestRef = ref

        var changed = false
        if (settings.autoSectors && tr.sectors.isEmpty() && lap.valid && ref != null) {
            val gates = TrackTools.autoSectors(ref, t.projection, 3, settings.gateWidthM)
            if (gates.isNotEmpty()) {
                tr = tr.copy(sectors = gates)
                t.updateTrack(tr, applyToCurrentLap = true)
                changed = true
            }
        }
        val allTimeBest = lap.valid && (tr.bestLapMs == null || lap.timeMs < tr.bestLapMs!!)
        if (allTimeBest) {
            tr = tr.copy(bestLapMs = lap.timeMs)
            changed = true
            if (ref != null) {
                allTimeRef = ref
                events += EngineEvent.NewReferenceLap(tr.id, lapFixesRebased(lap.startElapsedMs, lapEnd))
            }
        }
        if (lap.valid && lap.sectorMs.isNotEmpty()) {
            val merged = lap.sectorMs.mapIndexed { i, s -> tr.bestSectorMs.getOrNull(i)?.let { min(it, s) } ?: s }
            if (merged != tr.bestSectorMs) {
                tr = tr.copy(bestSectorMs = merged)
                changed = true
            }
        }
        if (changed) {
            track = tr
            events += EngineEvent.TrackChanged(tr)
        }
        chooseReference()
        if (!replay) events += EngineEvent.LapCompleted(lap, isSessionBest, allTimeBest)
    }

    private fun lapFixesRebased(start: Long, end: Long): List<Fix> {
        var a = fixes.indexOfLast { it.elapsedMs <= start }.coerceAtLeast(0)
        var b = fixes.indexOfFirst { it.elapsedMs >= end }
        if (b < 0) b = fixes.size - 1
        if (a > b) a = b
        return fixes.subList(a, b + 1).map { it.copy(elapsedMs = it.elapsedMs - start) }
    }

    private fun chooseReference() {
        val candidates = if (settings.deltaVsAllTime) listOfNotNull(allTimeRef, sessionBestRef) else listOfNotNull(sessionBestRef)
        val ref = candidates.minByOrNull { it.totalMs }
        if (ref !== delta.reference) delta.reference = ref
        refPath = ref?.let { r ->
            val n = r.size
            PathView(FloatArray(n) { r.xs[it].toFloat() }, FloatArray(n) { r.ys[it].toFloat() }, ByteArray(n), n)
        }
    }

    // ------------------------------------------------------------------ track setup

    /**
     * Activates [newTrack] (or clears timing with null). All fixes already recorded this session are
     * re-timed against it, so placing the line after driving still produces every lap.
     */
    fun setTrack(newTrack: Track?, allTimeReference: ReferenceLap? = null) {
        track = newTrack
        pendingGate = null
        sessionBestRef = null
        allTimeRef = allTimeReference
        deltaMs = null
        delta.reference = null
        lapPath.clear()
        if (newTrack == null) {
            timer = null
            refPath = null
            fixes.firstOrNull()?.let { reproject(LocalProjection(it.lat, it.lon)) } ?: run { frame = null }
            mapVersion++
            return
        }
        val t = LapTimer(newTrack)
        timer = t
        reproject(t.projection)
        chooseReference()
        for (i in fixes.indices) processLap(t, fixes[i], i, replay = true)
        chooseReference()
        mapVersion++
    }

    /** Places the start/finish line where the car is now. Returns false if waiting for a heading. */
    fun setStartFinishHere(id: String, name: String, nowUtc: Long): Boolean {
        val f = lastFix ?: return false
        val heading = headingDeg?.takeIf { speedMps > 3.0 }
        if (heading == null) {
            // Parked on the line: remember the spot, orient it once the car drives off.
            pendingGate = GeoPoint(f.lat, f.lon)
            pendingId = id
            pendingName = name
            pendingUtc = nowUtc
            return false
        }
        activate(Track(id, name, Gates.create(f.lat, f.lon, heading, settings.gateWidthM), createdUtc = nowUtc))
        return true
    }

    /** Places start/finish at the nearest point of the driven line to [local] (map tap). */
    fun setStartFinishAt(local: Vec2, maxDistM: Double, id: String, name: String, nowUtc: Long): Boolean {
        val f = frame ?: return false
        val v = sessionPath.view()
        val snap = TrackTools.snapToPath(v.xs, v.ys, v.count, local, maxDistM) ?: return false
        val (lat, lon) = f.toLatLon(snap.point)
        activate(Track(id, name, Gates.create(lat, lon, snap.headingDeg, settings.gateWidthM), createdUtc = nowUtc))
        return true
    }

    private var pendingId = ""
    private var pendingName = ""
    private var pendingUtc = 0L

    private fun resolvePendingGate(fix: Fix): Boolean {
        val pg = pendingGate ?: return false
        val heading = headingDeg ?: return false
        if (speedMps < 3.0) return false
        val dist = haversineM(pg.lat, pg.lon, fix.lat, fix.lon)
        if (dist > 150) {
            pendingGate = null // drove away without ever establishing a direction near the line
            return false
        }
        activate(Track(pendingId, pendingName, Gates.create(pg.lat, pg.lon, heading, settings.gateWidthM), createdUtc = pendingUtc))
        return true
    }

    private fun activate(newTrack: Track) {
        setTrack(newTrack)
        events += EngineEvent.TrackChanged(track ?: newTrack)
    }

    fun cancelPendingGate() {
        pendingGate = null
    }

    /** New drive: keeps the track, IMU calibration and settings, drops everything else. */
    fun resetSession() {
        fixes.clear()
        fixG.clear()
        fixZone.clear()
        sessionPerf.clear()
        sessionPath.clear()
        lapPath.clear()
        trail.clear()
        trip.reset()
        climb.reset()
        brakeHeat.reset()
        gstats.reset()
        perf.reset()
        rolling.reset()
        dynamics.reset()
        lastFix = null
        speedMps = 0.0
        headingDeg = null
        g = GVec.ZERO
        deltaMs = null
        sessionBestRef = null
        timer = track?.let { LapTimer(it) }
        frame = timer?.projection
        delta.reference = null
        chooseReference()
        mapVersion++
    }

    // ------------------------------------------------------------------ output

    fun dashState(gps: GpsInfo, recording: Boolean, demo: Boolean = false): DashState {
        val f = lastFix
        return DashState(
            gps = gps.copy(hz = gpsHz, accuracyM = f?.accuracyM, satellites = f?.satellites),
            speedMps = speedMps,
            headingDeg = headingDeg ?: lastMovingHeading,
            altitudeM = f?.altM,
            g = g,
            gSource = gSource,
            gTrail = trail.map { it.second },
            peak = gstats.peak,
            gInfo = gstats.snapshot(),
            trip = trip.info(),
            recording = recording,
            utcMs = f?.utcMs ?: 0L,
            lap = lapInfo(),
            perf = PerfInfo(perf.phase, perf.runStartMs?.toLong(), perf.runDistanceM, sessionPerf.toList()),
            zone = zone,
            imuState = imu.state,
            pendingGate = pendingGate != null,
            demo = demo,
            lat = f?.lat,
            lon = f?.lon,
            climbMps = climb.climbMps,
            gradePct = climb.gradePct,
            brakeHeat = brakeHeat.level.toFloat(),
        )
    }

    private fun lapInfo(): LapInfo? {
        val tr = track ?: return null
        val t = timer ?: return null
        val laps = t.laps.toList()
        val best = t.bestLap()?.timeMs
        val bestSectors = t.bestSectors()
        val current = if (t.sectorsActiveThisLap) t.currentSplits.toList() else emptyList()
        val sessionBestSec = (0 until t.sectorCount).map { i ->
            listOfNotNull(bestSectors.getOrNull(i), current.getOrNull(i)).minOrNull()
        }

        fun status(i: Int, ms: Long): SectorStatus {
            val allTime = tr.bestSectorMs.getOrNull(i)
            val sb = sessionBestSec.getOrNull(i)
            return when {
                allTime == null || ms <= allTime -> SectorStatus.ALL_TIME_BEST
                sb != null && ms <= sb -> SectorStatus.SESSION_BEST
                else -> SectorStatus.SLOWER
            }
        }

        val last = laps.lastOrNull()
        val cells = (0 until t.sectorCount).map { i ->
            val cur = current.getOrNull(i)
            when {
                cur != null -> SectorCell(cur, status(i, cur), live = false)
                t.sectorsActiveThisLap && t.lapStartMs != null && i == current.size -> SectorCell(null, SectorStatus.NONE, live = true)
                else -> {
                    val prev = last?.sectorMs?.getOrNull(i)
                    SectorCell(prev, if (prev != null) status(i, prev) else SectorStatus.NONE, live = false, fromLastLap = true)
                }
            }
        }
        val theoretical = if (sessionBestSec.isNotEmpty() && sessionBestSec.all { it != null }) sessionBestSec.sumOf { it!! } else null
        val refTotal = delta.reference?.totalMs
        val d = deltaMs
        return LapInfo(
            trackName = tr.name,
            lapNumber = t.lapNumber,
            lapStartMs = t.lapStartMs,
            lastLapMs = last?.timeMs,
            lastLapValid = last?.valid ?: true,
            bestLapMs = best,
            allTimeBestMs = tr.bestLapMs,
            deltaMs = d,
            predictedMs = if (d != null && refTotal != null) refTotal + d else null,
            sectors = cells,
            theoreticalBestMs = theoretical,
            laps = laps,
            lastLapDeltaMs = if (last != null && best != null) last.timeMs - best else null,
        )
    }

    fun mapModel(): MapModel {
        val t = timer
        val f = frame
        val inLap = t?.lapStartMs != null
        val gates = if (t != null) {
            val tr = t.track
            (listOf(tr.startFinish) + tr.sectors).map { GateGeom(it, t.projection).let { g -> g.a to g.b } }
        } else emptyList()
        val car = lastFix?.let { lf -> f?.toLocal(lf.lat, lf.lon) }
        return MapModel(
            version = mapVersion,
            path = if (inLap) lapPath.view() else sessionPath.view(),
            history = if (inLap) sessionPath.view() else null,
            reference = refPath,
            gates = gates,
            car = car,
            carHeadingDeg = headingDeg ?: lastMovingHeading,
            trackFrame = t != null,
        )
    }

    private fun reproject(p: LocalProjection) {
        frame = p
        sessionPath.clear()
        for (i in fixes.indices) {
            val v = p.toLocal(fixes[i].lat, fixes[i].lon)
            sessionPath.add(v.x.toFloat(), v.y.toFloat(), fixZone[i])
        }
    }

    companion object {
        const val TRAIL_MS = 2500L
    }
}
