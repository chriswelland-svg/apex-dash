package com.apexdash.data

import android.content.Context
import com.apexdash.core.MPH_TO_MPS
import com.apexdash.core.UnitSystem
import com.apexdash.core.gears.Gearing
import com.apexdash.core.laps.Gates
import com.apexdash.core.physics.ImuCalibration
import com.apexdash.core.physics.LevelMark
import com.apexdash.core.tyres.TyreSetup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class LedMode { G_LOAD, SPEED, OFF }
enum class NightMode { AUTO, ON, OFF }

/**
 * The dash's look. MOTORSPORT is the original; RALLY is blue and gold; GT is a GT-car
 * multi-function display; RETRO is an 80s Japanese digital dash with glowing segment digits.
 */
enum class SkinId { MOTORSPORT, RALLY, GT, RETRO, ENDURANCE }

/** What Apex reads out: nothing, lap times, or lap times plus drag and rolling times. */
enum class VoiceMode { OFF, LAPS, ALL }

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
    val voice: VoiceMode = VoiceMode.ALL,
    /** LEDs and needles sweep up and back when Apex opens and when the GPS locks on, like a cluster at ignition. */
    val startupSweep: Boolean = true,
    /** The voice says hello as the GPS locks on. Separate from the lap and timer callouts. */
    val greeting: Boolean = true,
    /** Who the greeting is for: "Hello, Chris." Empty for just "Hello." */
    val greetName: String = "Chris",
    /** The DRIVE tab's current profile (see [DriveProfiles]); reopened on the next start. */
    val profile: String = DriveProfiles.DRIVE,
    /** The order profiles are stepped through and listed in the hold menu. */
    val profileOrder: List<String> = DriveProfiles.defaultOrder,
    /** A sideways swipe on the dash moves to the next or previous profile. */
    val profileSwipe: Boolean = true,
    /** Every DRIVE page's layout (see [CustomLayouts]). A save from before 2.0 has only TRACK DAY and CRUISE. */
    val customProfiles: List<CustomProfile> = CustomLayouts.defaults(),
    /** CO-DRIVER reads the bends out as well as showing them. */
    val coDriverVoice: Boolean = false,
    /** What level looks like to the motion sensor, for TILT. */
    val level: LevelMark? = null,
    /** The car's gears, learned from an Accessport log, and where its red line starts, for GEAR LADDER. */
    val gearing: Gearing? = null,
    val redlineRpm: Int = 6_500,
    /** SPEED ALARM's limit. The alarm is only on while a page has the widget. */
    val speedAlarmMps: Double = 80 * MPH_TO_MPS,
    /** Tyre sensors: which is on which wheel, the warning levels, and each tyre's cold pressures. */
    val tyres: TyreSetup = TyreSetup(),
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
