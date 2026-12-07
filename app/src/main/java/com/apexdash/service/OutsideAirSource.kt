package com.apexdash.service

import com.apexdash.core.weather.OutsideAir
import com.apexdash.core.weather.OutsideAirPlan
import com.apexdash.core.weather.OutsideAirState
import com.apexdash.core.weather.OutsideTemp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches the outside temperature over the head unit's internet connection (Wi-Fi or a phone's
 * hotspot), when [OutsideAirPlan] says it's due. One small request at a time, in the background.
 */
class OutsideAirSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val plan = OutsideAirPlan()
    private var job: Job? = null
    private val _state = MutableStateFlow(OutsideAirState())
    val state: StateFlow<OutsideAirState> = _state

    /** Where the car is now (elapsed realtime [nowMs]); fetches a new reading if one is due. */
    fun onPosition(nowMs: Long, lat: Double, lon: Double) {
        if (job?.isActive == true || !plan.due(nowMs, lat, lon)) return
        plan.started(nowMs, lat, lon)
        val url = OutsideAir.url(lat, lon)
        job = scope.launch {
            val celsius = withContext(Dispatchers.IO) { fetch(url) }
            plan.finished(celsius != null)
            _state.value = if (celsius != null) {
                OutsideAirState(OutsideTemp(celsius, System.currentTimeMillis()))
            } else {
                _state.value.copy(offline = true)
            }
        }
    }

    private fun fetch(url: String): Double? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                null
            } else {
                conn.inputStream.bufferedReader().use { r ->
                    val buf = CharArray(MAX_CHARS)
                    var n = 0
                    while (n < MAX_CHARS) {
                        val got = r.read(buf, n, MAX_CHARS - n)
                        if (got < 0) break
                        n += got
                    }
                    OutsideAir.parse(String(buf, 0, n))
                }
            }
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    private companion object {
        /** The answer is a few hundred characters; anything far bigger isn't it. */
        const val MAX_CHARS = 16_384
    }
}
