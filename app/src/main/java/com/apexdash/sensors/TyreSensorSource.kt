package com.apexdash.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.apexdash.core.tyres.TpmsDecoder
import com.apexdash.core.tyres.TpmsReading
import com.apexdash.core.tyres.TyreScan

/**
 * Listens for tyre sensors' Bluetooth broadcasts. Nothing pairs or connects: the sensors send their
 * readings to anything in range and Apex hears them, so their own phone app still works alongside.
 * Only runs while it's wanted: [poll] it once a second while a page shows a tyre widget (or Setup is
 * open), and [stop] it when none does.
 *
 * The scan asks only for the two kinds of sensor Apex knows, so Android keeps it going with the
 * screen off and doesn't slow it down after half an hour; it's restarted every [RESTART_MS] anyway.
 */
class TyreSensorSource(private val context: Context) {
    private val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager?
    private val main = Handler(Looper.getMainLooper())
    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private var startedAt = 0L
    private var onReading: ((TpmsReading) -> Unit)? = null

    var status: TyreScan = TyreScan.OFF
        private set

    /**
     * Location access, which GPS needs anyway, and from Android 12 Bluetooth scanning by name. Apex doesn't
     * promise Android it never works out where you are from what it hears (that would hide some sensors), so
     * it needs both there.
     */
    fun hasPermission(): Boolean = NEEDED.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    /** Keeps listening, and says why not if it can't. [nowMs] is elapsed realtime. */
    @SuppressLint("MissingPermission")
    fun poll(nowMs: Long, onReading: (TpmsReading) -> Unit) {
        this.onReading = onReading
        val adapter = try {
            manager?.adapter?.takeIf { context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) }
        } catch (e: Exception) {
            null
        }
        val blocked = when {
            adapter == null -> TyreScan.NO_BLUETOOTH
            !hasPermission() -> TyreScan.NO_PERMISSION
            !isOn(adapter) -> TyreScan.BLUETOOTH_OFF
            else -> null
        }
        if (blocked != null) {
            stopScan()
            status = blocked
            return
        }
        if (callback != null && nowMs - startedAt < RESTART_MS) return
        if (status == TyreScan.FAILED && nowMs - startedAt < RETRY_MS) return
        stopScan()
        startedAt = nowMs
        val s = adapter!!.bluetoothLeScanner
        if (s == null) {
            status = TyreScan.BLUETOOTH_OFF
            return
        }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result)

            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::handle)

            override fun onScanFailed(errorCode: Int) = onMain {
                if (callback === this) {
                    callback = null
                    scanner = null
                    status = TyreScan.FAILED
                }
            }
        }
        status = try {
            s.startScan(FILTERS, SETTINGS, cb)
            scanner = s
            callback = cb
            TyreScan.LISTENING
        } catch (e: Exception) {
            TyreScan.FAILED
        }
    }

    /** No page wants tyres. */
    fun stop() {
        stopScan()
        status = TyreScan.OFF
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        val s = scanner
        val cb = callback
        scanner = null
        callback = null
        if (s != null && cb != null) {
            try {
                s.stopScan(cb)
            } catch (_: Exception) {
                // Bluetooth already off, or the permission taken away: the scan has stopped anyway.
            }
        }
    }

    private fun isOn(adapter: android.bluetooth.BluetoothAdapter): Boolean = try {
        adapter.isEnabled
    } catch (e: Exception) {
        false
    }

    private fun handle(result: ScanResult) {
        val record = result.scanRecord ?: return
        val maker = record.manufacturerSpecificData ?: return
        val data = HashMap<Int, ByteArray>(maker.size())
        for (i in 0 until maker.size()) data[maker.keyAt(i)] = maker.valueAt(i)
        val services = record.serviceUuids?.mapNotNullTo(HashSet()) { shortUuid(it) } ?: emptySet()
        val reading = TpmsDecoder.decode(result.device.address, record.deviceName, services, data) ?: return
        onMain { onReading?.invoke(reading) }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    companion object {
        /** What Apex asks for before it listens. */
        val NEEDED: Array<String> = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        /** Restarted this often anyway, in case a head unit's Bluetooth quietly stops reporting. */
        private const val RESTART_MS = 20 * 60_000L

        /** After Android refuses, wait this long before asking again. */
        private const val RETRY_MS = 30_000L

        private val FILTERS: List<ScanFilter> = listOf(
            ScanFilter.Builder().setManufacturerData(TpmsDecoder.TPMSII_COMPANY, ByteArray(0)).build(),
            ScanFilter.Builder().setServiceUuid(ParcelUuid.fromString(TpmsDecoder.SYTPMS_SERVICE_UUID)).build(),
            // SYTPMS sensors also call themselves "BR": heard even if a batch leaves the service out.
            ScanFilter.Builder().setDeviceName("BR").build(),
        )

        // Sensors send in short bursts, so listen all the time rather than in snatches.
        private val SETTINGS: ScanSettings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()

        /** A 16-bit Bluetooth number written out in full (0000xxxx-0000-1000-8000-00805f9b34fb), or null. */
        private fun shortUuid(p: ParcelUuid): Int? {
            val u = p.uuid
            val base = u.leastSignificantBits == -0x7fffff7fa064cb05L && (u.mostSignificantBits and 0xFFFFFFFFL) == 0x1000L
            return if (base && (u.mostSignificantBits ushr 48) == 0L) (u.mostSignificantBits ushr 32).toInt() and 0xFFFF else null
        }
    }
}
