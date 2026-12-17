package com.apexdash.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.apexdash.core.UnitSystem
import com.apexdash.core.analysis.DriveSummary
import com.apexdash.core.analysis.GSpot
import com.apexdash.core.analysis.Records
import com.apexdash.core.aplog.ApChannel
import com.apexdash.core.aplog.ApImport
import com.apexdash.core.aplog.ApLog
import com.apexdash.core.aplog.ApOverlay
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.GpsInfo
import com.apexdash.core.engine.GpsStatus
import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.gears.Gearing
import com.apexdash.core.gforce.GStats
import com.apexdash.core.gforce.HeldG
import com.apexdash.core.model.SessionMeta
import com.apexdash.core.physics.CupInfo
import com.apexdash.core.physics.GpsDynamics
import com.apexdash.core.physics.TiltInfo
import com.apexdash.core.physics.TiltSource
import com.apexdash.core.road.RoadLearner
import com.apexdash.core.road.RoadMemory
import com.apexdash.core.sim.DemoDrive
import com.apexdash.core.storage.Sample
import com.apexdash.core.sun.Sun
import com.apexdash.core.temp.DeviceTemp
import com.apexdash.core.temp.DeviceTempState
import com.apexdash.core.temp.TempSource
import com.apexdash.data.AppSettings
import com.apexdash.data.AutoApp
import com.apexdash.data.CustomLayouts
import com.apexdash.data.CustomProfile
import com.apexdash.data.DriveProfiles
import com.apexdash.data.InstalledApp
import com.apexdash.data.LedMode
import com.apexdash.data.PerfBook
import com.apexdash.data.PlacedWidget
import com.apexdash.data.WidgetCategory
import com.apexdash.data.WidgetType
import com.apexdash.service.Banner
import com.apexdash.service.NowPlaying
import com.apexdash.ui.components.DText
import com.apexdash.ui.screens.ApexStrip
import com.apexdash.ui.screens.AutoAppPicker
import com.apexdash.ui.screens.CustomProfilePage
import com.apexdash.ui.screens.DashScaffold
import com.apexdash.ui.screens.EditRail
import com.apexdash.ui.screens.LogScreen
import com.apexdash.ui.screens.Odometer
import com.apexdash.ui.screens.ProfileFlash
import com.apexdash.ui.screens.ProfileMenu
import com.apexdash.ui.screens.ReplayView
import com.apexdash.ui.screens.SessionDetailContent
import com.apexdash.ui.screens.SetupActions
import com.apexdash.ui.screens.SetupScreen
import com.apexdash.ui.screens.StripOffer
import com.apexdash.ui.screens.Tab
import com.apexdash.ui.screens.TimersScreen
import com.apexdash.ui.screens.TrackScreen
import com.apexdash.ui.screens.WidgetContext
import com.apexdash.ui.screens.WidgetLibrary
import com.apexdash.ui.screens.compareLap
import com.apexdash.ui.theme.ApexOverlayTheme
import com.apexdash.ui.theme.ApexTheme
import com.apexdash.ui.theme.Ignition
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.Skin
import com.apexdash.ui.theme.Skins
import com.apexdash.ui.theme.SweepOverlay
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import java.util.TimeZone
import kotlin.math.ln

/** Renders every screen with data produced by the real engine driving the simulated circuit. */
class ScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = headUnit(1280, 720),
        theme = "android:Theme.Material.NoActionBar.Fullscreen",
        showSystemUi = false,
        maxPercentDifference = 1.0,
    )

    private val drive = DemoDrive(rateHz = 1.0, seed = 7)
    private val crossings = drive.crossingTimes(0)
    private val start = 1_000_000L

    private fun engineAt(seconds: Double, withTrack: Boolean, setUp: (TelemetryEngine) -> Unit = {}): TelemetryEngine {
        val e = TelemetryEngine()
        setUp(e)
        if (withTrack) e.setTrack(drive.track)
        for (fix in drive.fixes(start, 1_764_345_600_000L)) {
            if (fix.elapsedMs - start > seconds * 1000) break
            e.onFix(fix)
        }
        e.drainEvents()
        return e
    }

    private fun stateOf(e: TelemetryEngine) = e.dashState(GpsInfo(GpsStatus.FIX), recording = true)

    // Mid-corner on the third lap, so the track has a best lap, sectors and a live delta.
    private val midLapSeconds = DemoDrive.HOLD_S + crossings[1] + 51

    /**
     * The app frame. The Track tab renders in track mode (red), as it does in the app by default.
     * On DRIVE, [profileIndex] lights the matching dot under DRIVE (0 Drive, 1 G-Force, 2 Metrics).
     */
    @Composable
    private fun Frame(
        tab: Tab,
        state: DashState,
        clockMs: Long,
        banner: Banner? = null,
        skin: Skin = Skins.Motorsport,
        night: Boolean = false,
        ignition: Ignition = Ignition.OFF,
        profileIndex: Int = 0,
        overlay: @Composable () -> Unit = {},
        railContent: (@Composable ColumnScope.() -> Unit)? = null,
        trackMode: Boolean = tab == Tab.TRACK,
        content: @Composable () -> Unit,
    ) {
        ApexTheme(night = night, skin = skin, trackMode = trackMode) {
            CompositionLocalProvider(LocalIgnition provides ignition) {
                DashScaffold(
                    tab = tab, onTab = {}, state = state, clock = MutableStateFlow(clockMs), banner = banner, message = null,
                    driveDots = if (tab == Tab.DRIVE) allProfiles.size to profileIndex else null,
                    onAuto = {}, overlay = overlay, railContent = railContent, content = content,
                )
            }
        }
    }

    private val allProfiles = DriveProfiles.all(DriveProfiles.defaultOrder)

    // ---------------------------------------------------------------- 1.5: custom profiles

    /** Best-ever G from two earlier drives, so G RECORDS has dates and today's numbers to compare. */
    private fun pastRecords(nowUtc: Long): Records {
        val day = 86_400_000L
        fun drive(id: String, daysAgo: Int, corner: Double, brake: Double, accel: Double): DriveSummary {
            val t = nowUtc - daysAgo * day
            return DriveSummary(id, t, demo = false, samples = 3000, envelope = List(GStats.BINS) { 0.7f }, peakCombined = maxOf(corner, brake),
                corner = GSpot(corner, 0, t, 21.0, right = true), brake = GSpot(brake, 0, t, 27.0), accel = GSpot(accel, 0, t, 6.0),
                held = HeldG.SECONDS.map { (corner * (1.02 - 0.17 * ln(it.toDouble()) - 0.004 * it * it)).toFloat() })
        }
        return Records.of(listOf(drive("a", 41, 0.86, 0.97, 0.36), drive("b", 12, 0.93, 0.81, 0.44)))
    }

    /** Every drag-timer result of the drive so far, as the TIMERS tab and the timer widgets see them. */
    private fun perfOf(e: TelemetryEngine): PerfBook {
        var book = PerfBook()
        e.sessionPerf.forEach { r ->
            book = book.copy(best = book.best + (r.kind to r), last = book.last + (r.kind to r), history = listOf(r) + book.history)
        }
        val slip = stateOf(e).perf.slip
        return if (slip?.threeThirtyFt == null) book else book.copy(slip = slip.copy(number = 12), slips = 12)
    }

    /**
     * A custom page mid-lap, optionally in edit mode (with [selected] picked) or with the widget
     * picker open on [library]'s tab.
     */
    private fun pageShot(
        skin: Skin,
        profile: CustomProfile,
        editing: Boolean = false,
        selected: Int? = null,
        library: WidgetCategory? = null,
        libraryFrom: Int = 0,
        night: Boolean = false,
        ignition: Ignition = Ignition.OFF,
        units: UnitSystem = UnitSystem.IMPERIAL,
        deviceTemp: DeviceTempState = DeviceTempState(DeviceTemp(41.6, TempSource.CHIP), searched = true),
        seconds: Double = midLapSeconds,
        gearing: Gearing? = Gearing.DEMO,
        knowsTheRoad: Boolean = true,
        voice: Boolean = false,
        menu: Boolean = false,
        flash: Boolean = false,
        song: NowPlaying? = null,
        musicAccess: Boolean = true,
        over: @Composable () -> Unit = {},
        tweak: (DashState) -> DashState = { it },
    ) {
        val e = engineAt(seconds, withTrack = true) {
            it.demoTilt = true
            it.coDriver.on = true
            it.coDriver.saved = if (knowsTheRoad) circuitRoads else RoadMemory()
        }
        val s = tweak(stateOf(e))
        val clock = MutableStateFlow(e.lastFix!!.elapsedMs + 400)
        val ctx = WidgetContext(
            s, units, true, clock, LedMode.G_LOAD, 67.0,
            map = e.mapModel(), records = pastRecords(e.lastFix!!.utcMs), perf = perfOf(e), odometer = Odometer(6_552_300.0, 37),
            deviceTemp = deviceTemp, nowPlaying = song, musicAccess = musicAccess, gearing = gearing, coDriverVoice = voice,
        ) {}
        val rail: (@Composable ColumnScope.() -> Unit)? = if (!editing) null else {
            { EditRail(profile.name, canUndo = true, leds = profile.leds, onAdd = {}, onUndo = {}, onLeds = {}, onRename = {}, onReset = {}, onDone = {}) }
        }
        val index = DriveProfiles.indexOf(allProfiles, profile.id)
        paparazzi.snapshot {
            Frame(Tab.DRIVE, s, e.lastFix!!.elapsedMs, skin = skin, night = night, ignition = ignition,
                profileIndex = index, railContent = rail,
                overlay = {
                    if (library != null) WidgetLibrary(ctx, onPick = {}, onClose = {}, initial = library, startAt = libraryFrom)
                    over()
                    if (menu) ProfileMenu(allProfiles, profile.id, swipe = true, onPick = {}, onDismiss = {}, pages = CustomLayouts.defaults(), onEdit = {})
                }) {
                Box {
                    CustomProfilePage(profile, ctx, editing, selected, onSelect = {}, onLayout = {}, onHold = {})
                    if (flash) ProfileFlash(0, profile.name, allProfiles.size, index, forceVisible = true)
                }
            }
        }
    }

    private fun customShot(
        skin: Skin,
        id: String,
        editing: Boolean = false,
        selected: Int? = null,
        library: WidgetCategory? = null,
        change: (CustomProfile) -> CustomProfile = { it },
    ) = pageShot(skin, change(CustomLayouts.default(id)!!), editing, selected, library)

    @Test fun customTrack() = customShot(Skins.Motorsport, CustomLayouts.TRACK)
    @Test fun customTrackRetro() = customShot(Skins.Retro, CustomLayouts.TRACK)
    @Test fun customCruiseGt() = customShot(Skins.Gt, CustomLayouts.CRUISE)
    /** Editing with the last-corner widget removed, so the grid shows in the free space. */
    @Test fun customEditing() = customShot(Skins.Motorsport, CustomLayouts.TRACK, editing = true, selected = 4) { p ->
        p.copy(widgets = p.widgets.filter { it.id != 5 })
    }
    @Test fun customEditingRally() = customShot(Skins.Rally, CustomLayouts.CRUISE, editing = true, selected = 2)
    @Test fun widgetLibrary() = customShot(Skins.Motorsport, CustomLayouts.TRACK, editing = true, library = WidgetCategory.G_FORCE)

    /** One lap of the circuit, as the co-driver would have learned it on an earlier drive. */
    private val circuitRoads by lazy {
        RoadMemory().also { m ->
            val before = DemoDrive(rateHz = 1.0, seed = 42)
            val learner = RoadLearner(m)
            for (fix in before.fixes(0L, 0L)) {
                if (fix.elapsedMs > (DemoDrive.HOLD_S + before.plan(0).timeAt(before.circuit.length * 1.1)) * 1000) break
                learner.onFix(fix)
            }
        }
    }

    // ---------------------------------------------------------------- 1.9: what other dashes could tell you

    private val dataPage = page(
        "DATA",
        at(WidgetType.CO_DRIVER, 0, 0, 5, 3), at(WidgetType.HELD_G, 5, 0, 4, 3), at(WidgetType.WATER_CUP, 9, 0, 3, 3),
        at(WidgetType.CORNER_SHAPE, 0, 3, 4, 3), at(WidgetType.TILT, 4, 3, 4, 3), at(WidgetType.GEAR_LADDER, 8, 3, 4, 3),
    )

    private val carPage = page(
        "CAR",
        at(WidgetType.TIMESLIP, 0, 0, 5, 4), at(WidgetType.TURBO_TIMER, 5, 0, 4, 2), at(WidgetType.SPEED_ALARM, 9, 0, 3, 2),
        at(WidgetType.BREAK_TIME, 5, 2, 4, 2), at(WidgetType.TURBO_TIMER, 9, 2, 3, 2),
        at(WidgetType.SPEED_ALARM, 0, 4, 5, 2), at(WidgetType.GEAR_LADDER, 5, 4, 4, 2), at(WidgetType.BREAK_TIME, 9, 4, 3, 1), at(WidgetType.BREAK_TIME, 9, 5),
    )

    private val dataSmall = page(
        "DATA SMALL",
        at(WidgetType.CO_DRIVER, 0, 0), at(WidgetType.HELD_G, 3, 0), at(WidgetType.CORNER_SHAPE, 6, 0), at(WidgetType.TILT, 9, 0),
        at(WidgetType.GEAR_LADDER, 0, 2), at(WidgetType.WATER_CUP, 3, 2), at(WidgetType.TURBO_TIMER, 5, 2), at(WidgetType.SPEED_ALARM, 7, 2),
        at(WidgetType.TIMESLIP, 9, 2), at(WidgetType.HELD_G, 0, 4, 5, 2), at(WidgetType.CORNER_SHAPE, 5, 4, 4, 2), at(WidgetType.BREAK_TIME, 9, 5),
    )

    private val dataBig = page("DATA BIG", at(WidgetType.CO_DRIVER, 0, 0, 7, 6), at(WidgetType.CORNER_SHAPE, 7, 0, 5, 6))
    private val dataTall = page("DATA TALL", at(WidgetType.TILT, 0, 0, 3, 6), at(WidgetType.WATER_CUP, 3, 0, 5, 6), at(WidgetType.TIMESLIP, 8, 0, 4, 6))

    /** A couple of hours into a drive, with the cup knocked about a bit. */
    private fun lateOn(s: DashState) = s.copy(cup = CupInfo(0.68f, 9), drivingSinceMs = start - 126 * 60_000L)

    @Test fun data() = pageShot(Skins.Rally, dataPage, voice = true)
    @Test fun dataLeftMotorsport() = pageShot(Skins.Motorsport, dataPage, seconds = leftCorner, tweak = ::lateOn)
    @Test fun dataBrakingGt() = pageShot(Skins.Gt, dataPage, seconds = hardBraking) { it.copy(cup = CupInfo(0.91f, 3, spilling = true)) }
    @Test fun dataRetro() = pageShot(Skins.Retro, dataPage, seconds = rightCorner)
    @Test fun dataNightEndurance() = pageShot(Skins.Endurance, dataPage, night = true, seconds = leftCorner)
    @Test fun dataIgnition() = pageShot(Skins.Motorsport, dataPage, seconds = 3.0, ignition = Ignition(0.9f, 0.36f))
    @Test fun dataMetric() = pageShot(Skins.Endurance, dataPage, units = UnitSystem.METRIC)
    /** Parked somewhere new, with no motion sensor and no Accessport log: what each says until it has something to show. */
    @Test fun dataNothingYet() = pageShot(Skins.Motorsport, dataPage, seconds = 3.0, gearing = null, knowsTheRoad = false) { it.copy(tilt = null) }
    /** On the move on a road it doesn't know, with the hill from GPS. */
    @Test fun dataNewRoad() = pageShot(Skins.Rally, dataPage, seconds = 40.0, gearing = null, knowsTheRoad = false) { it.copy(tilt = TiltInfo(4.2, null, TiltSource.GPS)) }
    @Test fun dataSmallest() = pageShot(Skins.Motorsport, dataSmall, seconds = leftCorner)
    @Test fun dataSmallestGt() = pageShot(Skins.Gt, dataSmall)
    @Test fun dataBig() = pageShot(Skins.Motorsport, dataBig, seconds = rightCorner)
    @Test fun dataTallRally() = pageShot(Skins.Rally, dataTall, seconds = rightCorner, tweak = ::lateOn)
    @Test fun car() = pageShot(Skins.Motorsport, carPage, tweak = ::lateOn)
    @Test fun carGt() = pageShot(Skins.Gt, carPage)
    @Test fun carRetroNight() = pageShot(Skins.Retro, carPage, night = true, tweak = ::lateOn)
    /** The ends of the picker's tabs, where the new ones are: parked, with no log and nothing known, as you'd first see them. */
    @Test fun widgetLibraryNewG() = pageShot(Skins.Rally, dataPage, editing = true, library = WidgetCategory.G_FORCE, libraryFrom = 16, knowsTheRoad = false, gearing = null)
    @Test fun widgetLibraryNewGauges() = pageShot(Skins.Motorsport, dataPage, editing = true, library = WidgetCategory.GAUGES, libraryFrom = 12, seconds = 3.0, knowsTheRoad = false, gearing = null)

    /** Seven seconds into a run. */
    @Test fun carRunning() = pageShot(Skins.Endurance, carPage, seconds = DemoDrive.HOLD_S + 7)
    /** On the line with the second amber lit. */
    @Test fun carLights() = pageShot(Skins.Rally, carPage, seconds = 4.0) { it.copy(perf = it.perf.copy(greenAtMs = start + 4_000 + 400 + 900)) }

    // ---------------------------------------------------------------- 1.6: more widgets

    /** A page of widgets for the renders, numbered in order; sizes default to each widget's smallest. */
    private fun page(name: String, vararg widgets: PlacedWidget) =
        CustomProfile(CustomLayouts.TRACK, name, widgets.mapIndexed { i, w -> w.copy(id = i + 1) })

    private fun at(type: WidgetType, col: Int, row: Int, w: Int = type.minW, h: Int = type.minH) = PlacedWidget(0, type, col, row, w, h)

    private val gPage = page(
        "G-FORCE",
        at(WidgetType.G_NEEDLE, 0, 0, 5, 4),
        at(WidgetType.GRIP_USED, 5, 0, 4, 4),
        at(WidgetType.DRIVING_STATE, 9, 0, 3, 4),
        at(WidgetType.G_RECORDS, 0, 4, 6, 2),
        at(WidgetType.CORNER_STATS, 6, 4, 6, 2),
    )

    private val trackPage = page(
        "TRACK DAY",
        at(WidgetType.TRACK_MAP, 0, 0, 4, 4),
        at(WidgetType.DELTA_BAR, 4, 0, 5, 2),
        at(WidgetType.IDEAL_LAP, 9, 0, 3, 2),
        at(WidgetType.SECTORS, 4, 2, 5, 2),
        at(WidgetType.LAP_LIST, 9, 2, 3, 4),
        at(WidgetType.LAST_BEST, 0, 4, 4, 2),
        at(WidgetType.LAP, 4, 4, 5, 2),
    )

    private val gaugesPage = page(
        "GAUGES",
        at(WidgetType.ANALOG_SPEEDO, 0, 0, 4, 4),
        at(WidgetType.SPEED_ARC, 4, 0, 4, 3),
        at(WidgetType.COMPASS_ROSE, 8, 0, 4, 3),
        at(WidgetType.DRAG_TIMER, 4, 3, 4, 3),
        at(WidgetType.PERSONAL_BESTS, 8, 3, 4, 3),
        at(WidgetType.ROLLING_TIMES, 0, 4, 4, 2),
    )

    private val everydayPage = page(
        "EVERYDAY",
        at(WidgetType.CLOCK, 0, 0, 4, 2),
        at(WidgetType.SUNSET, 4, 0, 4, 2),
        at(WidgetType.ODOMETER, 8, 0, 4, 2),
        at(WidgetType.CLIMB, 0, 2, 4, 2),
        at(WidgetType.GPS_SIGNAL, 4, 2, 4, 2),
        at(WidgetType.ALTITUDE, 8, 2, 4, 2),
        at(WidgetType.TRIP_COMPUTER, 0, 4, 12, 2),
    )

    /** Every new widget at its smallest, across two pages, to catch anything that crowds. */
    private val smallest = page(
        "SMALLEST",
        at(WidgetType.G_NEEDLE, 0, 0), at(WidgetType.G_RECORDS, 3, 0), at(WidgetType.CORNER_STATS, 6, 0), at(WidgetType.LAST_BEST, 9, 0),
        at(WidgetType.TRACK_MAP, 0, 2), at(WidgetType.LAP_LIST, 3, 2),
        at(WidgetType.GRIP_USED, 6, 2), at(WidgetType.IDEAL_LAP, 8, 2), at(WidgetType.COMPASS_ROSE, 10, 2),
        at(WidgetType.DRIVING_STATE, 6, 4), at(WidgetType.CLOCK, 8, 4), at(WidgetType.SUNSET, 10, 4),
        at(WidgetType.DELTA_BAR, 0, 5), at(WidgetType.SECTORS, 4, 5), at(WidgetType.ODOMETER, 8, 5), at(WidgetType.TRIP, 10, 5),
    )

    private val smallest2 = page(
        "SMALLEST 2",
        at(WidgetType.DRAG_TIMER, 0, 0), at(WidgetType.PERSONAL_BESTS, 3, 0), at(WidgetType.ROLLING_TIMES, 6, 0), at(WidgetType.TRIP_COMPUTER, 9, 0),
        at(WidgetType.ANALOG_SPEEDO, 0, 2), at(WidgetType.SPEED_ARC, 3, 2),
        at(WidgetType.CLIMB, 6, 2), at(WidgetType.GPS_SIGNAL, 8, 2), at(WidgetType.GRIP_USED, 10, 2),
        at(WidgetType.G_NEEDLE, 3, 4), at(WidgetType.IDEAL_LAP, 6, 4), at(WidgetType.COMPASS_ROSE, 8, 4),
        at(WidgetType.DRIVING_STATE, 10, 4), at(WidgetType.CLOCK, 10, 5), at(WidgetType.SUNSET, 0, 5, 3, 1),
    )

    /** TEMPERATURE from big to its smallest, with the rest of the everyday widgets around it. */
    private val tempPage = page(
        "TEMPERATURE",
        at(WidgetType.DEVICE_TEMP, 0, 0, 5, 3),
        at(WidgetType.DEVICE_TEMP, 5, 0, 4, 2),
        at(WidgetType.CLOCK, 9, 0, 3, 2),
        at(WidgetType.DEVICE_TEMP, 5, 2, 3, 2),
        at(WidgetType.DEVICE_TEMP, 8, 2, 2, 1),
        at(WidgetType.DEVICE_TEMP, 10, 2, 2, 2),
        at(WidgetType.SUNSET, 0, 3, 5, 3),
        at(WidgetType.TRIP_COMPUTER, 5, 4, 7, 2),
    )

    /** The head unit's chip sensor. */
    @Test fun widgetsTemperature() = pageShot(Skins.Motorsport, tempPage)
    /** A head unit with a cabin air sensor, in °C. */
    @Test fun widgetsTemperatureCabin() = pageShot(Skins.Endurance, tempPage, units = UnitSystem.METRIC,
        deviceTemp = DeviceTempState(DeviceTemp(22.4, TempSource.CABIN), searched = true))
    /** Parked in the sun: 81 °C on the chip, amber with RUNNING HOT. */
    @Test fun widgetsTemperatureHotRetro() = pageShot(Skins.Retro, tempPage,
        deviceTemp = DeviceTempState(DeviceTemp(81.0, TempSource.CHIP), searched = true))
    /** A cold morning on the battery sensor, below freezing, with a minus sign. */
    @Test fun widgetsTemperatureFrozen() = pageShot(Skins.Gt, tempPage, units = UnitSystem.METRIC,
        deviceTemp = DeviceTempState(DeviceTemp(-6.5, TempSource.BATTERY), searched = true))
    /** A head unit that lets Apex read none of its sensors. */
    @Test fun widgetsTemperatureNoSensor() = pageShot(Skins.Rally, tempPage, night = true, deviceTemp = DeviceTempState(searched = true))
    @Test fun widgetLibraryEverydayTemperature() = pageShot(Skins.Endurance, tempPage, editing = true, library = WidgetCategory.EVERYDAY)

    // ---------------------------------------------------------------- 1.8: gauges that move

    /** When the demo drive does something most: the second, up to mid-lap, where [of] is greatest. */
    private fun momentOf(of: (DashState) -> Double): Double {
        val e = TelemetryEngine().apply { setTrack(drive.track) }
        var best = Double.NEGATIVE_INFINITY
        var at = 0.0
        for (fix in drive.fixes(start, 1_764_345_600_000L)) {
            val second = (fix.elapsedMs - start) / 1000.0
            if (second > midLapSeconds) break
            e.onFix(fix)
            val v = of(stateOf(e))
            if (v > best) { best = v; at = second }
        }
        return at
    }

    private val rightCorner get() = momentOf { it.gInfo.lat }
    private val leftCorner get() = momentOf { -it.gInfo.lat }
    private val hardBraking get() = momentOf { -it.gInfo.lon }
    private val launch get() = momentOf { it.gInfo.lon }

    private val motionPage = page(
        "MOTION",
        at(WidgetType.WEIGHT_SHIFT, 0, 0, 5, 3), at(WidgetType.NEON_ROAD, 5, 0, 7, 3),
        at(WidgetType.LIQUID_G, 0, 3, 3, 3), at(WidgetType.SPOOL, 3, 3, 3, 3), at(WidgetType.BRAKE_GLOW, 6, 3, 3, 3), at(WidgetType.WARP, 9, 3, 3, 3),
    )

    /** Each at its smallest, then stretched wide. */
    private val motionSmall = page(
        "MOTION SMALL",
        at(WidgetType.WEIGHT_SHIFT, 0, 0), at(WidgetType.NEON_ROAD, 3, 0), at(WidgetType.WARP, 6, 0), at(WidgetType.LIQUID_G, 9, 0),
        at(WidgetType.SPOOL, 0, 2), at(WidgetType.BRAKE_GLOW, 2, 2), at(WidgetType.LIQUID_G, 4, 2, 4, 2), at(WidgetType.SPOOL, 8, 2, 4, 2),
        at(WidgetType.BRAKE_GLOW, 0, 4, 5, 2), at(WidgetType.NEON_ROAD, 5, 4, 7, 2),
    )

    private val motionBig = page("MOTION BIG", at(WidgetType.WEIGHT_SHIFT, 0, 0, 7, 6), at(WidgetType.LIQUID_G, 7, 0, 5, 6))
    private val motionWide = page("MOTION WIDE", at(WidgetType.WARP, 0, 0, 12, 3), at(WidgetType.SPOOL, 0, 3, 6, 3), at(WidgetType.BRAKE_GLOW, 6, 3, 6, 3))
    private val roadBig = page("NEON ROAD", at(WidgetType.NEON_ROAD, 0, 0, 12, 6))

    /** The state moved to [minutes] before sunset (after it, if negative), facing [off] degrees to the side of the sun. */
    private fun atSunset(minutes: Int, off: Double): (DashState) -> DashState = { s ->
        val t = Sun.nextEvent(s.utcMs, s.lat!!, s.lon!!)!!.utcMs - minutes * 60_000L
        s.copy(utcMs = t, headingDeg = Sun.azimuthDeg(t, s.lat!!, s.lon!!) + off)
    }

    /** With the clock on the circuit's own time (it's in Utah), or the sun would set at 11 pm. */
    private fun onUtahTime(shot: () -> Unit) {
        val was = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/Denver"))
        try { shot() } finally { TimeZone.setDefault(was) }
    }

    @Test fun motionRightCorner() = pageShot(Skins.Motorsport, motionPage, seconds = rightCorner)
    @Test fun motionLeftCornerRetro() = pageShot(Skins.Retro, motionPage, seconds = leftCorner)
    @Test fun motionBrakingEndurance() = onUtahTime { pageShot(Skins.Endurance, motionPage, seconds = hardBraking, tweak = atSunset(35, -14.0)) }
    @Test fun motionLaunch() = pageShot(Skins.Motorsport, motionPage, seconds = launch)
    @Test fun motionLaunchGt() = pageShot(Skins.Gt, motionPage, seconds = launch)
    @Test fun motionNightRally() = onUtahTime { pageShot(Skins.Rally, motionPage, night = true, tweak = atSunset(-90, 0.0)) }
    /** Before setting off: everything at rest. */
    @Test fun motionParked() = pageShot(Skins.Motorsport, motionPage, seconds = 3.0)
    @Test fun motionIgnition() = pageShot(Skins.Endurance, motionPage, seconds = 3.0, ignition = Ignition(0.9f, 0.36f))
    @Test fun motionSmallest() = pageShot(Skins.Motorsport, motionSmall, seconds = rightCorner)
    @Test fun motionSmallestGt() = pageShot(Skins.Gt, motionSmall, seconds = hardBraking)
    @Test fun motionBig() = pageShot(Skins.Endurance, motionBig, seconds = leftCorner)
    @Test fun motionWideRally() = pageShot(Skins.Rally, motionWide, seconds = launch)
    @Test fun neonRoadBig() = onUtahTime { pageShot(Skins.Gt, roadBig, seconds = leftCorner, tweak = atSunset(8, 12.0)) }

    // ---------------------------------------------------------------- music, back as a widget

    /** Stand-in album art: a dusk gradient with a sun. */
    private fun albumArt(): ImageBitmap {
        val b = android.graphics.Bitmap.createBitmap(160, 160, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, 160f, 0xFF2B1055.toInt(), 0xFFFF6A3D.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 160f, 160f, paint)
        paint.shader = null
        paint.color = 0xFFFFD36E.toInt()
        c.drawCircle(80f, 104f, 34f, paint)
        paint.color = 0xFF14082E.toInt()
        c.drawRect(0f, 112f, 160f, 160f, paint)
        return b.asImageBitmap()
    }

    /** NOW PLAYING from big to its smallest, beside the song and above it. */
    private val musicPage = page(
        "MUSIC",
        at(WidgetType.MUSIC, 0, 0, 5, 4), at(WidgetType.MUSIC, 0, 4, 5, 2),
        at(WidgetType.MUSIC, 5, 0, 4, 3), at(WidgetType.MUSIC, 5, 3, 3, 3),
        at(WidgetType.MUSIC, 9, 0, 3, 2), at(WidgetType.MUSIC, 9, 2, 3, 4),
    )

    @Test fun music() = pageShot(Skins.Motorsport, musicPage, song = NowPlaying("Night Run", "Coastline Drive", "Spotify", albumArt(), playing = true))
    /** Paused, with a long title, artist and player name, and no artwork. */
    @Test fun musicLongNamesGt() = pageShot(Skins.Gt, musicPage,
        song = NowPlaying("The Unreasonably Long Road Home (Extended Midnight Version)", "The Coastline Drive Orchestra", "YouTube Music", null, playing = false))
    /** Before notification access: ALLOW in the title row, and buttons that work anyway. */
    @Test fun musicNotAllowedRetro() = pageShot(Skins.Retro, musicPage, musicAccess = false)
    @Test fun musicNothingPlayingRally() = pageShot(Skins.Rally, musicPage)
    @Test fun musicNightEndurance() = pageShot(Skins.Endurance, musicPage, night = true, song = NowPlaying("Night Run", "Coastline Drive", "Spotify", albumArt(), playing = true))
    /** Where ALTITUDE was on DRIVE, as it was from 1.3 to 1.5. */
    @Test fun driveMusic() = pageShot(Skins.Motorsport, CustomLayouts.drive().let { d ->
        d.copy(widgets = d.widgets.map { if (it.type == WidgetType.ALTITUDE) it.copy(type = WidgetType.MUSIC) else it })
    }, song = NowPlaying("Night Run", "Coastline Drive", "Spotify", albumArt(), playing = true))

    // ---------------------------------------------------------------- Android Auto

    private val headUnitApps = listOf(
        "CarPlay & Android Auto", "Bluetooth", "Calculator", "Camera", "Chrome", "Files", "Maps", "Music", "Play Store", "Radio", "Settings", "Spotify", "Video",
    ).map { InstalledApp("com.maker.${it.filter(Char::isLetter).lowercase()}/.Main", it) }

    private fun autoShot(skin: Skin, overlay: @Composable () -> Unit) = pageShot(skin, CustomLayouts.drive(), over = overlay)

    /** Tapping AUTO for the first time: which app, then about the strip. */
    @Test fun autoPick() = autoShot(Skins.Motorsport) { AutoAppPicker(headUnitApps, null, onPick = {}, onDismiss = {}) }
    @Test fun autoPickRally() = autoShot(Skins.Rally) { AutoAppPicker(headUnitApps, headUnitApps[0].component, onPick = {}, onDismiss = {}) }
    @Test fun autoStripOffer() = autoShot(Skins.Motorsport) { StripOffer(onAllow = {}, onSkip = {}) }
    @Test fun autoStripOfferGt() = autoShot(Skins.Gt) { StripOffer(onAllow = {}, onSkip = {}) }

    /** The strip over another app, which is stood in for by a plain screen. */
    private fun stripShot(skin: Skin, seconds: Double, large: Boolean = false, night: Boolean = false, units: UnitSystem = UnitSystem.IMPERIAL) {
        val s = stateOf(engineAt(seconds, withTrack = false))
        paparazzi.snapshot {
            Box(Modifier.fillMaxSize().background(Color(0xFF22303C))) {
                ApexOverlayTheme(night = false, skin = Skins.Motorsport, large = false) {
                    DText("THE HEAD UNIT'S ANDROID AUTO", 36f, Modifier.align(Alignment.Center), color = Color(0xFF6C8AA3))
                }
                Box(Modifier.align(Alignment.TopCenter)) { ApexOverlayTheme(night, skin, large) { ApexStrip(s, units, hold = true) } }
            }
        }
    }

    @Test fun strip() = stripShot(Skins.Motorsport, midLapSeconds)
    @Test fun stripBrakingRally() = stripShot(Skins.Rally, hardBraking)
    @Test fun stripLargeGt() = stripShot(Skins.Gt, rightCorner, large = true)
    @Test fun stripRetroMetric() = stripShot(Skins.Retro, launch, units = UnitSystem.METRIC)
    @Test fun stripNightEndurance() = stripShot(Skins.Endurance, leftCorner, night = true)
    @Test fun stripParked() = stripShot(Skins.Motorsport, 3.0)

    @Test fun setupAndroidAuto() {
        val e = engineAt(30.0, withTrack = false)
        val s = stateOf(e)
        paparazzi.snapshot { Frame(Tab.SETUP, s, e.lastFix!!.elapsedMs) {
            SetupScreen(AppSettings(autoApp = AutoApp(headUnitApps[0].component, headUnitApps[0].name)), s, imuAvailable = false, tracks = emptyList(), driveCount = 12,
                storageBytes = 3_400_000, version = "3.0.0", actions = SetupActions({}, {}, {}, {}, {}, {}), scroll = ScrollState(600))
        } }
    }

    /** Wide, short panels, where a number could fill the height: the lines under it must stay whole. */
    private val widePage = page(
        "WIDE",
        at(WidgetType.LAP, 0, 0, 12, 2),
        at(WidgetType.G_RECORDS, 0, 2, 12, 2),
        at(WidgetType.LAST_CORNER, 0, 4, 6, 2), at(WidgetType.DRAG_TIMER, 6, 4, 6, 2),
    )

    private val widePage2 = page(
        "WIDE 2",
        at(WidgetType.TOTAL_G, 0, 0, 6, 2), at(WidgetType.LAST_BRAKE, 6, 0, 6, 2),
        at(WidgetType.GPS_SIGNAL, 0, 2, 6, 2), at(WidgetType.CLIMB, 6, 2, 6, 2),
        at(WidgetType.SUNSET, 0, 4, 6, 2), at(WidgetType.DEVICE_TEMP, 6, 4, 6, 2),
    )

    @Test fun widgetsWide() = pageShot(Skins.Motorsport, widePage)
    @Test fun widgetsWide2Rally() = pageShot(Skins.Rally, widePage2)

    @Test fun widgetsG() = pageShot(Skins.Motorsport, gPage)
    @Test fun widgetsGRetro() = pageShot(Skins.Retro, gPage)
    @Test fun widgetsTrack() = pageShot(Skins.Motorsport, trackPage)
    @Test fun widgetsTrackRally() = pageShot(Skins.Rally, trackPage)
    @Test fun widgetsGauges() = pageShot(Skins.Gt, gaugesPage)
    @Test fun widgetsGaugesMetric() = pageShot(Skins.Motorsport, gaugesPage, units = UnitSystem.METRIC)
    /** Part way through the start-up sweep: the speedo needle, LED arc and compass card swing round. */
    @Test fun widgetsGaugesIgnition() = pageShot(Skins.Motorsport, gaugesPage, ignition = Ignition(0.8f, 0.3f))
    @Test fun widgetsEveryday() = pageShot(Skins.Rally, everydayPage)
    @Test fun widgetsEverydayNight() = pageShot(Skins.Motorsport, everydayPage, night = true)
    @Test fun widgetsSmallest() = pageShot(Skins.Motorsport, smallest)
    @Test fun widgetsSmallestGt() = pageShot(Skins.Gt, smallest)
    @Test fun widgetsSmallest2() = pageShot(Skins.Motorsport, smallest2)
    @Test fun widgetsSmallest2Retro() = pageShot(Skins.Retro, smallest2)
    @Test fun widgetLibraryTrack() = pageShot(Skins.Motorsport, trackPage, editing = true, library = WidgetCategory.TRACK)
    @Test fun widgetLibraryTimers() = pageShot(Skins.Gt, gaugesPage, editing = true, library = WidgetCategory.TIMERS)
    @Test fun widgetLibraryGauges() = pageShot(Skins.Motorsport, gaugesPage, editing = true, library = WidgetCategory.GAUGES)
    @Test fun widgetLibraryEveryday() = pageShot(Skins.Rally, everydayPage, editing = true, library = WidgetCategory.EVERYDAY)

    // ---------------------------------------------------------------- 1.4: drive profiles

    /** Holding DRIVE: the profile menu over the dash, every page with an EDIT button. */
    private fun profileMenuShot(skin: Skin, current: String) = pageShot(skin, CustomLayouts.default(current)!!, menu = true)

    @Test fun profileMenu() = profileMenuShot(Skins.Motorsport, DriveProfiles.DRIVE)
    @Test fun profileMenuGt() = profileMenuShot(Skins.Gt, DriveProfiles.G_FORCE)
    @Test fun profileMenuRetro() = profileMenuShot(Skins.Retro, DriveProfiles.DRIVE)

    /** Just switched to G-FORCE: the name flashes up over the new page. */
    private fun profileFlashShot(skin: Skin) = pageShot(skin, CustomLayouts.gForce(), flash = true)

    @Test fun profileFlash() = profileFlashShot(Skins.Motorsport)
    @Test fun profileFlashRally() = profileFlashShot(Skins.Rally)

    /** The DRIVE page as it starts: since 2.0 a page of widgets like any other. */
    private fun driveShot(skin: Skin, night: Boolean = false, ignition: Ignition = Ignition.OFF) =
        pageShot(skin, CustomLayouts.drive(), night = night, ignition = ignition)

    // ---------------------------------------------------------------- 2.0: every page can be edited

    /** Editing DRIVE: its LED strip stays, and LEDS shows it's on. */
    @Test fun driveEditing() = pageShot(Skins.Motorsport, CustomLayouts.drive(), editing = true, selected = 2)

    /** DRIVE with its LED strip off and the trip widgets gone: the grid fills the page and shows where they were. */
    @Test fun driveEditingNoLeds() = pageShot(Skins.Endurance, CustomLayouts.drive().let { d ->
        d.copy(leds = false, widgets = d.widgets.filter { it.type != WidgetType.TRIP && it.type != WidgetType.DRIVE_TIME })
    }, editing = true, selected = 1)

    /** Location access turned down: SPEED says so and offers to ask again, as the DRIVE screen did. */
    @Test fun driveNoGpsAccess() = pageShot(Skins.Motorsport, CustomLayouts.drive(), seconds = 3.0) {
        it.copy(gps = it.gps.copy(status = GpsStatus.NO_PERMISSION, hz = 0.0))
    }

    // ---------------------------------------------------------------- 1.3: skins and the start-up sweep

    @Test fun driveRetro() = driveShot(Skins.Retro)
    @Test fun driveRetroNight() = driveShot(Skins.Retro, night = true)
    @Test fun gForceRetro() = gShot(Skins.Retro)
    @Test fun drivingRetro() = drivingShot(Skins.Retro)
    @Test fun trackRetro() = trackShot(Skins.Retro)

    /** Part way through the start-up sweep: LEDs, speed, G readouts and the G dot running up. */
    @Test fun driveIgnition() = driveShot(Skins.Motorsport, ignition = Ignition(0.8f, 0.3f))

    /** At the top of the sweep on Retro every segment lights, like a digital dash's lamp test. */
    @Test fun driveRetroIgnition() = driveShot(Skins.Retro, ignition = Ignition(1f, 0.47f))

    // ---------------------------------------------------------------- 1.3: corners, compare, records

    /** Five laps of the demo circuit (the third includes the stop between blocks, so it's slow). */
    private fun richReplay(): Pair<ReplayModel, TelemetryEngine> {
        val seconds = DemoDrive.HOLD_S + drive.plan(0).duration + DemoDrive.HOLD_S + drive.crossingTimes(1)[2] + 3
        val e = engineAt(seconds, withTrack = true)
        val dyn = GpsDynamics()
        val samples = e.sessionFixes.map { Sample(it, dyn.update(it), false) }
        val meta = SessionMeta("demo", samples.first().fix.utcMs, samples.last().fix.utcMs, e.tripInfo().distanceM, e.tripInfo().movingMs,
            e.tripInfo().durationMs, e.tripInfo().maxSpeedMps, e.peakG().combined, "demo-circuit", "DEMO CIRCUIT", e.laps, e.bestLapMs,
            e.sessionPerf, samples.size, 1.0, demo = true)
        return ReplayModel.build(meta, samples, e.track) to e
    }

    private fun analysisShot(view: ReplayView, skin: Skin) {
        val (model, e) = richReplay()
        val s = stateOf(e)
        val lap = when (view) {
            ReplayView.COMPARE -> compareLap(model, 1)!!
            else -> model.bestLap!!
        }
        val r = model.lapRanges[lap]
        paparazzi.snapshot { Frame(Tab.LOG, s, e.lastFix!!.elapsedMs, skin = skin) {
            SessionDetailContent(model, UnitSystem.IMPERIAL, {}, {}, {}, { _, _ -> }, initialLap = if (view == ReplayView.COMPARE) 1 else null,
                initialIndex = r.first + (r.last - r.first) * 3 / 5, initialView = view)
        } }
    }

    @Test fun replayCorners() = analysisShot(ReplayView.CORNERS, Skins.Motorsport)
    @Test fun replayCornersRally() = analysisShot(ReplayView.CORNERS, Skins.Rally)
    @Test fun replayCompare() = analysisShot(ReplayView.COMPARE, Skins.Motorsport)
    @Test fun replayCompareGt() = analysisShot(ReplayView.COMPARE, Skins.Gt)

    /** Three "drives" cut from the demo session, so the grip shape visibly grows from the first to the latest. */
    private fun recordsShot(skin: Skin) {
        val (model, e) = richReplay()
        val s = stateOf(e)
        val day = 86_400_000L
        val all = model.samples
        val summaries = listOf(0.3 to 0L, 0.6 to 9L, 1.0 to 23L).map { (frac, days) ->
            val n = (all.size * frac).toInt()
            val meta = model.meta.copy(id = "d$days", startUtc = model.meta.startUtc - (23 - days) * day, demo = false,
                perf = if (frac < 1.0) emptyList() else model.meta.perf)
            DriveSummary.of(meta, all.take(n))
        }
        val records = Records.of(summaries)
        paparazzi.snapshot { Frame(Tab.LOG, s, e.lastFix!!.elapsedMs, skin = skin) {
            LogScreen(emptyList(), UnitSystem.IMPERIAL, records, showRecords = true) {}
        } }
    }

    @Test fun records() = recordsShot(Skins.Motorsport)
    @Test fun recordsRally() = recordsShot(Skins.Rally)
    @Test fun recordsRetro() = recordsShot(Skins.Retro)

    @Test fun setupRetro() {
        val e = engineAt(30.0, withTrack = false)
        val s = stateOf(e)
        val actions = SetupActions({}, {}, {}, {}, {}, {})
        paparazzi.snapshot { Frame(Tab.SETUP, s, e.lastFix!!.elapsedMs, skin = Skins.Retro) {
            SetupScreen(AppSettings(demo = true, skin = com.apexdash.data.SkinId.RETRO), s, imuAvailable = false, tracks = emptyList(),
                driveCount = 12, storageBytes = 3_400_000, version = "1.3.0", actions = actions)
        } }
    }

    private fun gShot(skin: Skin, night: Boolean = false) = pageShot(skin, CustomLayouts.gForce(), night = night)

    private fun trackShot(skin: Skin, trackRed: Boolean = true) {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        paparazzi.snapshot { Frame(Tab.TRACK, s, e.lastFix!!.elapsedMs + 400, skin = skin, trackMode = trackRed) {
            TrackScreen(s, e.mapModel(), MutableStateFlow(e.lastFix!!.elapsedMs + 400), UnitSystem.IMPERIAL, emptyList(), {}, { _, _ -> }, {}, {})
        } }
    }

    private fun drivingShot(skin: Skin) = pageShot(skin, CustomLayouts.metrics())

    @Test fun driving() = drivingShot(Skins.Motorsport)
    @Test fun drivingRally() = drivingShot(Skins.Rally)
    @Test fun drivingGt() = drivingShot(Skins.Gt)

    /** A replay with an Accessport log attached (synthesised from the simulator: boost, RPM, gear, temps, knock). */
    private fun replayShot(skin: Skin, withAp: Boolean) {
        val e = engineAt(DemoDrive.HOLD_S + crossings[2] + 3, withTrack = true)
        val s = stateOf(e)
        val dyn = GpsDynamics()
        val samples = e.sessionFixes.map { Sample(it, dyn.update(it), false) }
        val meta = SessionMeta("demo", samples.first().fix.utcMs, samples.last().fix.utcMs, e.tripInfo().distanceM, e.tripInfo().movingMs,
            e.tripInfo().durationMs, e.tripInfo().maxSpeedMps, e.peakG().combined, "demo-circuit", "DEMO CIRCUIT", e.laps, e.bestLapMs,
            e.sessionPerf, samples.size, 1.0, demo = true, apLog = if (withAp) "datalog7.csv" else null)
        val ap = if (withAp) syntheticAp((samples.last().fix.elapsedMs - samples.first().fix.elapsedMs) / 1000.0) else null
        val model = ReplayModel.build(meta, samples, e.track, ap)
        val lapRange = model.lapRanges[1]
        paparazzi.snapshot { Frame(Tab.LOG, s, e.lastFix!!.elapsedMs, skin = skin) {
            SessionDetailContent(model, UnitSystem.IMPERIAL, {}, {}, {}, { _, _ -> }, initialLap = 1, initialIndex = lapRange.first + (lapRange.last - lapRange.first) * 2 / 5)
        } }
    }

    @Test fun replayAccessport() = replayShot(Skins.Motorsport, withAp = true)
    @Test fun replayGt() = replayShot(Skins.Gt, withAp = false)

    /** What an Accessport log of the demo drive could look like: 10 Hz, rough WRX gearing and boost. */
    private fun syntheticAp(seconds: Double): ApOverlay {
        val ratios = doubleArrayOf(3.454, 1.947, 1.296, 0.972, 0.738)
        val speeds = DemoDrive(rateHz = 10.0, noise = false).fixes(0L, 0L).takeWhile { it.elapsedMs <= seconds * 1000 }.map { it.speedMps ?: 0.0 }.toList()
        val n = speeds.size
        val t = FloatArray(n) { it * 0.1f }
        val gear = FloatArray(n)
        val rpm = FloatArray(n)
        val thr = FloatArray(n)
        val boost = FloatArray(n)
        val knock = FloatArray(n)
        for (i in 0 until n) {
            val v = speeds[i]
            val a = if (i > 0) (v - speeds[i - 1]) / 0.1 else 0.0
            val g = when {
                v < 13 -> 1
                v < 21 -> 2
                v < 30 -> 3
                v < 39 -> 4
                else -> 5
            }
            gear[i] = g.toFloat()
            rpm[i] = (850 + v / 1.98 * 60 * ratios[g - 1] * 3.9).toFloat().coerceAtMost(7100f)
            thr[i] = when {
                a > 0.6 -> 100f
                a > -0.6 -> 22f
                else -> 0f
            }
            boost[i] = if (thr[i] > 90f) (rpm[i] / 300f).coerceAtMost(19.5f) - 2f else -10.5f
            knock[i] = if (rpm[i] > 5600f && thr[i] > 90f) -1.41f else 0f
        }
        val channels = listOf(
            ApChannel("Boost", "psi", boost),
            ApChannel("Coolant Temp", "F", FloatArray(n) { 192f }),
            ApChannel("Dyn Adv Mult", "DAM", FloatArray(n) { 1f }),
            ApChannel("Feedback Knock", "°", knock),
            ApChannel("Gear Position", "Gear", gear),
            ApChannel("Intake Temp", "F", FloatArray(n) { 96f }),
            ApChannel("RPM", "RPM", rpm),
            ApChannel("Throttle Pos", "%", thr),
            ApChannel("Vehicle Speed", "mph", FloatArray(n) { (speeds[it] * 2.23694).toFloat() }),
        )
        return ApOverlay(ApLog(t, channels), ApImport("datalog7.csv", 0.0, 1.0, 0.3, 0L))
    }

    @Test fun drive() = driveShot(Skins.Motorsport)
    @Test fun driveNight() = driveShot(Skins.Motorsport, night = true)
    @Test fun driveRally() = driveShot(Skins.Rally)
    @Test fun driveGt() = driveShot(Skins.Gt)
    @Test fun driveGtNight() = driveShot(Skins.Gt, night = true)

    @Test fun gForce() = gShot(Skins.Motorsport)
    @Test fun gForceRally() = gShot(Skins.Rally)
    @Test fun gForceGt() = gShot(Skins.Gt)
    @Test fun gForceNight() = gShot(Skins.Motorsport, night = true)

    /** Mid-way through the red sweep that plays when the Track screen opens. */
    @Test fun trackModeSweep() {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        paparazzi.snapshot {
            Box {
                Frame(Tab.TRACK, s, e.lastFix!!.elapsedMs + 400) {
                    TrackScreen(s, e.mapModel(), MutableStateFlow(e.lastFix!!.elapsedMs + 400), UnitSystem.IMPERIAL, emptyList(), {}, { _, _ -> }, {}, {})
                }
                SweepOverlay({ 0.45f }, night = false)
            }
        }
    }

    @Test fun trackRally() = trackShot(Skins.Rally)
    @Test fun trackGt() = trackShot(Skins.Gt)

    @Test fun timersRally() = timersShot(Skins.Rally)

    private fun timersShot(skin: Skin) {
        val e = engineAt(DemoDrive.HOLD_S + 40, withTrack = false)
        val s = stateOf(e)
        val book = perfOf(e)
        paparazzi.snapshot { Frame(Tab.TIMERS, s, e.lastFix!!.elapsedMs, skin = skin) {
            TimersScreen(s, book, UnitSystem.IMPERIAL, MutableStateFlow(e.lastFix!!.elapsedMs), rollout = false)
        } }
    }

    // ---------------------------------------------------------------- 1.7: the ENDURANCE skin

    @Test fun driveEndurance() = driveShot(Skins.Endurance)
    @Test fun driveEnduranceNight() = driveShot(Skins.Endurance, night = true)
    /** Part way through the start-up sweep. */
    @Test fun driveEnduranceIgnition() = driveShot(Skins.Endurance, ignition = Ignition(0.8f, 0.3f))
    @Test fun gForceEndurance() = gShot(Skins.Endurance)
    @Test fun drivingEndurance() = drivingShot(Skins.Endurance)
    /** TRACK in track mode: the painted rail turns race red with a white stripe. */
    @Test fun trackEndurance() = trackShot(Skins.Endurance)
    /** TRACK in the skin's own colours: the lap number in its ivory roundel. */
    @Test fun trackEnduranceSkinColors() = trackShot(Skins.Endurance, trackRed = false)
    @Test fun timersEndurance() = timersShot(Skins.Endurance)
    @Test fun recordsEndurance() = recordsShot(Skins.Endurance)
    @Test fun profileMenuEndurance() = profileMenuShot(Skins.Endurance, DriveProfiles.DRIVE)
    @Test fun customEditingEndurance() = customShot(Skins.Endurance, CustomLayouts.TRACK, editing = true, selected = 2)
    @Test fun widgetsGaugesEndurance() = pageShot(Skins.Endurance, gaugesPage)

    @Test fun setupEndurance() {
        val e = engineAt(30.0, withTrack = false)
        val s = stateOf(e)
        val actions = SetupActions({}, {}, {}, {}, {}, {})
        paparazzi.snapshot { Frame(Tab.SETUP, s, e.lastFix!!.elapsedMs, skin = Skins.Endurance) {
            SetupScreen(AppSettings(demo = true, skin = com.apexdash.data.SkinId.ENDURANCE), s, imuAvailable = false, tracks = emptyList(),
                driveCount = 12, storageBytes = 3_400_000, version = "1.7.0", actions = actions)
        } }
    }

    @Test fun gForce1024x600() {
        paparazzi.unsafeUpdateConfig(deviceConfig = headUnit(1024, 600))
        gShot(Skins.Gt)
    }

    @Test fun track() = trackShot(Skins.Motorsport)

    @Test fun trackWithLapBanner() {
        val e = engineAt(DemoDrive.HOLD_S + crossings[2] + 3, withTrack = true)
        val s = stateOf(e)
        val lap = e.laps.last()
        val banner = Banner(1, "LAP ${lap.number}", com.apexdash.core.Fmt.lapTime(lap.timeMs), "SESSION BEST", Banner.Tone.GOOD)
        paparazzi.snapshot { Frame(Tab.TRACK, s, e.lastFix!!.elapsedMs, banner) {
            TrackScreen(s, e.mapModel(), MutableStateFlow(e.lastFix!!.elapsedMs), UnitSystem.IMPERIAL, emptyList(), {}, { _, _ -> }, {}, {})
        } }
    }

    @Test fun trackNoLineYet() {
        val e = engineAt(DemoDrive.HOLD_S + 120, withTrack = false)
        val s = stateOf(e)
        paparazzi.snapshot { Frame(Tab.TRACK, s, e.lastFix!!.elapsedMs) {
            TrackScreen(s, e.mapModel(), MutableStateFlow(e.lastFix!!.elapsedMs), UnitSystem.IMPERIAL, emptyList(), {}, { _, _ -> }, {}, {})
        } }
    }

    @Test fun timers() {
        val e = engineAt(DemoDrive.HOLD_S + 40, withTrack = false)
        val s = stateOf(e)
        val book = perfOf(e)
        paparazzi.snapshot { Frame(Tab.TIMERS, s, e.lastFix!!.elapsedMs) {
            TimersScreen(s, book, UnitSystem.IMPERIAL, MutableStateFlow(e.lastFix!!.elapsedMs), rollout = false)
        } }
    }

    @Test fun log() {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        val day = 1_764_345_600_000L
        val sessions = listOf(
            SessionMeta("a", day + 15 * 3_600_000L, day + 16 * 3_600_000L, 18_400.0, 2_900_000, 3_400_000, 46.0, 1.02, "demo-circuit", "DEMO CIRCUIT", e.laps, e.bestLapMs, e.sessionPerf, 3400, 1.0, demo = true),
            SessionMeta("b", day + 8 * 3_600_000L + 1_260_000, day + 9 * 3_600_000L, 37_650.0, 2_340_000, 2_540_000, 34.8, 0.48, samples = 2540, gpsHz = 1.0),
            SessionMeta("c", day - 86_400_000L + 17 * 3_600_000L, day - 86_400_000L + 18 * 3_600_000L, 12_100.0, 1_250_000, 1_620_000, 29.1, 0.39, samples = 1620, gpsHz = 1.0),
        )
        paparazzi.snapshot { Frame(Tab.LOG, s, e.lastFix!!.elapsedMs) {
            LogScreen(sessions, UnitSystem.IMPERIAL) {}
        } }
    }

    @Test fun replay() {
        val e = engineAt(DemoDrive.HOLD_S + crossings[2] + 3, withTrack = true)
        val s = stateOf(e)
        val dyn = GpsDynamics()
        val samples = e.sessionFixes.map { Sample(it, dyn.update(it), false) }
        val meta = SessionMeta("demo", samples.first().fix.utcMs, samples.last().fix.utcMs, e.tripInfo().distanceM, e.tripInfo().movingMs,
            e.tripInfo().durationMs, e.tripInfo().maxSpeedMps, e.peakG().combined, "demo-circuit", "DEMO CIRCUIT", e.laps, e.bestLapMs,
            e.sessionPerf, samples.size, 1.0, demo = true)
        val model = ReplayModel.build(meta, samples, e.track)
        val lapRange = model.lapRanges[1]
        paparazzi.snapshot { Frame(Tab.LOG, s, e.lastFix!!.elapsedMs) {
            SessionDetailContent(model, UnitSystem.IMPERIAL, {}, {}, {}, { _, _ -> }, initialLap = 1, initialIndex = lapRange.first + (lapRange.last - lapRange.first) * 2 / 5)
        } }
    }

    @Test fun setup() {
        val e = engineAt(30.0, withTrack = false)
        val s = stateOf(e)
        val actions = SetupActions({}, {}, {}, {}, {}, {})
        paparazzi.snapshot { Frame(Tab.SETUP, s, e.lastFix!!.elapsedMs) {
            SetupScreen(AppSettings(demo = true), s, imuAvailable = false, tracks = emptyList(), driveCount = 12, storageBytes = 3_400_000, version = "1.1.0", actions = actions)
        } }
    }

    @Test fun setupGt() {
        val e = engineAt(30.0, withTrack = false)
        val s = stateOf(e)
        val actions = SetupActions({}, {}, {}, {}, {}, {})
        paparazzi.snapshot { Frame(Tab.SETUP, s, e.lastFix!!.elapsedMs, skin = Skins.Gt) {
            SetupScreen(AppSettings(demo = true, skin = com.apexdash.data.SkinId.GT), s, imuAvailable = false, tracks = emptyList(),
                driveCount = 12, storageBytes = 3_400_000, version = "1.1.0", actions = actions)
        } }
    }

    @Test fun logGt() {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        val day = 1_764_345_600_000L
        val sessions = listOf(
            SessionMeta("a", day + 15 * 3_600_000L, day + 16 * 3_600_000L, 18_400.0, 2_900_000, 3_400_000, 46.0, 1.02, "demo-circuit", "DEMO CIRCUIT", e.laps, e.bestLapMs, e.sessionPerf, 3400, 1.0, demo = true),
            SessionMeta("b", day + 8 * 3_600_000L + 1_260_000, day + 9 * 3_600_000L, 37_650.0, 2_340_000, 2_540_000, 34.8, 0.48, samples = 2540, gpsHz = 1.0),
        )
        paparazzi.snapshot { Frame(Tab.LOG, s, e.lastFix!!.elapsedMs, skin = Skins.Gt) {
            LogScreen(sessions, UnitSystem.IMPERIAL) {}
        } }
    }

    @Test fun drive1024x600() {
        paparazzi.unsafeUpdateConfig(deviceConfig = headUnit(1024, 600))
        driveShot(Skins.Motorsport)
    }

    @Test fun track1024x600() {
        paparazzi.unsafeUpdateConfig(deviceConfig = headUnit(1024, 600))
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        paparazzi.snapshot { Frame(Tab.TRACK, s, e.lastFix!!.elapsedMs + 400) {
            TrackScreen(s, e.mapModel(), MutableStateFlow(e.lastFix!!.elapsedMs + 400), UnitSystem.IMPERIAL, emptyList(), {}, { _, _ -> }, {}, {})
        } }
    }

    private companion object {
        fun headUnit(w: Int, h: Int) = DeviceConfig.PIXEL_5.copy(
            screenWidth = w,
            screenHeight = h,
            xdpi = 160,
            ydpi = 160,
            density = Density.MEDIUM,
            orientation = ScreenOrientation.LANDSCAPE,
            softButtons = false,
        )
    }
}
