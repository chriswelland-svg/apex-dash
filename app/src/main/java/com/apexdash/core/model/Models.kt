package com.apexdash.core.model

import kotlinx.serialization.Serializable
import kotlin.math.hypot

/**
 * One GNSS fix, normalised from any source (built-in GPS, demo, or a future Bluetooth receiver).
 * [elapsedMs] is a monotonic clock (Android elapsedRealtime) used for all timing maths;
 * [utcMs] is satellite time, used only for wall-clock display and file names.
 */
data class Fix(
    val elapsedMs: Long,
    val utcMs: Long,
    val lat: Double,
    val lon: Double,
    val altM: Double? = null,
    val speedMps: Double? = null,
    val bearingDeg: Double? = null,
    val accuracyM: Double? = null,
    val satellites: Int? = null,
)

/** Raw accelerometer reading in device axes (m/s², gravity included). */
data class ImuSample(val elapsedMs: Long, val ax: Double, val ay: Double, val az: Double)

/**
 * Acceleration of the car in g. [lon] > 0 = speeding up, < 0 = braking.
 * [lat] > 0 = accelerating to the right (a right-hand turn).
 */
data class GVec(val lon: Double, val lat: Double) {
    val total: Double get() = hypot(lon, lat)

    companion object {
        val ZERO = GVec(0.0, 0.0)
    }
}

enum class Zone(val code: Int) {
    COAST(0), BRAKE(1), THROTTLE(2), CORNER(3);

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun of(code: Int): Zone = byCode[code] ?: COAST
    }
}

enum class GSource { GPS, IMU }

@Serializable
data class GeoPoint(val lat: Double, val lon: Double)

/** A timing line across the track. [headingDeg] is the direction of travel that counts as a crossing. */
@Serializable
data class Gate(val a: GeoPoint, val b: GeoPoint, val headingDeg: Double) {
    val center: GeoPoint get() = GeoPoint((a.lat + b.lat) / 2, (a.lon + b.lon) / 2)
}

@Serializable
data class Track(
    val id: String,
    val name: String,
    val startFinish: Gate,
    val sectors: List<Gate> = emptyList(),
    val bestLapMs: Long? = null,
    val bestSectorMs: List<Long> = emptyList(),
    val createdUtc: Long = 0,
    val demo: Boolean = false,
) {
    val origin: GeoPoint get() = startFinish.center
}

@Serializable
data class LapSummary(
    val number: Int,
    val timeMs: Long,
    val sectorMs: List<Long> = emptyList(),
    /** Lap start on the monotonic clock. */
    val startElapsedMs: Long,
    val maxSpeedMps: Double = 0.0,
    val valid: Boolean = true,
)

@Serializable
enum class PerfKind(val label: String, val rolling: Boolean = false) {
    ZERO_30("0–30"),
    ZERO_60("0–60"),
    ZERO_100KMH("0–100 KM/H"),
    EIGHTH_MILE("1/8 MILE"),
    QUARTER_MILE("1/4 MILE"),
    SIXTY_ZERO("60–0"),
    /** Rolling (in-gear) pulls between two speeds, mph. */
    ROLL_30_70("30–70", rolling = true),
    ROLL_40_60("40–60", rolling = true),
    ROLL_50_70("50–70", rolling = true),
    ROLL_60_100("60–100", rolling = true),
}

@Serializable
data class PerfResult(
    val kind: PerfKind,
    val timeMs: Long,
    val distanceM: Double,
    val trapSpeedMps: Double? = null,
    val utcMs: Long,
    val gpsHz: Double,
)

@Serializable
data class SessionMeta(
    val id: String,
    val startUtc: Long,
    val endUtc: Long,
    val distanceM: Double = 0.0,
    val movingMs: Long = 0,
    val durationMs: Long = 0,
    val maxSpeedMps: Double = 0.0,
    val peakG: Double = 0.0,
    val trackId: String? = null,
    val trackName: String? = null,
    val laps: List<LapSummary> = emptyList(),
    val bestLapMs: Long? = null,
    val perf: List<PerfResult> = emptyList(),
    val samples: Int = 0,
    val gpsHz: Double = 0.0,
    val demo: Boolean = false,
    val inProgress: Boolean = false,
    /** File name of an attached Accessport datalog, if one was imported. */
    val apLog: String? = null,
    /** The most G held for each of HeldG.SECONDS, measured live; empty for drives from before 1.9. */
    val held: List<Float> = emptyList(),
)
