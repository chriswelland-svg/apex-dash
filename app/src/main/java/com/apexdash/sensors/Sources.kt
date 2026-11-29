package com.apexdash.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.apexdash.core.engine.GpsStatus
import com.apexdash.core.model.Fix
import com.apexdash.core.model.ImuSample
import com.apexdash.core.sim.DemoDrive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The head unit's own GPS. Requests every fix the chip produces (minTime 0, minDistance 0).
 * Anything that feeds Android's GPS provider also works here, including a Bluetooth GPS
 * app using "mock location", so a 10-25 Hz receiver can be used without code changes.
 */
class GpsSource(private val context: Context) {
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var listener: LocationListener? = null
    private var gnss: GnssStatus.Callback? = null
    private var satellites: Int? = null

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun enabled(): Boolean = try {
        lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
    } catch (e: Exception) {
        false
    }

    @SuppressLint("MissingPermission")
    fun start(onFix: (Fix) -> Unit, onStatus: (GpsStatus) -> Unit): GpsStatus {
        stop()
        if (!hasPermission()) return GpsStatus.NO_PERMISSION
        if (lm.allProviders.none { it == LocationManager.GPS_PROVIDER }) return GpsStatus.DISABLED
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) = onFix(location.toFix(satellites))
            override fun onProviderEnabled(provider: String) = onStatus(GpsStatus.SEARCHING)
            override fun onProviderDisabled(provider: String) = onStatus(GpsStatus.DISABLED)
            @Deprecated("Required on Android 8-10, where this method is still abstract")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, l, Looper.getMainLooper())
        } catch (e: Exception) {
            return GpsStatus.DISABLED
        }
        listener = l
        val cb = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                var used = 0
                for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
                satellites = used
            }
        }
        try {
            lm.registerGnssStatusCallback(cb, Handler(Looper.getMainLooper()))
            gnss = cb
        } catch (_: Exception) {
        }
        return if (enabled()) GpsStatus.SEARCHING else GpsStatus.DISABLED
    }

    fun stop() {
        listener?.let { lm.removeUpdates(it) }
        listener = null
        gnss?.let { lm.unregisterGnssStatusCallback(it) }
        gnss = null
    }

    private fun Location.toFix(sats: Int?): Fix {
        val elapsed = elapsedRealtimeNanos.takeIf { it > 0 }?.div(1_000_000) ?: SystemClock.elapsedRealtime()
        return Fix(
            elapsedMs = elapsed,
            utcMs = time,
            lat = latitude,
            lon = longitude,
            altM = if (hasAltitude()) altitude else null,
            speedMps = if (hasSpeed()) speed.toDouble() else null,
            bearingDeg = if (hasBearing()) bearing.toDouble() else null,
            accuracyM = if (hasAccuracy()) accuracy.toDouble() else null,
            satellites = sats,
        )
    }
}

/** Raw accelerometer, if the head unit has one. Alignment to the car happens in ImuAligner. */
class ImuSource(context: Context) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var callback: ((ImuSample) -> Unit)? = null

    val available: Boolean get() = accel != null

    fun start(onSample: (ImuSample) -> Unit): Boolean {
        val s = accel ?: return false
        stop()
        callback = onSample
        return sm.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        sm.unregisterListener(this)
        callback = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        callback?.invoke(ImuSample(SystemClock.elapsedRealtime(), v[0].toDouble(), v[1].toDouble(), v[2].toDouble()))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/** Plays the simulated circuit in real time so the whole app can be tried while parked. */
class DemoSource(private val scope: CoroutineScope) {
    private var job: Job? = null
    var drive: DemoDrive? = null
        private set

    fun start(rateHz: Double, onFix: (Fix) -> Unit) {
        stop()
        val d = DemoDrive(rateHz = rateHz, seed = SystemClock.elapsedRealtime() % 1000)
        drive = d
        job = scope.launch {
            for (fix in d.fixes(SystemClock.elapsedRealtime() + 300, System.currentTimeMillis() + 300)) {
                val wait = fix.elapsedMs - SystemClock.elapsedRealtime()
                if (wait > 0) delay(wait)
                onFix(fix)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
