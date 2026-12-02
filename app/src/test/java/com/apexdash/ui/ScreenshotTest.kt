package com.apexdash.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.runtime.Composable
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.GpsInfo
import com.apexdash.core.engine.GpsStatus
import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.model.SessionMeta
import com.apexdash.core.physics.GpsDynamics
import com.apexdash.core.sim.DemoDrive
import com.apexdash.core.storage.Sample
import com.apexdash.data.AppSettings
import com.apexdash.data.LedMode
import com.apexdash.data.PerfBook
import com.apexdash.service.Banner
import com.apexdash.ui.screens.DashScaffold
import com.apexdash.core.aplog.ApChannel
import com.apexdash.core.aplog.ApImport
import com.apexdash.core.aplog.ApLog
import com.apexdash.core.aplog.ApOverlay
import com.apexdash.ui.screens.DriveScreen
import com.apexdash.ui.screens.DrivingScreen
import com.apexdash.ui.screens.GScreen
import com.apexdash.ui.screens.LogScreen
import com.apexdash.ui.screens.SessionDetailContent
import com.apexdash.ui.screens.SetupActions
import com.apexdash.ui.screens.SetupScreen
import com.apexdash.ui.screens.Tab
import com.apexdash.ui.screens.TimersScreen
import com.apexdash.ui.screens.TrackScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.apexdash.core.analysis.DriveSummary
import com.apexdash.core.analysis.Records
import com.apexdash.service.NowPlaying
import androidx.compose.foundation.layout.ColumnScope
import com.apexdash.data.CustomLayouts
import com.apexdash.data.DriveProfiles
import com.apexdash.ui.screens.CustomProfilePage
import com.apexdash.ui.screens.EditRail
import com.apexdash.ui.screens.MusicUi
import com.apexdash.ui.screens.WidgetContext
import com.apexdash.ui.screens.WidgetLibrary
import com.apexdash.ui.screens.ProfileFlash
import com.apexdash.ui.screens.ProfileMenu
import com.apexdash.ui.screens.ReplayView
import com.apexdash.ui.screens.compareLap
import com.apexdash.ui.theme.ApexTheme
import com.apexdash.ui.theme.Ignition
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.Skin
import com.apexdash.ui.theme.SweepOverlay
import com.apexdash.ui.theme.Skins
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test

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

    private fun engineAt(seconds: Double, withTrack: Boolean): TelemetryEngine {
        val e = TelemetryEngine()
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
        content: @Composable () -> Unit,
    ) {
        ApexTheme(night = night, skin = skin, trackMode = tab == Tab.TRACK) {
            CompositionLocalProvider(LocalIgnition provides ignition) {
                DashScaffold(
                    tab = tab, onTab = {}, state = state, clock = MutableStateFlow(clockMs), banner = banner, message = null,
                    driveDots = if (tab == Tab.DRIVE) allProfiles.size to profileIndex else null,
                    overlay = overlay, railContent = railContent, content = content,
                )
            }
        }
    }

    private val allProfiles = DriveProfiles.all(DriveProfiles.defaultOrder)

    // ---------------------------------------------------------------- 1.5: custom profiles

    /** A custom profile, optionally in edit mode (with [selected] picked) or with the widget picker open. */
    private fun customShot(
        skin: Skin,
        id: String,
        editing: Boolean = false,
        selected: Int? = null,
        library: Boolean = false,
        change: (com.apexdash.data.CustomProfile) -> com.apexdash.data.CustomProfile = { it },
    ) {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        val clock = MutableStateFlow(e.lastFix!!.elapsedMs + 400)
        val ctx = WidgetContext(s, UnitSystem.IMPERIAL, true, clock, music(), LedMode.G_LOAD, 67.0) {}
        val profile = change(CustomLayouts.default(id)!!)
        val rail: (@Composable ColumnScope.() -> Unit)? = if (!editing) null else {
            { EditRail(profile.name, canUndo = true, onAdd = {}, onUndo = {}, onRename = {}, onReset = {}, onDone = {}) }
        }
        paparazzi.snapshot {
            Frame(Tab.DRIVE, s, e.lastFix!!.elapsedMs, skin = skin, profileIndex = DriveProfiles.indexOf(allProfiles, id), railContent = rail,
                overlay = { if (library) WidgetLibrary(ctx, onPick = {}, onClose = {}) }) {
                CustomProfilePage(profile, ctx, editing, selected, onSelect = {}, onLayout = {}, onHold = {})
            }
        }
    }

    @Test fun customTrack() = customShot(Skins.Motorsport, CustomLayouts.TRACK)
    @Test fun customTrackRetro() = customShot(Skins.Retro, CustomLayouts.TRACK)
    @Test fun customCruiseGt() = customShot(Skins.Gt, CustomLayouts.CRUISE)
    /** Editing with the last-corner widget removed, so the grid shows in the free space. */
    @Test fun customEditing() = customShot(Skins.Motorsport, CustomLayouts.TRACK, editing = true, selected = 4) { p ->
        p.copy(widgets = p.widgets.filter { it.id != 5 })
    }
    @Test fun customEditingRally() = customShot(Skins.Rally, CustomLayouts.CRUISE, editing = true, selected = 2)
    @Test fun widgetLibrary() = customShot(Skins.Motorsport, CustomLayouts.TRACK, editing = true, library = true)

    // ---------------------------------------------------------------- 1.4: drive profiles

    /** Holding DRIVE: the profile menu over the dash. */
    private fun profileMenuShot(skin: Skin, current: String) {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        val index = DriveProfiles.indexOf(allProfiles, current)
        paparazzi.snapshot {
            Frame(Tab.DRIVE, s, e.lastFix!!.elapsedMs, skin = skin, profileIndex = index, overlay = {
                ProfileMenu(allProfiles, current, swipe = true, onPick = {}, onDismiss = {}, custom = CustomLayouts.defaults(), onEdit = {})
            }) {
                when (current) {
                    DriveProfiles.G_FORCE -> GScreen(s, UnitSystem.IMPERIAL, MutableStateFlow(e.lastFix!!.elapsedMs), hold = true) {}
                    else -> DriveScreen(s, UnitSystem.IMPERIAL, LedMode.G_LOAD, 67.0, gHold = true, onRequestPermission = {}, music = music())
                }
            }
        }
    }

    @Test fun profileMenu() = profileMenuShot(Skins.Motorsport, DriveProfiles.DRIVE)
    @Test fun profileMenuGt() = profileMenuShot(Skins.Gt, DriveProfiles.G_FORCE)
    @Test fun profileMenuRetro() = profileMenuShot(Skins.Retro, DriveProfiles.DRIVE)

    /** Just switched to G-FORCE: the name flashes up over the new page. */
    private fun profileFlashShot(skin: Skin) {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        paparazzi.snapshot {
            Frame(Tab.DRIVE, s, e.lastFix!!.elapsedMs, skin = skin, profileIndex = 1) {
                Box {
                    GScreen(s, UnitSystem.IMPERIAL, MutableStateFlow(e.lastFix!!.elapsedMs), hold = true) {}
                    ProfileFlash(0, "G-FORCE", allProfiles.size, 1, forceVisible = true)
                }
            }
        }
    }

    @Test fun profileFlash() = profileFlashShot(Skins.Motorsport)
    @Test fun profileFlashRally() = profileFlashShot(Skins.Rally)

    private fun driveShot(skin: Skin, night: Boolean = false, music: MusicUi? = null, ignition: Ignition = Ignition.OFF) {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        paparazzi.snapshot { Frame(Tab.DRIVE, s, e.lastFix!!.elapsedMs, skin = skin, night = night, ignition = ignition) {
            DriveScreen(s, UnitSystem.IMPERIAL, LedMode.G_LOAD, 67.0, gHold = true, onRequestPermission = {}, music = music)
        } }
    }

    // ---------------------------------------------------------------- 1.3: skins, sweep, music

    @Test fun driveRetro() = driveShot(Skins.Retro)
    @Test fun driveRetroNight() = driveShot(Skins.Retro, night = true)
    @Test fun gForceRetro() = gShot(Skins.Retro)
    @Test fun drivingRetro() = drivingShot(Skins.Retro)
    @Test fun trackRetro() = trackShot(Skins.Retro)

    /** Part way through the start-up sweep: LEDs, speed, G readouts and the G dot running up. */
    @Test fun driveIgnition() = driveShot(Skins.Motorsport, ignition = Ignition(0.8f, 0.3f))

    /** At the top of the sweep on Retro every segment lights, like a digital dash's lamp test. */
    @Test fun driveRetroIgnition() = driveShot(Skins.Retro, ignition = Ignition(1f, 0.47f))

    private fun music(playing: Boolean = true) = MusicUi(
        NowPlaying("Night Run", "Coastline Drive", "Spotify", albumArt(), playing),
        access = true, onPrevious = {}, onPlayPause = {}, onNext = {},
    )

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

    @Test fun driveMusic() = driveShot(Skins.Motorsport, music = music())
    @Test fun driveMusicGt() = driveShot(Skins.Gt, music = music(playing = false))
    @Test fun driveMusicRetro() = driveShot(Skins.Retro, music = MusicUi(null, access = false, onPrevious = {}, onPlayPause = {}, onNext = {}))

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

    private fun gShot(skin: Skin, night: Boolean = false) {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        paparazzi.snapshot { Frame(Tab.DRIVE, s, e.lastFix!!.elapsedMs, skin = skin, night = night, profileIndex = 1) {
            GScreen(s, UnitSystem.IMPERIAL, MutableStateFlow(e.lastFix!!.elapsedMs), hold = true) {}
        } }
    }

    private fun trackShot(skin: Skin) {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        paparazzi.snapshot { Frame(Tab.TRACK, s, e.lastFix!!.elapsedMs + 400, skin = skin) {
            TrackScreen(s, e.mapModel(), MutableStateFlow(e.lastFix!!.elapsedMs + 400), UnitSystem.IMPERIAL, emptyList(), {}, { _, _ -> }, {}, {})
        } }
    }

    private fun drivingShot(skin: Skin) {
        val e = engineAt(midLapSeconds, withTrack = true)
        val s = stateOf(e)
        paparazzi.snapshot { Frame(Tab.DRIVE, s, e.lastFix!!.elapsedMs, skin = skin, profileIndex = 2) {
            DrivingScreen(s, UnitSystem.IMPERIAL, hold = true)
        } }
    }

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

    @Test fun timersRally() {
        val e = engineAt(DemoDrive.HOLD_S + 40, withTrack = false)
        val s = stateOf(e)
        var book = PerfBook()
        e.sessionPerf.forEach { r ->
            book = book.copy(best = book.best + (r.kind to r), last = book.last + (r.kind to r), history = listOf(r) + book.history)
        }
        paparazzi.snapshot { Frame(Tab.TIMERS, s, e.lastFix!!.elapsedMs, skin = Skins.Rally) {
            TimersScreen(s, book, UnitSystem.IMPERIAL, MutableStateFlow(e.lastFix!!.elapsedMs), rollout = false)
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
        var book = PerfBook()
        e.sessionPerf.forEach { r ->
            book = book.copy(best = book.best + (r.kind to r), last = book.last + (r.kind to r), history = listOf(r) + book.history)
        }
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
