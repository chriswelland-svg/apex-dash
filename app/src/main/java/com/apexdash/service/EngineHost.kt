package com.apexdash.service

import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import com.apexdash.ApexApp
import com.apexdash.core.Fmt
import com.apexdash.core.aplog.ApAlign
import com.apexdash.core.aplog.ApImport
import com.apexdash.core.aplog.ApLogParser
import com.apexdash.core.aplog.ApOverlay
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.EngineEvent
import com.apexdash.core.engine.GpsInfo
import com.apexdash.core.engine.GpsLock
import com.apexdash.core.engine.GpsStatus
import com.apexdash.core.engine.MapModel
import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.gears.GearFit
import com.apexdash.core.geo.Vec2
import com.apexdash.core.model.Fix
import com.apexdash.core.model.GSource
import com.apexdash.core.model.GVec
import com.apexdash.core.model.ImuSample
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.Track
import com.apexdash.core.perf.StartLights
import com.apexdash.core.road.RoadLearner
import com.apexdash.core.road.RoadMemory
import com.apexdash.core.sim.DemoDrive
import com.apexdash.core.storage.Exporters
import com.apexdash.core.sun.Sun
import com.apexdash.core.temp.DeviceTempState
import com.apexdash.core.trip.SpeedAlarm
import com.apexdash.core.tyres.DemoTyres
import com.apexdash.core.tyres.TpmsReading
import com.apexdash.core.tyres.TyreEvent
import com.apexdash.core.tyres.TyreMonitor
import com.apexdash.core.tyres.TyreScan
import com.apexdash.core.tyres.TyreSetup
import com.apexdash.core.tyres.TyresState
import com.apexdash.core.tyres.Wheel
import com.apexdash.core.voice.Callouts
import com.apexdash.data.AppSettings
import com.apexdash.data.CustomLayouts
import com.apexdash.data.Exporter
import com.apexdash.data.NightMode
import com.apexdash.data.SessionStore
import com.apexdash.data.VoiceMode
import com.apexdash.data.WidgetCategory
import com.apexdash.data.WidgetType
import com.apexdash.sensors.DemoSource
import com.apexdash.sensors.DeviceTempSource
import com.apexdash.sensors.GpsSource
import com.apexdash.sensors.ImuSource
import com.apexdash.sensors.TyreSensorSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/** A short pop-up after a lap or a timed run. */
data class Banner(val id: Long, val title: String, val value: String, val detail: String?, val tone: Tone) {
    enum class Tone { BEST, GOOD, BAD, NEUTRAL }
}

/**
 * Owns the live pipeline on Android: picks the data source (GPS or demo), feeds the engine,
 * starts/ends recorded drives automatically, persists tracks and results, and publishes
 * state for the UI. Runs on the main thread; disk work is handed to the stores.
 */
class EngineHost(private val app: ApexApp) {
    private val settings: AppSettings get() = app.settings.value
    private var job: Job? = null
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gps = GpsSource(app)
    private val imuSource = ImuSource(app)
    private var demoSource: DemoSource? = null

    /** Every widget on the user's pages: some only work (or cost anything) while a page has them. */
    private var shown: Set<WidgetType> = widgetsIn(settings)

    var engine = TelemetryEngine(engineSettings(settings), settings.imuCalibration, settings.level)
        private set

    private val _state = MutableStateFlow(DashState())
    private val _map = MutableStateFlow(MapModel.EMPTY)
    private val _clock = MutableStateFlow(SystemClock.elapsedRealtime())
    private val _night = MutableStateFlow(false)
    private val _banner = MutableStateFlow<Banner?>(null)
    private val _message = MutableStateFlow<String?>(null)
    val state: StateFlow<DashState> = _state
    val map: StateFlow<MapModel> = _map
    val clock: StateFlow<Long> = _clock
    val night: StateFlow<Boolean> = _night
    val banner: StateFlow<Banner?> = _banner
    val message: StateFlow<String?> = _message

    /** When the GPS last locked on (elapsed realtime, 0 = not yet): the dash sweeps again then. */
    private val _gpsLocked = MutableStateFlow(0L)
    val gpsLocked: StateFlow<Long> = _gpsLocked
    private val gpsLock = GpsLock()

    /** The head unit's own temperature, read only while a custom page has the TEMPERATURE widget. */
    private val deviceTempSource = DeviceTempSource(app)
    val deviceTemp: StateFlow<DeviceTempState> = deviceTempSource.state

    /** Tyre sensors, listened for only while a page has a tyre widget or Setup is open. */
    private val tyreSource = TyreSensorSource(app)
    private val tyreMonitor = TyreMonitor(settings.tyres)
    private val _tyres = MutableStateFlow(TyresState())
    val tyres: StateFlow<TyresState> = _tyres

    /** Wall clock at the last real GPS fix: when the car was last known to be where it is. */
    private var lastFixWall = 0L

    /** The demo car's made-up tyre sensors, from the first demo fix with a tyre widget showing. */
    private var demoTyres: DemoTyres? = null
    private var demoTyreMonitor: TyreMonitor? = null
    private var demoTyreStartMs = 0L
    private var demoTyreFedS = 0.0

    /** Setup is open: it lists the sensors Apex can hear, so listen even with no tyre widget. */
    var tyreSetupOpen = false
        set(v) {
            if (field == v) return
            field = v
            if (running) updateTyres(SystemClock.elapsedRealtime())
        }

    private var applied: AppSettings? = null
    private var gpsStatus = GpsStatus.SEARCHING
    private var recorder: SessionStore.Recorder? = null
    private var sessionStartUtc = 0L
    private var sessionDemo = false
    private var lastFixElapsed: Long? = null
    private var stillSince: Long? = null
    private var lastCheckpoint = 0L
    private var lastPublish = 0L
    private var lastAutoDetect = 0L
    private var autoDetectSuppressed = false
    private var activeDemo = false
    private var running = false
    private var bannerSeq = 0L
    private var searchedForGears = false

    /** The demo circuit, so the co-driver knows it from the first corner. */
    private val demoRoads by lazy {
        RoadMemory().also { m ->
            val drive = DemoDrive(rateHz = 1.0, seed = 42)
            val learner = RoadLearner(m)
            for (fix in drive.fixes(0L, 0L)) {
                if (fix.elapsedMs > (DemoDrive.HOLD_S + drive.plan(0).timeAt(drive.circuit.length * 1.1)) * 1000) break
                learner.onFix(fix)
            }
        }
    }

    val imuAvailable: Boolean get() = imuSource.available

    fun start() {
        if (running) return
        running = true
        gpsLock.reset()
        val j = SupervisorJob()
        job = j
        scope = CoroutineScope(j + Dispatchers.Main.immediate)
        demoSource = null
        app.sessions.recover()
        applied = settings
        shown = widgetsIn(settings)
        configureSources(settings)
        scope.launch { app.settings.state.collect { onSettings(it) } }
        scope.launch { app.roads.roads.collect { updateCoDriver() } }
        findGears()
        scope.launch {
            while (isActive) {
                _clock.value = SystemClock.elapsedRealtime()
                delay(50)
            }
        }
        scope.launch {
            while (isActive) {
                delay(1000)
                housekeeping()
            }
        }
    }

    fun stop() {
        if (!running) return
        finishSession()
        gps.stop()
        imuSource.stop()
        demoSource?.stop()
        job?.cancel()
        deviceTempSource.stop()
        tyreSource.stop()
        app.voice.shutdown()
        running = false
    }

    /** Location permission was just granted: switch from "no permission" to the real GPS. */
    fun onPermissionGranted() {
        if (running && !activeDemo) configureSources(settings)
    }

    // ------------------------------------------------------------------ sources

    private fun onSettings(s: AppSettings) {
        val prev = applied
        if (s == prev) return
        applied = s
        shown = widgetsIn(s)
        tyreMonitor.adopt(s.tyres)
        engine.settings = engineSettings(s)
        updateCoDriver()
        findGears()
        if (prev == null || prev.demo != s.demo || prev.demoRateHz != s.demoRateHz || prev.imuEnabled != s.imuEnabled) {
            configureSources(s)
        } else {
            publish(force = true)
        }
    }

    private fun configureSources(s: AppSettings) {
        finishSession()
        gps.stop()
        imuSource.stop()
        demoSource?.stop()
        engine = TelemetryEngine(engineSettings(s), s.imuCalibration, s.level)
        engine.demoTilt = s.demo
        lastFixElapsed = null
        stillSince = null
        activeDemo = s.demo
        demoTyres = null
        demoTyreMonitor = null
        updateCoDriver()
        if (s.demo) {
            val ds = demoSource ?: DemoSource(scope).also { demoSource = it }
            gpsStatus = GpsStatus.SEARCHING
            ds.start(s.demoRateHz) { onFix(it) }
            val drive = ds.drive
            if (drive != null) {
                val track = app.tracks.get(drive.track.id) ?: drive.track.also { app.tracks.save(it) }
                engine.setTrack(track, app.tracks.loadReference(track))
            }
            autoDetectSuppressed = true
        } else {
            gpsStatus = gps.start(::onFix) { st ->
                gpsStatus = st
                publish(force = true)
            }
            if (s.imuEnabled) imuSource.start(::onImu)
            autoDetectSuppressed = false
        }
        publish(force = true)
    }

    private fun engineSettings(s: AppSettings) = TelemetryEngine.Settings(
        rollout = s.rollout,
        gateWidthM = s.gateWidthM,
        autoSectors = true,
        deltaVsAllTime = s.deltaVsAllTime,
        speedAlarmMps = s.speedAlarmMps.takeIf { WidgetType.SPEED_ALARM in widgetsIn(s) },
        breakAlert = WidgetType.BREAK_TIME in widgetsIn(s),
    )

    private fun widgetsIn(s: AppSettings): Set<WidgetType> = CustomLayouts.withDefaults(s.customProfiles).flatMapTo(HashSet()) { p -> p.widgets.map { it.type } }

    /** Gives the co-driver its roads while a page has it. Until one does, no roads are read or remembered. */
    private fun updateCoDriver() {
        val co = engine.coDriver
        co.on = WidgetType.CO_DRIVER in shown
        if (!co.on) return
        if (!activeDemo) app.roads.start()
        co.saved = if (activeDemo) demoRoads else app.roads.roads.value
    }

    /** Logs imported before GEAR LADDER came along can teach it too: looks through them once, newest first. */
    private fun findGears() {
        if (searchedForGears || settings.gearing != null || WidgetType.GEAR_LADDER !in shown) return
        searchedForGears = true
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                app.sessions.awaitLoaded()
                app.sessions.sessions.value.filter { it.apLog != null }.take(MAX_GEAR_LOGS).firstNotNullOfOrNull { m ->
                    app.sessions.apLog(m.id)?.let { GearFit.learn(it.log, it.import.speedScale, it.import.fileName, it.import.importedUtc) }
                }
            }
            if (found != null && settings.gearing == null) app.settings.update { it.copy(gearing = found) }
        }
    }

    // ------------------------------------------------------------------ live data

    private fun onFix(fix: Fix) {
        val last = lastFixElapsed
        if (last != null && fix.elapsedMs - last > SESSION_GAP_MS) {
            finishSession()
            engine.resetSession()
        }
        lastFixElapsed = fix.elapsedMs
        gpsStatus = GpsStatus.FIX
        engine.onFix(fix)
        val f = engine.lastFix ?: return
        if (!activeDemo) onGpsFix()
        tyresOnFix(f)
        if (recorder == null && engine.speedMps > START_SPEED_MPS) startSession(f)
        recorder?.write(f, engine.currentG, engine.gSource == GSource.IMU)
        if (engine.speedMps < 0.5) {
            if (stillSince == null) stillSince = f.elapsedMs
        } else {
            stillSince = null
        }
        handleEvents()
        autoDetect(f)
        publish(force = true)
    }

    /** A real GPS fix. If it's the GPS locking on, say hello and let the dash sweep again. */
    private fun onGpsFix() {
        val now = SystemClock.elapsedRealtime()
        if (!gpsLock.onFix(now)) return
        _gpsLocked.value = now
        if (settings.greeting) app.voice.say(Callouts.greeting(settings.greetName))
    }

    private fun onImu(sample: ImuSample) {
        engine.onImu(sample)
        publish(force = false)
    }

    private fun publish(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPublish < 40) return
        lastPublish = now
        _state.value = engine.dashState(
            GpsInfo(status = gpsStatus, source = if (activeDemo) "DEMO" else "BUILT-IN"),
            recording = recorder != null,
            demo = activeDemo,
        )
        if (_map.value.version != engine.mapVersion || _map.value === MapModel.EMPTY) _map.value = engine.mapModel()
    }

    private fun handleEvents() {
        for (e in engine.drainEvents()) {
            when (e) {
                is EngineEvent.TrackChanged -> app.tracks.save(e.track)
                is EngineEvent.NewReferenceLap -> app.tracks.saveReference(e.trackId, e.fixes)
                is EngineEvent.LapCompleted -> {
                    val lap = e.lap
                    val best = engine.bestLapMs
                    val (detail, tone) = when {
                        !lap.valid -> "NOT TIMED" to Banner.Tone.NEUTRAL
                        e.allTimeBest -> "NEW BEST" to Banner.Tone.BEST
                        e.sessionBest -> "SESSION BEST" to Banner.Tone.GOOD
                        best != null -> Fmt.delta(lap.timeMs - best) to Banner.Tone.BAD
                        else -> null to Banner.Tone.NEUTRAL
                    }
                    showBanner("LAP ${lap.number}", Fmt.lapTime(lap.timeMs), detail, tone)
                    if (settings.voice != VoiceMode.OFF) {
                        val delta = if (best != null && !e.allTimeBest && !e.sessionBest) lap.timeMs - best else null
                        app.voice.say(Callouts.lap(lap.number, lap.timeMs, lap.valid, e.allTimeBest, e.sessionBest, delta))
                    }
                }
                is EngineEvent.Perf -> {
                    val r = e.result
                    app.perf.record(r, activeDemo)
                    // Rolling times are kept quietly during a launch (its own pop-ups come first)
                    // and on track (every corner exit would pop one up); they're on the Timers screen.
                    if (r.kind.rolling && (engine.launchRunning || engine.track != null)) continue
                    val isBest = app.perf.isBest(r, activeDemo)
                    val units = settings.units
                    val value = if (r.kind == PerfKind.SIXTY_ZERO) {
                        "${Fmt.shortDistance(r.distanceM, units)} ${Fmt.shortDistanceUnit(units)}"
                    } else {
                        "${Fmt.seconds(r.timeMs)} S"
                    }
                    val detail = when {
                        isBest -> "BEST"
                        r.trapSpeedMps != null -> "${Fmt.speed(r.trapSpeedMps!!, units)} ${Fmt.speedUnit(units)} TRAP"
                        r.kind == PerfKind.SIXTY_ZERO -> "${Fmt.seconds(r.timeMs)} S"
                        else -> null
                    }
                    val title = if (r.kind.rolling) "${r.kind.label} MPH" else r.kind.label
                    showBanner(title, value, detail, if (isBest) Banner.Tone.BEST else Banner.Tone.NEUTRAL)
                    if (settings.voice == VoiceMode.ALL) app.voice.say(Callouts.perf(r, isBest, units))
                }
                is EngineEvent.Slip -> app.perf.recordSlip(e.slip, activeDemo)
                is EngineEvent.Bends -> if (settings.coDriverVoice) app.voice.say(Callouts.bends(e.told))
                is EngineEvent.OverSpeed -> if (settings.voice != VoiceMode.OFF) app.voice.say(Callouts.speedAlarm(e.limitMps, settings.units))
                is EngineEvent.BreakDue -> {
                    showBanner("TIME FOR A BREAK", Fmt.hours(e.drivenMs), "DRIVING", Banner.Tone.NEUTRAL)
                    if (settings.voice != VoiceMode.OFF) app.voice.say(Callouts.breakDue(e.drivenMs))
                }
            }
        }
    }

    private fun showBanner(title: String, value: String, detail: String?, tone: Banner.Tone) {
        val b = Banner(++bannerSeq, title, value, detail, tone)
        _banner.value = b
        scope.launch {
            delay(BANNER_MS)
            if (_banner.value?.id == b.id) _banner.value = null
        }
    }

    fun showMessage(text: String) {
        _message.value = text
        scope.launch {
            delay(4000)
            if (_message.value == text) _message.value = null
        }
    }

    // ------------------------------------------------------------------ drives

    private fun startSession(f: Fix) {
        val id = ID_FORMAT.format(Date(f.utcMs)) + if (activeDemo) "-demo" else ""
        sessionStartUtc = f.utcMs
        sessionDemo = activeDemo
        // Include the standing lead-in so a standing start is part of the log.
        val lead = engine.sessionFixes.takeLastWhile { f.elapsedMs - it.elapsedMs <= 30_000 }.dropLast(1)
        val first = lead.firstOrNull() ?: f
        val rec = app.sessions.begin(id, first.elapsedMs, first.utcMs)
        lead.forEach { rec.write(it, GVec.ZERO, false) }
        recorder = rec
        lastCheckpoint = SystemClock.elapsedRealtime()
    }

    private fun finishSession() {
        val rec = recorder ?: return
        recorder = null
        val meta = buildMeta(rec, inProgress = false)
        val keep = meta.distanceM >= MIN_KEEP_M || meta.laps.isNotEmpty() || meta.perf.isNotEmpty()
        rec.finish(meta, keep)
        if (sessionDemo) app.sessions.pruneDemo(3)
        persistImu()
    }

    fun endDrive() {
        finishSession()
        engine.resetSession()
        publish(force = true)
    }

    private fun buildMeta(rec: SessionStore.Recorder, inProgress: Boolean): com.apexdash.core.model.SessionMeta {
        val trip = engine.tripInfo()
        val laps = engine.laps
        val track = engine.track
        val end = engine.lastFix?.utcMs ?: sessionStartUtc
        return com.apexdash.core.model.SessionMeta(
            id = rec.id,
            startUtc = sessionStartUtc,
            endUtc = end,
            distanceM = trip.distanceM,
            movingMs = trip.movingMs,
            durationMs = end - sessionStartUtc,
            maxSpeedMps = trip.maxSpeedMps,
            peakG = engine.peakG().combined,
            trackId = track?.id?.takeIf { laps.isNotEmpty() },
            trackName = track?.name?.takeIf { laps.isNotEmpty() },
            laps = laps,
            bestLapMs = engine.bestLapMs,
            perf = engine.sessionPerf.toList(),
            samples = rec.count,
            gpsHz = engine.gpsHz,
            demo = sessionDemo,
            inProgress = inProgress,
            held = engine.heldBest(),
        )
    }

    private fun housekeeping() {
        val now = SystemClock.elapsedRealtime()
        val last = lastFixElapsed
        if (gpsStatus == GpsStatus.FIX && (last == null || now - last > 4000)) {
            gpsStatus = GpsStatus.SEARCHING
            publish(force = true)
        }
        val rec = recorder
        val still = stillSince
        val lastFixTime = engine.lastFix?.elapsedMs
        if (rec != null) {
            when {
                last != null && now - last > SESSION_GAP_MS -> endDrive()
                still != null && lastFixTime != null && lastFixTime - still > PARKED_MS -> endDrive()
                now - lastCheckpoint > 30_000 -> {
                    rec.checkpoint(buildMeta(rec, inProgress = true))
                    lastCheckpoint = now
                    persistImu()
                }
            }
        } else if (engine.sessionFixes.size > 3600 && engine.speedMps < 0.5) {
            engine.resetSession() // idling with no drive: don't grow without bound
        }
        val n = when (settings.nightMode) {
            NightMode.ON -> true
            NightMode.OFF -> false
            NightMode.AUTO -> engine.lastFix?.let { Sun.isNight(it.utcMs, it.lat, it.lon) }
                ?: Calendar.getInstance().get(Calendar.HOUR_OF_DAY).let { it >= 19 || it < 6 }
        }
        if (_night.value != n) _night.value = n
        updateDeviceTemp(now)
        updateTyres(now)
    }

    /** Reads the head unit's temperature while a page shows it, and stops when none does. */
    private fun updateDeviceTemp(now: Long) {
        if (WidgetType.DEVICE_TEMP in shown) deviceTempSource.poll(now) else deviceTempSource.stop()
    }

    // ------------------------------------------------------------------ tyres

    private fun tyresWanted(): Boolean = tyreSetupOpen || shown.any { it.category == WidgetCategory.TYRES }

    /** Listens for the tyre sensors while they're wanted, and passes on what they say. */
    private fun updateTyres(now: Long) {
        if (!activeDemo) {
            // No GPS for a while: the car has stopped (or been switched off), as far as the tyres know.
            val last = lastFixElapsed
            if (lastFixWall > 0 && (last == null || now - last > TYRE_NO_GPS_MS)) tyreMonitor.onMotion(false, lastFixWall)
        }
        if (activeDemo || !tyresWanted()) {
            tyreSource.stop()
            tyreMonitor.find(null, now)
        } else {
            tyreSource.poll(now, ::onTyreReading)
            tyreMonitor.tick(now)
            tyreEvents(tyreMonitor)
        }
        saveTyres()
        publishTyres()
    }

    private fun onTyreReading(r: TpmsReading) {
        if (activeDemo) return
        tyreMonitor.onReading(r, SystemClock.elapsedRealtime(), System.currentTimeMillis())
        tyreEvents(tyreMonitor)
        saveTyres()
        publishTyres()
    }

    /** Whether the car is moving, for the tyres' cold pressures; in the demo, the made-up sensors' readings too. */
    private fun tyresOnFix(f: Fix) {
        val moving = engine.speedMps > TYRE_MOVING_MPS
        if (!activeDemo) {
            lastFixWall = System.currentTimeMillis()
            if (tyreMonitor.setup.sensors.isNotEmpty()) {
                tyreMonitor.onMotion(moving, lastFixWall)
                saveTyres()
            }
            return
        }
        if (!tyresWanted()) return
        val demo = demoTyres ?: DemoTyres(f.utcMs).also {
            demoTyres = it
            demoTyreMonitor = TyreMonitor(it.setup)
            demoTyreStartMs = f.elapsedMs
            demoTyreFedS = -1.0
        }
        val m = demoTyreMonitor ?: return
        val at = (f.elapsedMs - demoTyreStartMs) / 1000.0
        m.onMotion(moving, f.utcMs)
        demo.feed(m, demoTyreFedS, at, demoTyreStartMs)
        demoTyreFedS = at
        tyreEvents(m)
        publishTyres()
    }

    private fun tyreEvents(m: TyreMonitor) {
        for (e in m.drainEvents()) {
            when (e) {
                is TyreEvent.Alert -> {
                    val units = settings.units
                    showBanner("${e.wheel.label} TYRE", "${Fmt.pressure(e.kpa, units)} ${Fmt.pressureUnit(units)}", e.alert.word, Banner.Tone.BAD)
                    if (settings.voice != VoiceMode.OFF) app.voice.say(Callouts.tyre(e.wheel, e.alert, e.kpa, units))
                }
                is TyreEvent.Found -> showMessage("That's the ${e.wheel.words} sensor (${e.tag}).")
                is TyreEvent.NotFound -> showMessage("No sensor changed. Tap FIND, then unscrew the ${e.wheel.words} sensor a turn.")
            }
        }
    }

    private fun saveTyres() {
        val change = tyreMonitor.takeChange() ?: return
        app.settings.update { it.copy(tyres = change) }
    }

    private fun publishTyres() {
        _tyres.value = if (activeDemo) {
            val m = demoTyreMonitor
            val f = engine.lastFix
            if (m == null || f == null) TyresState(assigned = Wheel.entries.toSet(), scan = TyreScan.LISTENING, demo = true)
            else m.state(f.elapsedMs, f.utcMs, TyreScan.LISTENING, demo = true)
        } else {
            tyreMonitor.state(SystemClock.elapsedRealtime(), System.currentTimeMillis(), if (tyresWanted()) tyreSource.status else TyreScan.OFF)
        }
    }

    /** Setup's FIND: the next sensor whose pressure changes goes on [wheel]. Null stops looking. */
    fun findTyre(wheel: Wheel?) {
        if (activeDemo) return
        tyreMonitor.find(wheel, SystemClock.elapsedRealtime())
        publishTyres()
    }

    /** Sensor [id] on [wheel], or none there with null. */
    fun assignTyre(wheel: Wheel, id: String?) = changeTyres(tyreMonitor.setup.assign(wheel, id))

    /** Setup's FORGET: no sensors on any wheel. */
    fun clearTyres() {
        tyreMonitor.find(null, SystemClock.elapsedRealtime())
        changeTyres(tyreMonitor.setup.forgetSensors())
        showMessage("Tyre sensors forgotten.")
    }

    /** The low warning ([high] false) or the hot limit, a step up or down. */
    fun stepTyreLevel(high: Boolean, up: Boolean) = changeTyres(TyreSetup.step(tyreMonitor.setup, high, up, settings.units))

    /** The monitor first, so a reading arriving before the settings come back round can't undo the change. */
    private fun changeTyres(next: TyreSetup) {
        tyreMonitor.adopt(next)
        app.settings.update { it.copy(tyres = next) }
        publishTyres()
    }

    private fun autoDetect(f: Fix) {
        if (activeDemo || autoDetectSuppressed || engine.track != null) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastAutoDetect < 10_000) return
        lastAutoDetect = now
        val t = app.tracks.nearest(f.lat, f.lon, 2_000.0) ?: return
        engine.setTrack(t, app.tracks.loadReference(t))
        handleEvents()
        showBanner("TRACK", t.name, "LOADED", Banner.Tone.NEUTRAL)
    }

    private fun persistImu() {
        if (activeDemo) return
        val level = engine.tilt.mark
        if (level != null && level != settings.level) app.settings.update { it.copy(level = level) }
        val c = engine.imuCalibration ?: return
        if (c != settings.imuCalibration) app.settings.update { it.copy(imuCalibration = c) }
    }

    // ------------------------------------------------------------------ actions from the UI

    fun setStartFinishHere() {
        val ok = engine.setStartFinishHere(UUID.randomUUID().toString(), newTrackName(), utcNow())
        autoDetectSuppressed = true
        handleEvents()
        if (!ok) showMessage("Line saved. Drive off and it will face your direction of travel.")
        publish(force = true)
    }

    fun setStartFinishAt(local: Vec2, maxDistM: Double): Boolean {
        val ok = engine.setStartFinishAt(local, maxDistM, UUID.randomUUID().toString(), newTrackName(), utcNow())
        if (ok) {
            autoDetectSuppressed = true
            handleEvents()
            showMessage("Start/finish set. Laps recalculated.")
        }
        publish(force = true)
        return ok
    }

    fun selectTrack(track: Track) {
        engine.setTrack(track, app.tracks.loadReference(track))
        autoDetectSuppressed = true
        handleEvents()
        publish(force = true)
    }

    fun clearTrack() {
        engine.setTrack(null)
        autoDetectSuppressed = true
        publish(force = true)
    }

    fun deleteTrack(id: String) {
        if (engine.track?.id == id) engine.setTrack(null)
        app.tracks.delete(id)
        publish(force = true)
    }

    fun resetGStats() {
        engine.resetGStats()
        publish(force = true)
        showMessage("G-force maxima reset.")
    }

    /** Setup's TEST button: a sample callout at the level the voice will really use. */
    fun testVoice() {
        app.voice.say("Apex voice check. Lap 1. 1 23.4. New best.")
    }

    /** Setup's greeting TEST button: what Apex says as the GPS locks on. */
    fun testGreeting() {
        app.voice.say(Callouts.greeting(settings.greetName))
    }

    /** WATER CUP's REFILL. */
    fun refillCup() {
        engine.refillCup()
        publish(force = true)
    }

    /** TIMESLIP's LIGHTS: the first amber comes on after a wait you can't learn. */
    fun runLights() {
        val wait = Random.nextLong(StartLights.MIN_WAIT_MS, StartLights.MAX_WAIT_MS)
        if (!engine.runLights(SystemClock.elapsedRealtime(), wait)) showMessage("Stop on the line first, then run the lights.")
        publish(force = true)
    }

    /** TILT's SET LEVEL. */
    fun setLevel() {
        if (engine.tilt.setLevel()) {
            persistImu()
            showMessage("That's level now.")
        } else {
            showMessage("Park somewhere flat for a couple of seconds first.")
        }
        publish(force = true)
    }

    /** CO-DRIVER's voice, on or off. */
    fun toggleCoDriverVoice() {
        app.settings.update { it.copy(coDriverVoice = !it.coDriverVoice) }
        if (settings.coDriverVoice) app.voice.say("Co-driver ready.")
    }

    /** GEAR LADDER's red line: round the usual ones. */
    fun stepRedline() = app.settings.update { s -> s.copy(redlineRpm = REDLINES.firstOrNull { it > s.redlineRpm } ?: REDLINES.first()) }

    /** SPEED ALARM's + and -: to the next 5 mph or 10 km/h. */
    fun stepSpeedAlarm(up: Boolean) = app.settings.update { it.copy(speedAlarmMps = SpeedAlarm.step(it.speedAlarmMps, up, it.units)) }

    fun recalibrateImu() {
        engine.imu.forget()
        engine.tilt.forget()
        app.settings.update { it.copy(imuCalibration = null, level = null) }
        showMessage("Motion sensor reset. Park on level ground for a few seconds.")
    }

    suspend fun loadReplay(id: String): ReplayModel? = withContext(Dispatchers.IO) {
        val meta = app.sessions.meta(id) ?: return@withContext null
        val samples = app.sessions.samples(id)
        val track = meta.trackId?.let { app.tracks.get(it) }
        // Work out the corner report here, off the main thread, so the CORNERS view opens instantly.
        ReplayModel.build(meta, samples, track, app.sessions.apLog(id)).also { it.corners }
    }

    /**
     * Reads an Accessport datalog the user picked, lines it up with [model]'s drive by matching
     * vehicle speed to GPS speed, and keeps it with the drive. Returns the updated replay, or null
     * (with a message saying why) if it couldn't be used.
     */
    suspend fun importApLog(model: ReplayModel, uri: Uri): ReplayModel? = withContext(Dispatchers.IO) {
        showMessage("Lining up the Accessport log…")
        val name = displayName(uri) ?: "accessport.csv"
        val text = try {
            app.contentResolver.openInputStream(uri)?.use { readLimited(it, MAX_AP_BYTES) }
        } catch (e: Exception) {
            null
        }
        if (text == null) return@withContext null.also { showMessage("Couldn't read that file (logs over 20 MB aren't supported).") }
        val log = try {
            ApLogParser.parse(StringReader(text))
        } catch (e: Exception) {
            null
        }
        if (log == null || log.size < 20) return@withContext null.also { showMessage("That file isn't an Accessport datalog (CSV).") }
        val speed = log.speedMps()
            ?: return@withContext null.also { showMessage("This log has no Vehicle Speed, so it can't be lined up. Add it to the Accessport's monitors.") }
        val samples = model.samples
        if (samples.size < 20) return@withContext null.also { showMessage("This drive is too short to line a log up with.") }
        val t0 = samples.first().fix.elapsedMs
        val fit = ApAlign.align(
            DoubleArray(samples.size) { (samples[it].fix.elapsedMs - t0) / 1000.0 },
            DoubleArray(samples.size) { samples[it].fix.speedMps ?: 0.0 },
            DoubleArray(log.size) { log.timesS[it].toDouble() },
            DoubleArray(log.size) { speed[it].toDouble() },
        ) ?: return@withContext null.also { showMessage("Couldn't match this log to the drive. Is it from this drive?") }
        val import = ApImport(name, fit.offsetS, fit.speedScale, fit.rmsMps, System.currentTimeMillis())
        app.sessions.saveApLog(model.meta.id, text, import)
        val meta = model.meta.copy(apLog = name)
        app.sessions.saveMeta(meta)
        val overlay = ApOverlay(log, import)
        // A log that shows at least as many gears as the last one that did is the better teacher.
        val gears = GearFit.learn(log, fit.speedScale, name, import.importedUtc)?.takeIf { it.measured >= (settings.gearing?.measured ?: 0) }
        if (gears != null) withContext(Dispatchers.Main) { app.settings.update { it.copy(gearing = gears) } }
        showMessage("Accessport log lined up: ${overlay.roles.size} readings." + if (gears != null) " GEAR LADDER has your gears." else "")
        ReplayModel(meta, samples, model.projection, model.path, model.lapRanges, model.gates, overlay)
    }

    suspend fun removeApLog(model: ReplayModel): ReplayModel = withContext(Dispatchers.IO) {
        app.sessions.deleteApLog(model.meta.id)
        val meta = model.meta.copy(apLog = null)
        app.sessions.saveMeta(meta)
        ReplayModel(meta, model.samples, model.projection, model.path, model.lapRanges, model.gates, null)
    }

    private fun displayName(uri: Uri): String? = try {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun readLimited(input: InputStream, max: Int): String? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** Places a start/finish line on a past session's path and re-times it. */
    suspend fun retimeSession(model: ReplayModel, local: Vec2, maxDistM: Double): ReplayModel? {
        val name = newTrackName()
        val now = utcNow()
        val engineSettings = engineSettings(settings).copy(deltaVsAllTime = false)
        val e = withContext(Dispatchers.Default) {
            val e = TelemetryEngine(engineSettings)
            model.samples.forEach { e.onFix(it.fix) }
            // The replay frame may differ from the engine's; convert through lat/lon.
            val (lat, lon) = model.projection.toLatLon(local)
            val first = e.sessionFixes.firstOrNull() ?: return@withContext null
            val engineLocal = com.apexdash.core.geo.LocalProjection(first.lat, first.lon).toLocal(lat, lon)
            if (e.setStartFinishAt(engineLocal, maxDistM, UUID.randomUUID().toString(), name, now)) e else null
        } ?: return null
        val track = e.track ?: return null
        e.drainEvents().forEach { ev ->
            when (ev) {
                is EngineEvent.TrackChanged -> app.tracks.save(ev.track)
                is EngineEvent.NewReferenceLap -> app.tracks.saveReference(ev.trackId, ev.fixes)
                else -> Unit
            }
        }
        val meta = model.meta.copy(trackId = track.id, trackName = track.name, laps = e.laps, bestLapMs = e.bestLapMs)
        withContext(Dispatchers.IO) { app.sessions.saveMeta(meta) }
        showMessage(if (e.laps.isEmpty()) "Line set, but no complete laps crossed it." else "${e.laps.size} laps found.")
        return withContext(Dispatchers.Default) { ReplayModel.build(meta, model.samples, track, model.ap) }
    }

    fun export(id: String, gpx: Boolean) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val samples = app.sessions.samples(id)
                    val ext = if (gpx) "gpx" else "csv"
                    val mime = if (gpx) "application/gpx+xml" else "text/csv"
                    Exporter.save(app, "apex-$id.$ext", mime) { out ->
                        out.bufferedWriter().use { w -> if (gpx) Exporters.gpx("Apex $id", samples, w) else Exporters.csv(samples, w) }
                    }
                }
            }
            showMessage(result.fold({ "Saved to $it" }, { "Export failed: ${it.message}" }))
        }
    }

    fun deleteSession(id: String) {
        app.sessions.delete(id)
        app.roads.driveDeleted()
    }

    fun deleteAllSessions() {
        app.sessions.deleteAll()
        app.roads.driveDeleted()
    }

    private fun newTrackName(): String {
        val n = app.tracks.tracks.value.count { !it.demo } + 1
        return "TRACK $n"
    }

    private fun utcNow(): Long = engine.lastFix?.utcMs ?: System.currentTimeMillis()

    companion object {
        const val START_SPEED_MPS = 2.5          // ~5.6 mph starts a recorded drive
        const val TYRE_MOVING_MPS = 1.5          // ~3 mph: moving, as far as the tyres' cold pressures go
        const val TYRE_NO_GPS_MS = 30_000L       // no GPS this long: stopped, for the tyres
        const val SESSION_GAP_MS = 10 * 60_000L  // no GPS this long = the car was off
        const val PARKED_MS = 20 * 60_000L       // stopped this long ends the drive
        const val MIN_KEEP_M = 300.0
        const val BANNER_MS = 4_500L
        const val MAX_AP_BYTES = 20 * 1024 * 1024 // ~2 hours of a typical Accessport log
        private const val MAX_GEAR_LOGS = 8
        private val REDLINES = listOf(6_000, 6_500, 6_800, 7_000, 7_200, 7_500, 8_000)
        private val ID_FORMAT = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    }
}
