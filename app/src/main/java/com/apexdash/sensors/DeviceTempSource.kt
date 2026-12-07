package com.apexdash.sensors

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import com.apexdash.core.temp.DeviceTemp
import com.apexdash.core.temp.DeviceTempState
import com.apexdash.core.temp.DeviceTemps
import com.apexdash.core.temp.TempSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The head unit's own temperature, with no internet: its air sensor if it has one (the cabin),
 * otherwise its circuit board or processor sensor, otherwise its battery's. Runs only while a page
 * shows the TEMPERATURE widget ([poll] once a second, [stop] when none does).
 */
class DeviceTempSource(private val context: Context) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager?
    private var air: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE)
    private var listeningSince: Long? = null
    private var heard = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var lastRead = 0L
    private var zone: File? = null
    private var zoneSearched = false

    private val _state = MutableStateFlow(DeviceTempState())
    val state: StateFlow<DeviceTempState> = _state

    /** A page shows the widget; [nowMs] is elapsed realtime. Keeps the reading fresh. */
    fun poll(nowMs: Long) {
        val s = air
        if (s != null) {
            val since = listeningSince
            if (since == null) {
                if (sm?.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL) == true) {
                    listeningSince = nowMs
                    return
                }
                air = null // couldn't listen: use the head unit's own sensors instead
            } else if (heard || nowMs - since < DeviceTemps.SILENT_MS) {
                return
            } else {
                // Listed but silent, as some head units' sensors are.
                stopListening()
                air = null
            }
        }
        if (job?.isActive == true || (lastRead != 0L && nowMs - lastRead < DeviceTemps.POLL_MS)) return
        lastRead = nowMs
        job = scope.launch {
            val reading = withContext(Dispatchers.IO) { readHeadUnit() }
            _state.value = DeviceTempState(reading, searched = true)
        }
    }

    /** No page shows the widget. */
    fun stop() {
        stopListening()
        lastRead = 0L
    }

    private fun stopListening() {
        if (listeningSince != null) sm?.unregisterListener(this)
        listeningSince = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val c = DeviceTemps.airCelsius(event.values.firstOrNull() ?: return) ?: return
        heard = true
        _state.value = DeviceTempState(DeviceTemp(c, TempSource.CABIN), searched = true)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun readHeadUnit(): DeviceTemp? {
        if (!zoneSearched) {
            zone = findZone()
            zoneSearched = true
        }
        zone?.let { f -> read(f)?.let { return DeviceTemp(it, TempSource.CHIP) } }
        return battery()?.let { DeviceTemp(it, TempSource.BATTERY) }
    }

    /** The best thermal zone this app is allowed to read (some head units don't allow any). */
    private fun findZone(): File? = try {
        val dirs = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }
            ?.sortedBy { it.name.removePrefix("thermal_zone").toIntOrNull() ?: Int.MAX_VALUE }
            .orEmpty()
        val types = dirs.map { d -> runCatching { File(d, "type").readText().trim() }.getOrDefault("") }
        DeviceTemps.zoneOrder(types).map { File(dirs[it], "temp") }.firstOrNull { read(it) != null }
    } catch (e: Exception) {
        null
    }

    private fun read(f: File): Double? = try {
        DeviceTemps.zoneCelsius(f.readText())
    } catch (e: Exception) {
        null
    }

    private fun battery(): Double? = try {
        val i: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        DeviceTemps.batteryCelsius(
            present = i?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false) == true,
            tenths = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE },
        )
    } catch (e: Exception) {
        null
    }
}
