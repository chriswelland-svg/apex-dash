package com.apexdash.core.voice

import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.f
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.PerfResult
import com.apexdash.core.road.Bend
import com.apexdash.core.road.BendShape
import com.apexdash.core.tyres.KPA_PER_BAR
import com.apexdash.core.tyres.KPA_PER_PSI
import com.apexdash.core.tyres.TyreAlert
import com.apexdash.core.tyres.Wheel
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What Apex says out loud. Written for text-to-speech: tenths rather than hundredths for lap
 * times, words for units, and no symbols an engine might read literally ("1:23.4" can come out
 * as "one colon twenty three").
 */
object Callouts {

    /** Said as the GPS locks on: "Hello, Chris." Just "Hello." with no name. */
    fun greeting(name: String): String = name.trim().let { if (it.isEmpty()) "Hello." else "Hello, $it." }

    fun lap(number: Int, timeMs: Long, valid: Boolean, allTimeBest: Boolean, sessionBest: Boolean, deltaMs: Long?): String {
        if (!valid) return "Lap $number, not timed."
        val tail = when {
            allTimeBest -> " New best."
            sessionBest -> " Session best."
            deltaMs != null -> " ${signed(deltaMs)}."
            else -> ""
        }
        return "Lap $number. ${lapTime(timeMs)}.$tail"
    }

    fun perf(r: PerfResult, best: Boolean, units: UnitSystem): String {
        val secs = "${seconds(r.timeMs)} seconds"
        val trap = r.trapSpeedMps?.let { " at ${Fmt.speed(it, units)} ${speedWords(units)}" } ?: ""
        val text = when (r.kind) {
            PerfKind.ZERO_30 -> "0 to 30, $secs"
            PerfKind.ZERO_60 -> "0 to 60, $secs"
            PerfKind.ZERO_100KMH -> "0 to 100, $secs"
            PerfKind.EIGHTH_MILE -> "Eighth mile, $secs$trap"
            PerfKind.QUARTER_MILE -> "Quarter mile, $secs$trap"
            PerfKind.SIXTY_ZERO -> "60 to 0 in ${Fmt.shortDistance(r.distanceM, units)} ${if (units == UnitSystem.IMPERIAL) "feet" else "metres"}"
            else -> "${r.kind.label.replace("–", " to ")}, $secs"
        }
        return text + if (best) ". Best." else "."
    }

    /**
     * The next bend, as a rally co-driver would read it: "Left 4. Tightens." or "Hairpin right", and
     * "into left 3" when another follows straight on. Never a speed: that's the driver's job.
     */
    fun bends(told: List<Bend>): String = told.mapIndexed { i, b ->
        val side = if (b.right) "right" else "left"
        val call = when {
            b.hairpin -> "hairpin $side"
            b.square -> "square $side"
            else -> "$side ${b.grade}"
        }
        val start = if (i == 0) call.replaceFirstChar { it.uppercase() } else "Into $call"
        val more = when {
            b.shape == BendShape.TIGHTENS -> ", tightens"
            b.long -> ", long"
            else -> ""
        }
        "$start$more."
    }.joinToString(" ")

    fun speedAlarm(limitMps: Double, units: UnitSystem): String = "Over ${Fmt.speed(limitMps, units)}."

    /** "Front left tyre losing air.", "Rear right tyre low, 24 psi." or "... 1.7 bar." */
    fun tyre(wheel: Wheel, alert: TyreAlert, kpa: Double, units: UnitSystem): String {
        val tyre = wheel.words.replaceFirstChar { it.uppercase() } + " tyre"
        val pressure = if (units == UnitSystem.IMPERIAL) "${(kpa / KPA_PER_PSI).roundToInt()} psi" else "%.1f bar".f(kpa / KPA_PER_BAR)
        return when (alert) {
            TyreAlert.FAST_LEAK -> "$tyre losing air."
            TyreAlert.LOW -> "$tyre low, $pressure."
            TyreAlert.HIGH -> "$tyre high, $pressure."
            TyreAlert.SLOW_LEAK -> "$tyre has a slow leak."
        }
    }

    /** "You've been driving 2 hours. Time for a break." or "... 2 and a half hours". */
    fun breakDue(drivenMs: Long): String {
        val halves = (drivenMs / 1_800_000.0).toInt().coerceAtLeast(1)
        val hours = when {
            halves == 1 -> "half an hour"
            halves % 2 == 0 -> if (halves == 2) "an hour" else "${halves / 2} hours"
            halves == 3 -> "an hour and a half"
            else -> "${halves / 2} and a half hours"
        }
        return "You've been driving $hours. Time for a break."
    }

    /** "1 23.4" for 1:23.43 (read as "one twenty-three point four"), "58.2" under a minute. */
    fun lapTime(ms: Long): String {
        val tenths = (ms.coerceAtLeast(0) + 50) / 100
        val m = tenths / 600
        val s = (tenths % 600) / 10
        val t = tenths % 10
        return if (m > 0) "%d %02d.%d".f(m, s, t) else "%d.%d".f(s, t)
    }

    /** "Plus 0.42" / "Minus 0.42". */
    fun signed(ms: Long): String {
        val h = (abs(ms) + 5) / 10
        return "%s %d.%02d".f(if (ms < 0 && h > 0) "Minus" else "Plus", h / 100, h % 100)
    }

    fun seconds(ms: Long): String = "%.2f".f(ms / 1000.0)

    private fun speedWords(units: UnitSystem) = if (units == UnitSystem.IMPERIAL) "miles per hour" else "kilometres per hour"
}
