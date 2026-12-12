package com.apexdash.core

import com.apexdash.core.tyres.KPA_PER_BAR
import com.apexdash.core.tyres.KPA_PER_PSI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

const val STANDARD_G = 9.80665
const val MPS_TO_MPH = 2.2369362920544
const val MPS_TO_KMH = 3.6
const val M_TO_FT = 3.280839895
const val M_PER_MILE = 1609.344
const val MPH_TO_MPS = 1.0 / MPS_TO_MPH

enum class UnitSystem { IMPERIAL, METRIC }

/** Locale-independent formatting (head units are sometimes set to locales that use decimal commas). */
internal fun String.f(vararg args: Any): String = String.format(java.util.Locale.US, this, *args)

/** All user-facing number formatting lives here so every screen reads the same way. */
object Fmt {
    private const val MINUS = "−" // true minus sign: same width as "+" in tabular figures

    fun speed(mps: Double, units: UnitSystem): Int {
        val v = if (units == UnitSystem.IMPERIAL) mps * MPS_TO_MPH else mps * MPS_TO_KMH
        return v.coerceAtLeast(0.0).roundToInt()
    }

    fun speedUnit(units: UnitSystem) = if (units == UnitSystem.IMPERIAL) "MPH" else "KM/H"

    /** Trip distance with one decimal: "23.4". */
    fun distance(m: Double, units: UnitSystem): String {
        val v = if (units == UnitSystem.IMPERIAL) m / M_PER_MILE else m / 1000.0
        return if (v < 100) "%.1f".f(v) else v.roundToInt().toString()
    }

    fun distanceUnit(units: UnitSystem) = if (units == UnitSystem.IMPERIAL) "MI" else "KM"

    /** Short distances (braking, drag strip): feet or metres, whole numbers. */
    fun shortDistance(m: Double, units: UnitSystem): String =
        if (units == UnitSystem.IMPERIAL) (m * M_TO_FT).roundToInt().toString() else m.roundToInt().toString()

    fun shortDistanceUnit(units: UnitSystem) = if (units == UnitSystem.IMPERIAL) "FT" else "M"

    fun altitude(m: Double, units: UnitSystem): Int =
        if (units == UnitSystem.IMPERIAL) (m * M_TO_FT).roundToInt() else m.roundToInt()

    fun altitudeUnit(units: UnitSystem) = if (units == UnitSystem.IMPERIAL) "FT" else "M"

    /** A temperature in whole degrees: "72" (°F), "−4" (°C), with a real minus sign. */
    fun temperature(celsius: Double, units: UnitSystem): String {
        val t = (if (units == UnitSystem.IMPERIAL) celsius * 9.0 / 5.0 + 32.0 else celsius).roundToInt()
        return if (t < 0) "−${-t}" else t.toString()
    }

    fun temperatureUnit(units: UnitSystem) = if (units == UnitSystem.IMPERIAL) "°F" else "°C"

    /** A change in temperature in whole degrees, signed: "+18" (°F), "−3" (°C). */
    fun temperatureDelta(celsius: Double, units: UnitSystem): String {
        val t = (if (units == UnitSystem.IMPERIAL) celsius * 9.0 / 5.0 else celsius).roundToInt()
        return if (t < 0) "$MINUS${-t}" else "+$t"
    }

    /** Tyre pressure: "33.4" psi, or "2.30" bar. A sensor off its valve reads 0, never below. */
    fun pressure(kpa: Double, units: UnitSystem): String {
        val v = kpa.coerceAtLeast(0.0)
        return if (units == UnitSystem.IMPERIAL) "%.1f".f(v / KPA_PER_PSI) else "%.2f".f(v / KPA_PER_BAR)
    }

    fun pressureUnit(units: UnitSystem) = if (units == UnitSystem.IMPERIAL) "PSI" else "BAR"

    /** A change in pressure, signed: "+4.2" / "−0.3" psi, "+0.29" bar. */
    fun pressureDelta(kpa: Double, units: UnitSystem): String {
        val (scale, places) = if (units == UnitSystem.IMPERIAL) KPA_PER_PSI / 10 to 1 else KPA_PER_BAR / 100 to 2
        val steps = (abs(kpa) / scale).roundToLong()
        val sign = if (kpa < 0 && steps > 0) MINUS else "+"
        val div = if (places == 1) 10 else 100
        return "%s%d.%0${places}d".f(sign, steps / div, steps % div)
    }

    /** Lap time with hundredths: "1:24.38" (or "58.21" under a minute). */
    fun lapTime(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 5) / 10 // hundredths, rounded
        val hundredths = total % 100
        val seconds = (total / 100) % 60
        val minutes = total / 6000
        return if (minutes > 0) "%d:%02d.%02d".f(minutes, seconds, hundredths)
        else "%d.%02d".f(seconds, hundredths)
    }

    /** Running lap clock with tenths: "1:24.3". */
    fun lapClock(ms: Long): String {
        val tenthsTotal = ms.coerceAtLeast(0) / 100
        val tenths = tenthsTotal % 10
        val seconds = (tenthsTotal / 10) % 60
        val minutes = tenthsTotal / 600
        return "%d:%02d.%d".f(minutes, seconds, tenths)
    }

    /** Signed delta with hundredths: "+0.42" / "−0.42". */
    fun delta(ms: Long): String {
        val hundredths = (abs(ms) / 10.0).roundToLong()
        val sign = if (ms < 0 && hundredths > 0) MINUS else "+"
        return "%s%d.%02d".f(sign, hundredths / 100, hundredths % 100)
    }

    /** Performance timer result: "5.42". */
    fun seconds(ms: Long): String = "%.2f".f(ms / 1000.0)

    /** Drive time: "0:42:17". */
    fun duration(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return "%d:%02d:%02d".f(s / 3600, (s / 60) % 60, s % 60)
    }

    /** Hours and minutes: "1:24". */
    fun hours(ms: Long): String {
        val m = ms.coerceAtLeast(0) / 60_000
        return "%d:%02d".f(m / 60, m % 60)
    }

    /** Minutes and seconds, for a countdown: "1:24", rounded up so it only reads 0:00 when it's over. */
    fun countdown(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        return "%d:%02d".f(s / 60, s % 60)
    }

    fun g(value: Double): String {
        val v = (abs(value) * 100).roundToInt()
        return "%d.%02d".f(v / 100, v % 100)
    }

    fun signedG(value: Double): String {
        val v = (abs(value) * 100).roundToInt()
        val sign = if (value < 0 && v > 0) MINUS else ""
        return "%s%d.%02d".f(sign, v / 100, v % 100)
    }

    fun heading(deg: Double): Int = ((deg.roundToInt() % 360) + 360) % 360

    private val cardinals = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    fun cardinal(deg: Double): String = cardinals[(((deg + 22.5) % 360 + 360) % 360 / 45).toInt() % 8]
}
