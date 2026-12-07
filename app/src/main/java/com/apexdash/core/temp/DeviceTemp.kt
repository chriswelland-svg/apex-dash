package com.apexdash.core.temp

import kotlin.math.abs

/**
 * Where a TEMPERATURE reading comes from. None of them is the outside air: a head unit has no
 * outside thermometer, so the widget says which one it is.
 */
enum class TempSource(val label: String, val detail: String) {
    /** The head unit's air temperature sensor, if it has one (most don't): the cabin. */
    CABIN("CABIN", "AIR SENSOR"),

    /** One of the head unit's own thermal sensors, on its circuit board or processor. */
    CHIP("HEAD UNIT", "CHIP SENSOR"),

    /** The head unit's battery temperature, for the few that have a battery. */
    BATTERY("HEAD UNIT", "BATTERY SENSOR"),
}

data class DeviceTemp(val celsius: Double, val source: TempSource)

/** What the TEMPERATURE widget shows: the latest reading, and whether Apex has finished looking for a sensor. */
data class DeviceTempState(val reading: DeviceTemp? = null, val searched: Boolean = false)

/** Reading the head unit's own temperature sensors. Plain Kotlin, so it can be tested. */
object DeviceTemps {
    /** The head unit is running hot from here (75 °C, 167 °F): parked in the sun, or working hard. */
    const val HOT_C = 75.0

    /** How often the head unit's thermal sensors are read. */
    const val POLL_MS = 5_000L

    /** An air sensor that has sent nothing for this long is treated as missing. */
    const val SILENT_MS = 10_000L

    /**
     * A thermal zone's reading in °C, or null if it isn't a believable one. Most devices give
     * thousandths of a degree ("45000"); some give tenths ("450") or whole degrees ("45").
     */
    fun zoneCelsius(raw: String): Double? {
        val v = raw.trim().toDoubleOrNull() ?: return null
        val c = when {
            abs(v) >= 1000 -> v / 1000
            abs(v) >= 200 -> v / 10
            else -> v
        }
        return c.takeIf { it in -40.0..150.0 }
    }

    /**
     * The thermal zones in the order to try them, from their names: a board or case sensor first
     * (closest to how warm the head unit as a whole is), then the processor's, then anything else,
     * and last the battery, charger and radio sensors.
     */
    fun zoneOrder(types: List<String>): List<Int> = types.indices.sortedBy { rank(types[it]) }

    private fun rank(type: String): Int {
        val words = type.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        fun has(vararg starts: String) = words.any { w -> starts.any { w.startsWith(it) } }
        fun exactly(vararg names: String) = words.any { it in names }
        return when {
            has("skin", "board", "pcb", "case", "ambient", "quiet") -> 0
            has("soc", "cpu", "gpu", "chip", "tsens") || exactly("ap") -> 1
            has("bat", "bms", "chg", "charg", "usb", "modem", "wifi") || exactly("pa", "rf", "xo") -> 3
            else -> 2
        }
    }

    /** A battery temperature (tenths of a degree, as Android reports it) in °C, or null if there's no believable one. */
    fun batteryCelsius(present: Boolean, tenths: Int?): Double? {
        if (!present || tenths == null || tenths == 0) return null
        return (tenths / 10.0).takeIf { it in -40.0..100.0 }
    }

    /** An air sensor's reading in °C, or null if it's out of range. */
    fun airCelsius(value: Float): Double? = value.toDouble().takeIf { it.isFinite() && it in -40.0..85.0 }
}
