package com.apexdash.data

import android.content.Context
import com.apexdash.core.UnitSystem
import com.apexdash.core.laps.Gates
import com.apexdash.core.physics.ImuCalibration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class LedMode { G_LOAD, SPEED, OFF }
enum class NightMode { AUTO, ON, OFF }

/** The dash's look. MOTORSPORT is the original; RALLY is blue and gold; GT is a GT-car multi-function display. */
enum class SkinId { MOTORSPORT, RALLY, GT }

@Serializable
data class AppSettings(
    val units: UnitSystem = UnitSystem.IMPERIAL,
    val ledMode: LedMode = LedMode.G_LOAD,
    val nightMode: NightMode = NightMode.AUTO,
    val demo: Boolean = false,
    val demoRateHz: Double = 1.0,
    val rollout: Boolean = false,
    val immersive: Boolean = true,
    val gateWidthM: Double = Gates.DEFAULT_WIDTH_M,
    val deltaVsAllTime: Boolean = true,
    val imuEnabled: Boolean = true,
    val imuCalibration: ImuCalibration? = null,
    /** Top of the LED bar in speed mode. */
    val ledMaxSpeedMps: Double = 67.0,
    val skin: SkinId = SkinId.MOTORSPORT,
    /** The Track screen turns the dash red, like a car's race mode. */
    val trackRed: Boolean = true,
    /** G readouts hold their peak for a moment (easier to read) instead of showing live values. */
    val gHold: Boolean = true,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("apex", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state

    val value: AppSettings get() = _state.value

    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        prefs.edit().putString(KEY, json.encodeToString(AppSettings.serializer(), next)).apply()
    }

    private fun load(): AppSettings = try {
        prefs.getString(KEY, null)?.let { json.decodeFromString(AppSettings.serializer(), it) } ?: AppSettings()
    } catch (e: Exception) {
        AppSettings()
    }

    private companion object {
        const val KEY = "settings"
    }
}
