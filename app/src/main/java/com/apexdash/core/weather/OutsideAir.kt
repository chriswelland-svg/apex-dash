package com.apexdash.core.weather

import com.apexdash.core.f
import com.apexdash.core.geo.haversineM
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The outside air temperature where you were, from the weather service, and when it was fetched. */
data class OutsideTemp(val celsius: Double, val fetchedUtcMs: Long)

/** What the OUTSIDE TEMP widget shows: the latest reading, and whether the last try to update it failed. */
data class OutsideAirState(val reading: OutsideTemp? = null, val offline: Boolean = false)

/**
 * Outside temperature from Open-Meteo's free weather service (no account or key). It's the current
 * weather where you are, not the car's own thermometer, so it can be a few degrees off in direct sun
 * or heavy traffic. Apex only asks while a custom page has the OUTSIDE TEMP widget on it.
 */
object OutsideAir {
    /** How often to ask for a fresh reading. The weather model updates every 15 minutes. */
    const val REFRESH_MS = 15 * 60_000L

    /** After a failed try (no internet), try again this soon. */
    const val RETRY_MS = 2 * 60_000L

    /** Move this far from where the reading was taken and it's fetched again for the new place. */
    const val MOVE_M = 10_000.0

    /** Readings older than this are shown faded, with the time they're from. */
    const val STALE_MS = 60 * 60_000L

    /** At or below this the widget warns of ice, as cars do: 3 °C, about 37 °F. */
    const val ICE_C = 3.0

    /**
     * The request. The position is rounded to 0.01° (about 1 km), so the weather service is never
     * told exactly where you are, and nothing else about you or the car is sent.
     */
    fun url(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m".f(lat, lon)

    /** The current temperature in °C from the service's answer, or null if it isn't one. */
    fun parse(body: String): Double? = try {
        Json.parseToJsonElement(body).jsonObject["current"]?.jsonObject?.get("temperature_2m")?.jsonPrimitive?.doubleOrNull
            ?.takeIf { it.isFinite() && it > -90.0 && it < 70.0 }
    } catch (e: Exception) {
        null
    }

    fun icy(celsius: Double): Boolean = celsius <= ICE_C
}

/**
 * When to ask for a new reading: straight away the first time, then every [OutsideAir.REFRESH_MS],
 * sooner once you've moved [OutsideAir.MOVE_M] from where the last one was taken, and
 * [OutsideAir.RETRY_MS] after a failed try. Times are elapsed realtime.
 */
class OutsideAirPlan {
    private var lastTryMs: Long? = null
    private var lastOk = false
    private var lat = 0.0
    private var lon = 0.0

    fun due(nowMs: Long, lat: Double, lon: Double): Boolean {
        val last = lastTryMs ?: return true
        if (nowMs - last >= if (lastOk) OutsideAir.REFRESH_MS else OutsideAir.RETRY_MS) return true
        return lastOk && haversineM(this.lat, this.lon, lat, lon) >= OutsideAir.MOVE_M
    }

    fun started(nowMs: Long, lat: Double, lon: Double) {
        lastTryMs = nowMs
        this.lat = lat
        this.lon = lon
    }

    fun finished(ok: Boolean) {
        lastOk = ok
    }
}
