package com.apexdash.core.tyres

import com.apexdash.core.UnitSystem
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Wheel(val short: String, val words: String) {
    FL("FL", "front left"),
    FR("FR", "front right"),
    RL("RL", "rear left"),
    RR("RR", "rear right"),
    ;

    val front: Boolean get() = this == FL || this == FR
    val left: Boolean get() = this == FL || this == RL
    val label: String get() = words.uppercase()
}

/** What's wrong with a tyre, worst first. */
enum class TyreAlert(val word: String) {
    /** Down 3 psi in a few minutes, or the sensor says it's dropping fast. */
    FAST_LEAK("LOSING AIR"),
    LOW("LOW"),
    /** Over the hot limit. */
    HIGH("HIGH"),
    /** Lost more air than the other tyres since it was last pumped up, allowing for the temperature. */
    SLOW_LEAK("SLOW LEAK"),
}

/** A tyre's pressure when it was last cold: after the car had stood for a while. */
@Serializable
data class ColdMark(val kpa: Double, val celsius: Double? = null, val utcMs: Long = 0) {
    /** What it would read at 20 °C, so a cold morning and a hot afternoon compare. */
    val at20: Double get() = TyrePhysics.at20(kpa, celsius)
}

object TyrePhysics {
    const val ATMOSPHERE_KPA = 101.325

    /**
     * The gauge pressure [kpa] at [celsius] brought to 20 °C. The air in a tyre keeps its volume, so its
     * absolute pressure goes with its absolute temperature: about 1 psi for every 5 °C (10 °F).
     */
    fun at20(kpa: Double, celsius: Double?): Double =
        if (celsius == null) kpa else (kpa + ATMOSPHERE_KPA) * 293.15 / (celsius + 273.15) - ATMOSPHERE_KPA
}

/**
 * Which sensor is on which wheel, when to warn, and what Apex remembers about each tyre between drives.
 * Saved with the settings.
 */
@Serializable
data class TyreSetup(
    /** Wheel to sensor id (its Bluetooth address). */
    val sensors: Map<Wheel, String> = emptyMap(),
    /** Warn below this. */
    val lowKpa: Double = DEFAULT_LOW_KPA,
    /** Warn above this: the hot limit. */
    val highKpa: Double = DEFAULT_HIGH_KPA,
    /** Each tyre's latest cold reading. */
    val cold: Map<Wheel, ColdMark> = emptyMap(),
    /** Each tyre's cold reading after it was last pumped up, to spot a slow leak. */
    val filled: Map<Wheel, ColdMark> = emptyMap(),
    /** When the car was last seen moving (wall clock): tyres that have stood long enough are cold. */
    val movedUtc: Long = 0,
) {
    fun wheelOf(id: String): Wheel? = sensors.entries.firstOrNull { it.value == id }?.key

    /** Sensor [id] on [wheel] (taken off any other wheel), or no sensor there with null. What Apex knew about the tyre goes. */
    fun assign(wheel: Wheel, id: String?): TyreSetup {
        val moved = sensors.filter { it.value == id }.keys
        val kept = sensors.filter { it.key != wheel && it.value != id }
        val forget = moved + wheel
        return copy(sensors = if (id == null) kept else kept + (wheel to id), cold = cold - forget, filled = filled - forget)
    }

    fun forgetSensors(): TyreSetup = copy(sensors = emptyMap(), cold = emptyMap(), filled = emptyMap())

    companion object {
        val DEFAULT_LOW_KPA = 28 * KPA_PER_PSI
        val DEFAULT_HIGH_KPA = 40 * KPA_PER_PSI

        /**
         * A warning level one step up or down: a whole psi, or a tenth of a bar. The low level stays
         * between 10 and 60 psi and the hot limit between 20 and 80 psi, and the limit stays 2 psi
         * above the low level.
         */
        fun step(s: TyreSetup, high: Boolean, up: Boolean, units: UnitSystem): TyreSetup {
            val unit = if (units == UnitSystem.IMPERIAL) KPA_PER_PSI else KPA_PER_BAR / 10
            val now = (if (high) s.highKpa else s.lowKpa) / unit
            val next = (if (up) now.roundToInt() + 1 else now.roundToInt() - 1) * unit
            return if (high) {
                s.copy(highKpa = next.coerceIn(maxOf(20 * KPA_PER_PSI, s.lowKpa + 2 * KPA_PER_PSI), 80 * KPA_PER_PSI))
            } else {
                s.copy(lowKpa = next.coerceIn(10 * KPA_PER_PSI, minOf(60 * KPA_PER_PSI, s.highKpa - 2 * KPA_PER_PSI)))
            }
        }
    }
}

/** One tyre as the widgets show it. Times are elapsed realtime. */
data class TyreInfo(
    val wheel: Wheel,
    val kpa: Double,
    val celsius: Double?,
    val heardAtMs: Long,
    /** This drive's cold pressure, if Apex saw the tyre cold in the last day. */
    val coldKpa: Double? = null,
    val coldCelsius: Double? = null,
    val batteryPct: Int? = null,
    val batteryVolts: Double? = null,
    val batteryLow: Boolean = false,
    val alert: TyreAlert? = null,
    /** How much more it has lost than the other tyres since it was last pumped up (kPa, at 20 °C). */
    val slowLeakKpa: Double? = null,
    val tag: String = "",
    val number: Int? = null,
) {
    /** How far the pressure has risen since the tyre was cold. */
    val gainKpa: Double? get() = coldKpa?.let { kpa - it }
    val riseC: Double? get() = if (celsius != null && coldCelsius != null) celsius - coldCelsius else null
}

/** A sensor Apex can hear that isn't on a wheel yet. */
data class SensorSeen(val id: String, val tag: String, val format: TpmsFormat, val kpa: Double, val celsius: Double?, val number: Int?, val heardAtMs: Long)

/** Whether Apex is listening for tyre sensors, and if not, why not. */
enum class TyreScan(val words: String) {
    /** No page has a tyre widget, so Apex isn't listening. */
    OFF("NOT LISTENING"),
    LISTENING("LISTENING"),
    /** The head unit doesn't let apps use its Bluetooth for this. */
    NO_BLUETOOTH("NO BLUETOOTH"),
    BLUETOOTH_OFF("BLUETOOTH OFF"),
    NO_PERMISSION("NEEDS PERMISSION"),
    /** Android refused to start listening. */
    FAILED("COULDN'T LISTEN"),
}

/** Front against rear and left against right, from the average of each pair (positive: front or left higher). */
data class TyreBalance(val frontOverRearKpa: Double?, val leftOverRightKpa: Double?)

/** Everything the tyre widgets draw. */
data class TyresState(
    val wheels: Map<Wheel, TyreInfo> = emptyMap(),
    /** Wheels with a sensor, heard yet or not. */
    val assigned: Set<Wheel> = emptySet(),
    val scan: TyreScan = TyreScan.OFF,
    val lowKpa: Double = TyreSetup.DEFAULT_LOW_KPA,
    val highKpa: Double = TyreSetup.DEFAULT_HIGH_KPA,
    /** The wheel Setup is waiting to find a sensor for. */
    val finding: Wheel? = null,
    /** Sensors heard that aren't on a wheel. */
    val others: List<SensorSeen> = emptyList(),
    val demo: Boolean = false,
) {
    /** The tyre with the lowest pressure. */
    fun lowest(): TyreInfo? = wheels.values.minByOrNull { it.kpa }

    /** The worst problem on the car, and which tyre has it. */
    fun worst(): TyreInfo? = wheels.values.filter { it.alert != null }.minWithOrNull(compareBy({ it.alert!!.ordinal }, { it.wheel.ordinal }))

    fun balance(): TyreBalance? {
        fun avg(of: (Wheel) -> Boolean) = wheels.values.filter { of(it.wheel) }.map { it.kpa }.takeIf { it.isNotEmpty() }?.average()
        val f = avg { it.front }
        val r = avg { !it.front }
        val l = avg { it.left }
        val rt = avg { !it.left }
        val fr = if (f != null && r != null) f - r else null
        val lr = if (l != null && rt != null) l - rt else null
        return if (fr == null && lr == null) null else TyreBalance(fr, lr)
    }
}

sealed interface TyreEvent {
    data class Alert(val wheel: Wheel, val alert: TyreAlert, val kpa: Double) : TyreEvent

    /** Setup found the sensor on [wheel]. */
    data class Found(val wheel: Wheel, val tag: String) : TyreEvent

    /** Setup gave up waiting for a sensor on [wheel]. */
    data class NotFound(val wheel: Wheel) : TyreEvent
}

/**
 * Turns sensor broadcasts into tyres: which wheel each is on, its cold pressure, and what's wrong with
 * it. Plain Kotlin with the clock passed in, so it can be tested. [elapsedMs] is elapsed realtime and
 * [utcMs] the wall clock, which is what's saved between drives.
 *
 * Cold: a tyre is cold once the car has stood for [COLD_REST_MS]. While it stands, each reading is its
 * cold pressure; once it moves off, the first reading of the first few minutes still counts (sensors
 * only speak when their pressure changes), and none after that.
 */
class TyreMonitor(setup: TyreSetup = TyreSetup()) {
    var setup: TyreSetup = setup
        private set
    private var changed = false

    private class Heard(var reading: TpmsReading, var atMs: Long) {
        /** (elapsed ms, kPa) over the last [FAST_WINDOW_MS], for a fast leak. */
        val recent = ArrayDeque<Pair<Long, Double>>()
    }

    private val heard = LinkedHashMap<String, Heard>()

    private class Finding(val wheel: Wheel, val sinceMs: Long, val before: MutableMap<String, Double>)

    private var finding: Finding? = null

    private var lastMovedUtc = setup.movedUtc
    private var movingSinceUtc: Long? = null
    private var restBeforeMs = 0L
    private var lastMoveSave = Long.MIN_VALUE / 2

    private val raised = HashSet<Pair<Wheel, TyreAlert>>()
    private val quietUntil = HashMap<Wheel, Long>()
    private val events = ArrayList<TyreEvent>()

    /** The settings changed (Setup assigned a sensor or moved a warning level): take them. */
    fun adopt(s: TyreSetup) {
        lastMovedUtc = maxOf(lastMovedUtc, s.movedUtc)
        setup = s
    }

    /** What this monitor changed and the settings should save, once. */
    fun takeChange(): TyreSetup? = if (changed) setup.also { changed = false } else null

    private fun save(s: TyreSetup) {
        if (s == setup) return
        setup = s
        changed = true
    }

    fun drainEvents(): List<TyreEvent> = events.toList().also { events.clear() }

    /** Whether the car is moving, from GPS. */
    fun onMotion(moving: Boolean, utcMs: Long) {
        if (moving) {
            if (movingSinceUtc == null) {
                movingSinceUtc = utcMs
                restBeforeMs = if (lastMovedUtc == 0L) Long.MAX_VALUE else utcMs - lastMovedUtc
            }
            lastMovedUtc = utcMs
            // Saved now and then while moving: switching the car off can stop Apex without warning.
            if (utcMs - lastMoveSave >= MOVE_SAVE_MS) {
                lastMoveSave = utcMs
                save(setup.copy(movedUtc = utcMs))
            }
        } else if (movingSinceUtc != null) {
            movingSinceUtc = null
            lastMovedUtc = utcMs
            lastMoveSave = utcMs
            save(setup.copy(movedUtc = utcMs))
        }
    }

    private fun coldNow(wheel: Wheel, utcMs: Long): Boolean {
        // Never seen moving: it's been standing as far as Apex knows.
        val since = movingSinceUtc ?: return lastMovedUtc == 0L || utcMs - lastMovedUtc >= COLD_REST_MS
        if (restBeforeMs < COLD_REST_MS || utcMs - since > COLD_GRACE_MS) return false
        val mark = setup.cold[wheel]
        return mark == null || mark.utcMs < since
    }

    fun onReading(r: TpmsReading, elapsedMs: Long, utcMs: Long) {
        val h = heard.getOrPut(r.id) { Heard(r, elapsedMs) }
        h.reading = r
        h.atMs = elapsedMs
        h.recent.addLast(elapsedMs to r.kpa)
        while (h.recent.isNotEmpty() && elapsedMs - h.recent.first().first > FAST_WINDOW_MS) h.recent.removeFirst()

        finding?.let { f -> checkFinding(f, r, h, elapsedMs) }

        val wheel = setup.wheelOf(r.id) ?: return
        if (r.kpa > LOOSE_KPA && coldNow(wheel, utcMs) && !sameAsMark(wheel, r, utcMs)) {
            val mark = ColdMark(r.kpa, r.celsius, utcMs)
            var next = setup.copy(cold = setup.cold + (wheel to mark))
            val filled = setup.filled[wheel]
            if (filled == null || mark.at20 >= filled.at20 + REFILL_KPA) next = next.copy(filled = next.filled + (wheel to mark))
            save(next)
        }
        checkAlerts(wheel, h, elapsedMs)
    }

    /** Parked, the same reading again a little later: nothing new to save. */
    private fun sameAsMark(wheel: Wheel, r: TpmsReading, utcMs: Long): Boolean {
        val mark = setup.cold[wheel] ?: return false
        return movingSinceUtc == null && utcMs - mark.utcMs in 0 until REMARK_MS && abs(r.kpa - mark.kpa) < 0.5 &&
            abs((r.celsius ?: 0.0) - (mark.celsius ?: 0.0)) < 0.5
    }

    private fun checkFinding(f: Finding, r: TpmsReading, h: Heard, elapsedMs: Long) {
        val on = setup.wheelOf(r.id)
        if (on != null && on != f.wheel) return
        val before = f.before[r.id]
        val moved = if (before == null) {
            f.before[r.id] = r.kpa
            r.kpa < LOOSE_KPA // a sensor that's just been unscrewed
        } else {
            abs(r.kpa - before) >= FIND_CHANGE_KPA
        }
        if (!moved) return
        finding = null
        save(setup.assign(f.wheel, r.id))
        h.recent.clear()
        quietUntil[f.wheel] = elapsedMs + QUIET_AFTER_FIND_MS
        events += TyreEvent.Found(f.wheel, r.tag)
    }

    /** Setup's FIND for [wheel], or null to stop looking. */
    fun find(wheel: Wheel?, elapsedMs: Long) {
        finding = wheel?.let { w -> Finding(w, elapsedMs, heard.mapValuesTo(HashMap()) { it.value.reading.kpa }) }
    }

    /** Once a second or so: gives up a search that has heard nothing. */
    fun tick(elapsedMs: Long) {
        val f = finding ?: return
        if (elapsedMs - f.sinceMs > FIND_TIMEOUT_MS) {
            finding = null
            events += TyreEvent.NotFound(f.wheel)
        }
    }

    private fun alertOf(wheel: Wheel, h: Heard): TyreAlert? {
        val kpa = h.reading.kpa
        val peak = h.recent.maxOfOrNull { it.second } ?: kpa
        return when {
            h.reading.alarm || peak - kpa >= FAST_DROP_KPA -> TyreAlert.FAST_LEAK
            kpa < setup.lowKpa -> TyreAlert.LOW
            kpa > setup.highKpa -> TyreAlert.HIGH
            slowLeak(wheel) != null -> TyreAlert.SLOW_LEAK
            else -> null
        }
    }

    private fun checkAlerts(wheel: Wheel, h: Heard, elapsedMs: Long) {
        val kpa = h.reading.kpa
        val alert = alertOf(wheel, h)
        // Clears once it's well clear, so a reading either side of a level doesn't warn over and over.
        raised.removeAll { (w, a) ->
            w == wheel && a != alert && when (a) {
                TyreAlert.LOW -> kpa >= setup.lowKpa + CLEAR_KPA
                TyreAlert.HIGH -> kpa <= setup.highKpa - CLEAR_KPA
                else -> true
            }
        }
        if (alert == null || finding != null || elapsedMs < (quietUntil[wheel] ?: 0L)) return
        // Parked, a sensor reading nothing is most likely off its valve while the tyre's being pumped
        // up: Apex says so once you drive off, if it's still true. A slow leak can be said any time.
        if (alert != TyreAlert.SLOW_LEAK && movingSinceUtc == null) return
        if (raised.add(wheel to alert)) events += TyreEvent.Alert(wheel, alert, kpa)
    }

    /** How much more [wheel] has lost than the others since each was pumped up, if that's a slow leak. */
    private fun slowLeak(wheel: Wheel): Double? {
        fun loss(w: Wheel): Double? {
            val f = setup.filled[w] ?: return null
            val c = setup.cold[w] ?: return null
            return f.at20 - c.at20
        }
        val mine = loss(wheel) ?: return null
        val others = Wheel.entries.filter { it != wheel }.mapNotNull { loss(it) }.sorted()
        if (others.size < 2) return null
        val median = if (others.size % 2 == 1) others[others.size / 2] else (others[others.size / 2 - 1] + others[others.size / 2]) / 2
        return (mine - median).takeIf { it >= SLOW_LEAK_KPA }
    }

    fun state(elapsedMs: Long, utcMs: Long, scan: TyreScan = TyreScan.LISTENING, demo: Boolean = false): TyresState {
        val wheels = LinkedHashMap<Wheel, TyreInfo>()
        for (wheel in Wheel.entries) {
            val id = setup.sensors[wheel] ?: continue
            val h = heard[id] ?: continue
            val r = h.reading
            val cold = setup.cold[wheel]?.takeIf { utcMs - it.utcMs in 0..COLD_KEEP_MS }
            wheels[wheel] = TyreInfo(
                wheel = wheel, kpa = r.kpa, celsius = r.celsius, heardAtMs = h.atMs,
                coldKpa = cold?.kpa, coldCelsius = cold?.celsius,
                batteryPct = r.batteryPct, batteryVolts = r.batteryVolts, batteryLow = r.batteryLow,
                alert = alertOf(wheel, h), slowLeakKpa = slowLeak(wheel), tag = r.tag, number = r.number,
            )
        }
        val others = heard.values.filter { setup.wheelOf(it.reading.id) == null }
            .sortedByDescending { it.atMs }
            .map { SensorSeen(it.reading.id, it.reading.tag, it.reading.format, it.reading.kpa, it.reading.celsius, it.reading.number, it.atMs) }
        return TyresState(wheels, setup.sensors.keys, scan, setup.lowKpa, setup.highKpa, finding?.wheel, others, demo)
    }

    companion object {
        /** Standing this long makes a tyre cold (it takes two or three hours to cool right down). */
        const val COLD_REST_MS = 45 * 60_000L

        /** After moving off, the first reading this soon is still cold. */
        const val COLD_GRACE_MS = 5 * 60_000L

        /** A cold pressure older than this isn't this drive's. */
        const val COLD_KEEP_MS = 24 * 3_600_000L

        const val MOVE_SAVE_MS = 2 * 60_000L

        /** Parked, an unchanged reading is only saved again after this long. */
        const val REMARK_MS = 10 * 60_000L

        /** Under this (about 3 psi) the sensor is off its valve, or the tyre is flat. */
        const val LOOSE_KPA = 20.0

        /** A pressure change this big while Setup is looking (about 1 psi) is the sensor being found. */
        const val FIND_CHANGE_KPA = 7.0
        /** SYTPMS caps on a parked car can go a few minutes between broadcasts, so FIND waits this long. */
        const val FIND_TIMEOUT_MS = 5 * 60_000L
        const val QUIET_AFTER_FIND_MS = 90_000L

        /** Down this much (about 3 psi) within [FAST_WINDOW_MS] is losing air fast. */
        const val FAST_DROP_KPA = 20.0
        const val FAST_WINDOW_MS = 3 * 60_000L

        /** A warning clears this far (about 0.7 psi) back the right side of its level. */
        const val CLEAR_KPA = 5.0

        /** Up this much (about 1 psi, at 20 °C) since the last cold reading: it's been pumped up. */
        const val REFILL_KPA = 7.0

        /** This much more lost than the others (about 1.5 psi, at 20 °C) is a slow leak. */
        const val SLOW_LEAK_KPA = 10.0
    }
}
