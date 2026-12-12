package com.apexdash.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.apexdash.ApexApp
import com.apexdash.sensors.TyreSensorSource
import com.apexdash.service.TelemetryService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val app: ApexApp get() = application as ApexApp

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocation()) {
            TelemetryService.start(this)
            app.host.onPermissionGranted()
        }
    }

    /** Tyre sensors: the host starts listening by itself once it may. Location may have come with it, for the GPS. */
    private val bluetoothLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocation()) {
            TelemetryService.start(this)
            app.host.onPermissionGranted()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // The engine runs even without location permission (demo mode works anywhere).
        app.host.start()
        if (hasLocation()) TelemetryService.start(this) else requestPermissions()

        setContent {
            AppRoot(app, onRequestPermission = ::requestPermissions, onRequestBluetooth = ::requestBluetooth, onExit = ::exitApp)
        }

        lifecycleScope.launch {
            app.settings.state.collect { applyImmersive(it.immersive) }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive(app.settings.value.immersive)
    }

    private fun applyImmersive(on: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun hasLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun requestPermissions() {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun requestBluetooth() {
        bluetoothLauncher.launch(TyreSensorSource.NEEDED + Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    /** Ends the current drive, stops the background service and closes the app. */
    private fun exitApp() {
        app.host.stop()
        TelemetryService.stop(this)
        finishAndRemoveTask()
    }
}
