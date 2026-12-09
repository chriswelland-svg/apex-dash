package com.apexdash.core.engine

import com.apexdash.core.geo.Vec2
import com.apexdash.core.gforce.CornerTrace
import com.apexdash.core.gforce.GInfo
import com.apexdash.core.gforce.HeldInfo
import com.apexdash.core.model.Fix
import com.apexdash.core.model.GSource
import com.apexdash.core.model.GVec
import com.apexdash.core.model.LapSummary
import com.apexdash.core.model.PerfResult
import com.apexdash.core.model.Track
import com.apexdash.core.model.Zone
import com.apexdash.core.perf.PerfTimer
import com.apexdash.core.perf.TimeSlip
import com.apexdash.core.physics.CoolInfo
import com.apexdash.core.physics.CupInfo
import com.apexdash.core.physics.ImuState
import com.apexdash.core.physics.TiltInfo
import com.apexdash.core.road.Bend
import com.apexdash.core.road.RoadInfo
import com.apexdash.core.trip.PeakG
import com.apexdash.core.trip.TripInfo

enum class GpsStatus { NO_PERMISSION, DISABLED, SEARCHING, FIX }

data class GpsInfo(
    val status: GpsStatus = GpsStatus.SEARCHING,
    val hz: Double = 0.0,
    val accuracyM: Double? = null,
    val satellites: Int? = null,
    val source: String = "BUILT-IN",
)

enum class SectorStatus { NONE, SLOWER, SESSION_BEST, ALL_TIME_BEST }

data class SectorCell(
    val timeMs: Long?,
    val status: SectorStatus,
    val live: Boolean,
    val fromLastLap: Boolean = false,
)

data class LapInfo(
    val trackName: String,
    val lapNumber: Int,
    val lapStartMs: Long?,
    val lastLapMs: Long?,
    val lastLapValid: Boolean,
    val bestLapMs: Long?,
    val allTimeBestMs: Long?,
    val deltaMs: Long?,
    val predictedMs: Long?,
    val sectors: List<SectorCell>,
    val theoreticalBestMs: Long?,
    val laps: List<LapSummary>,
    val lastLapDeltaMs: Long?,
)

data class PerfInfo(
    val phase: PerfTimer.Phase = PerfTimer.Phase.IDLE,
    val runStartMs: Long? = null,
    val runDistanceM: Double = 0.0,
    val results: List<PerfResult> = emptyList(),
    /** The drag-strip slip for this run as it fills in, or this drive's last one. */
    val slip: TimeSlip? = null,
    /** When the starting lights go green, if they've been run. */
    val greenAtMs: Long? = null,
)

/** Everything the dashboard shows, as one immutable snapshot. */
data class DashState(
    val gps: GpsInfo = GpsInfo(),
    val speedMps: Double = 0.0,
    val headingDeg: Double? = null,
    val altitudeM: Double? = null,
    val g: GVec = GVec.ZERO,
    val gSource: GSource = GSource.GPS,
    val gTrail: List<GVec> = emptyList(),
    /** Maxima shown on screen (the G screen can reset these; the log keeps the whole drive's peak). */
    val peak: PeakG = PeakG(),
    val gInfo: GInfo = GInfo.EMPTY,
    val trip: TripInfo = TripInfo(),
    val recording: Boolean = false,
    val utcMs: Long = 0,
    val lap: LapInfo? = null,
    val perf: PerfInfo = PerfInfo(),
    val zone: Zone = Zone.COAST,
    val imuState: ImuState = ImuState.NONE,
    val pendingGate: Boolean = false,
    val demo: Boolean = false,
    /** Where the car is (for sunrise and sunset), or null before the first fix. */
    val lat: Double? = null,
    val lon: Double? = null,
    /** Climb rate (m/s, up positive) and road gradient (%) from smoothed GPS altitude. */
    val climbMps: Double? = null,
    val gradePct: Double? = null,
    /** How hot the brakes look, 0 to 1 (an estimate for show, see BrakeHeat). */
    val brakeHeat: Float = 0f,
    /** The most G kept up, by how long. */
    val held: HeldInfo = HeldInfo.EMPTY,
    /** The G's path through this corner, or the last one. */
    val corner: CornerTrace? = null,
    val cup: CupInfo = CupInfo(),
    /** How the car is sitting, or null if there's no telling. */
    val tilt: TiltInfo? = null,
    val cool: CoolInfo = CoolInfo(),
    /** The road ahead, as the co-driver remembers it; null while no page shows it. */
    val road: RoadInfo? = null,
    /** When this spell of driving began (since the last proper break), on the engine's clock. */
    val drivingSinceMs: Long? = null,
)

/** Read-only view of a growing path. Arrays are append-only, so a view never changes under a reader. */
class PathView(val xs: FloatArray, val ys: FloatArray, val zones: ByteArray, val count: Int) {
    companion object {
        val EMPTY = PathView(FloatArray(0), FloatArray(0), ByteArray(0), 0)
    }
}

class PathBuffer(initialCapacity: Int = 1024) {
    private var xs = FloatArray(initialCapacity)
    private var ys = FloatArray(initialCapacity)
    private var zones = ByteArray(initialCapacity)
    var count = 0
        private set

    fun add(x: Float, y: Float, zone: Zone) {
        if (count == xs.size) {
            val n = xs.size * 2
            xs = xs.copyOf(n)
            ys = ys.copyOf(n)
            zones = zones.copyOf(n)
        }
        xs[count] = x
        ys[count] = y
        zones[count] = zone.code.toByte()
        count++
    }

    /** Starts a fresh buffer so views handed out earlier stay intact. */
    fun clear() {
        val n = xs.size.coerceAtMost(4096)
        xs = FloatArray(n)
        ys = FloatArray(n)
        zones = ByteArray(n)
        count = 0
    }

    fun view() = PathView(xs, ys, zones, count)
}

/** What the track map draws. Coordinates are metres in the session's (or track's) local frame. */
class MapModel(
    val version: Long,
    val path: PathView,
    val history: PathView?,
    val reference: PathView?,
    val gates: List<Pair<Vec2, Vec2>>,
    val car: Vec2?,
    val carHeadingDeg: Double?,
    val trackFrame: Boolean,
) {
    companion object {
        val EMPTY = MapModel(0, PathView.EMPTY, null, null, emptyList(), null, null, false)
    }
}

sealed interface EngineEvent {
    data class LapCompleted(val lap: LapSummary, val sessionBest: Boolean, val allTimeBest: Boolean) : EngineEvent
    data class TrackChanged(val track: Track) : EngineEvent
    /** A new all-time best lap: [fixes] are rebased so the start line is t = 0. */
    data class NewReferenceLap(val trackId: String, val fixes: List<Fix>) : EngineEvent
    data class Perf(val result: PerfResult) : EngineEvent
    /** A drag-strip run is over. */
    data class Slip(val slip: TimeSlip) : EngineEvent
    /** The co-driver's next call: a bend, and any that follows straight on. */
    data class Bends(val told: List<Bend>) : EngineEvent
    /** Went over the speed alarm's limit. */
    data class OverSpeed(val limitMps: Double) : EngineEvent
    data class BreakDue(val drivenMs: Long) : EngineEvent
}
