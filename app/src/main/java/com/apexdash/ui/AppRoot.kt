package com.apexdash.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.ApexApp
import com.apexdash.BuildConfig
import com.apexdash.data.AutoApp
import com.apexdash.data.CustomLayouts
import com.apexdash.data.CustomProfile
import com.apexdash.data.DriveProfiles
import com.apexdash.data.InstalledApp
import com.apexdash.data.PlacedWidget
import com.apexdash.data.StripSize
import com.apexdash.data.WidgetGrid
import com.apexdash.ui.screens.AutoAppPicker
import com.apexdash.ui.screens.ConfirmDialog
import com.apexdash.ui.screens.CustomProfilePage
import com.apexdash.ui.screens.DashScaffold
import com.apexdash.ui.screens.DriveProfileTab
import com.apexdash.ui.screens.EditRail
import com.apexdash.ui.screens.LogScreen
import com.apexdash.ui.screens.Odometer
import com.apexdash.ui.screens.ProfileMenu
import com.apexdash.ui.screens.RenameDialog
import com.apexdash.ui.screens.SessionDetailScreen
import com.apexdash.ui.screens.SetupActions
import com.apexdash.ui.screens.SetupScreen
import com.apexdash.ui.screens.StripOffer
import com.apexdash.ui.screens.Tab
import com.apexdash.ui.screens.TimersScreen
import com.apexdash.ui.screens.TrackScreen
import com.apexdash.ui.screens.WidgetActions
import com.apexdash.ui.screens.WidgetContext
import com.apexdash.ui.screens.WidgetLibrary
import com.apexdash.ui.theme.ApexTheme
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.Skins
import com.apexdash.ui.theme.rememberIgnition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Custom profiles can only be edited below this speed (about 7 mph); editing closes above it. */
private const val EDIT_MAX_SPEED_MPS = 3.0

/** The ignition sweep only plays below this speed (about 4 mph), so it never hides a real reading. */
private const val SWEEP_MAX_SPEED_MPS = 2.0

@Composable
fun AppRoot(app: ApexApp, onRequestPermission: () -> Unit, onExit: () -> Unit) {
    val host = app.host
    val state by host.state.collectAsStateWithLifecycle()
    val map by host.map.collectAsStateWithLifecycle()
    val night by host.night.collectAsStateWithLifecycle()
    val banner by host.banner.collectAsStateWithLifecycle()
    val message by host.message.collectAsStateWithLifecycle()
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val sessions by app.sessions.sessions.collectAsStateWithLifecycle()
    val tracks by app.tracks.tracks.collectAsStateWithLifecycle()
    val perfReal by app.perf.real.collectAsStateWithLifecycle()
    val perfDemo by app.perf.demo.collectAsStateWithLifecycle()
    val records by app.records.records.collectAsStateWithLifecycle()
    val deviceTemp by host.deviceTemp.collectAsStateWithLifecycle()
    val nowPlaying by app.nowPlaying.state.collectAsStateWithLifecycle()
    val musicAccess by app.nowPlaying.access.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(Tab.DRIVE) }
    var openSession by rememberSaveable { mutableStateOf<String?>(null) }
    val units = settings.units

    // DRIVE's profiles: tap DRIVE again for the next one, hold it for the list, or swipe the dash.
    val customs = remember(settings.customProfiles) { CustomLayouts.withDefaults(settings.customProfiles) }
    val profiles = remember(settings.profileOrder, customs) { DriveProfiles.all(settings.profileOrder, customs) }
    val profileIndex = DriveProfiles.indexOf(profiles, settings.profile)
    val profile = profiles[profileIndex]
    var menuOpen by remember { mutableStateOf(false) }
    var flashTrigger by remember { mutableIntStateOf(0) }
    var slideDir by remember { mutableIntStateOf(1) }
    fun showProfile(id: String, dir: Int) {
        slideDir = dir
        // The store's value, not the composed one, so quick repeated taps each move on one.
        if (id != app.settings.value.profile) app.settings.update { it.copy(profile = id) }
        flashTrigger++
    }
    fun stepProfile(step: Int) = showProfile(DriveProfiles.step(profiles, app.settings.value.profile, step), step)
    fun selectTab(t: Tab) {
        menuOpen = false
        if (t == Tab.DRIVE && tab == Tab.DRIVE) {
            stepProfile(1)
            return
        }
        if (t != Tab.LOG || tab == Tab.LOG) openSession = null
        tab = t
    }

    // Editing a page: only while stopped. The rail becomes the editing toolbar until DONE. UNDO steps
    // back through the layout and LED strip (not the name).
    var editingId by remember { mutableStateOf<String?>(null) }
    var selectedWidget by remember { mutableStateOf<Int?>(null) }
    val undo = remember { mutableStateListOf<CustomProfile>() }
    var libraryOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var resetOpen by remember { mutableStateOf(false) }
    val parked = state.demo || state.speedMps < EDIT_MAX_SPEED_MPS
    fun updateCustom(id: String, change: (CustomProfile) -> CustomProfile) = app.settings.update { s ->
        s.copy(customProfiles = CustomLayouts.withDefaults(s.customProfiles).map { if (it.id == id) change(it) else it })
    }
    fun currentCustom(id: String) = CustomLayouts.withDefaults(app.settings.value.customProfiles).first { it.id == id }
    fun commitPage(id: String, change: (CustomProfile) -> CustomProfile) {
        val before = currentCustom(id)
        val after = change(before)
        if (after == before || !WidgetGrid.isValid(after.widgets)) return
        undo += before
        if (undo.size > 40) undo.removeAt(0)
        updateCustom(id) { after }
    }
    fun commitLayout(id: String, widgets: List<PlacedWidget>) = commitPage(id) { it.copy(widgets = widgets) }
    fun startEditing(id: String) {
        menuOpen = false
        if (!parked) {
            host.showMessage("Stop the car to edit a profile.")
            return
        }
        if (tab != Tab.DRIVE) openSession = null
        tab = Tab.DRIVE
        if (id != app.settings.value.profile) showProfile(id, if (DriveProfiles.indexOf(profiles, id) >= profileIndex) 1 else -1)
        editingId = id
        selectedWidget = null
        undo.clear()
    }
    fun stopEditing() {
        editingId = null
        selectedWidget = null
        libraryOpen = false
        renameOpen = false
        resetOpen = false
    }
    // Editing closes by itself if the car moves off.
    LaunchedEffect(editingId, parked) {
        if (editingId != null && !parked) {
            stopEditing()
            host.showMessage("Editing closed while moving. Your changes are saved.")
        }
    }

    // AUTO opens the head unit's own Android Auto app, with the Apex strip over it. The first time, it asks which
    // app that is, and about the strip; from then on it's one tap.
    var pickingApp by remember { mutableStateOf(false) }
    var openOncePicked by remember { mutableStateOf(false) }
    var offeringStrip by remember { mutableStateOf(false) }
    var openOnceBack by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    fun setAuto(change: (AutoApp) -> AutoApp) = app.settings.update { it.copy(autoApp = change(it.autoApp)) }
    fun allowStrip(): Boolean = app.strip.askPermission().also { found ->
        if (!found) host.showMessage("Open Android Settings > Apps > Special access > Display over other apps, and allow Apex.")
    }
    fun openAuto() {
        menuOpen = false
        val a = app.settings.value.autoApp
        when {
            a.component == null -> {
                openOncePicked = true
                pickingApp = true
            }
            a.strip != StripSize.OFF && !a.asked && !app.strip.allowed -> offeringStrip = true
            !app.strip.open() -> {
                host.showMessage("${a.name ?: "That app"} isn't on this head unit any more. Pick the one to open.")
                openOncePicked = true
                pickingApp = true
            }
        }
    }
    LaunchedEffect(pickingApp) { if (pickingApp) installed = withContext(Dispatchers.IO) { app.strip.apps() } }
    // Back from Android's page about the strip: carry on to Android Auto, whatever was decided there.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (openOnceBack) {
            openOnceBack = false
            openAuto()
        }
    }

    // Head unit Back button: close dialogs or editing, the menu or a replay, return to Drive and its
    // first profile, then leave.
    val firstProfile = profiles.first().id
    BackHandler(enabled = pickingApp || offeringStrip || editingId != null || menuOpen || openSession != null || tab != Tab.DRIVE || profile.id != firstProfile) {
        when {
            pickingApp -> pickingApp = false
            offeringStrip -> offeringStrip = false
            libraryOpen -> libraryOpen = false
            renameOpen -> renameOpen = false
            resetOpen -> resetOpen = false
            editingId != null -> stopEditing()
            menuOpen -> menuOpen = false
            openSession != null -> openSession = null
            tab != Tab.DRIVE -> tab = Tab.DRIVE
            else -> showProfile(firstProfile, -1)
        }
    }
    // Saved drives' distance for the odometer widget (the drive in progress is added live).
    val odometer = remember(sessions) {
        val real = sessions.filter { !it.inProgress && !it.demo }
        Odometer(real.sumOf { it.distanceM }, real.size)
    }
    val widgetActions = remember(host) {
        WidgetActions(
            host::refillCup, host::runLights, host::setLevel, host::toggleCoDriverVoice, host::stepRedline, host::stepSpeedAlarm, onRequestPermission,
            allowMusic = {
                if (!app.nowPlaying.openAccess()) host.showMessage("Open Android Settings > Apps > Special access > Notification access, and allow Apex.")
            },
            previousSong = app.nowPlaying::previous, playPause = app.nowPlaying::playPause, nextSong = app.nowPlaying::next,
        )
    }
    val widgetCtx = WidgetContext(
        state, units, settings.gHold, host.clock,
        ledMode = settings.ledMode, ledMaxSpeedMps = settings.ledMaxSpeedMps,
        map = map, records = records, perf = if (state.demo) perfDemo else perfReal, odometer = odometer, deviceTemp = deviceTemp,
        nowPlaying = nowPlaying, musicAccess = musicAccess,
        gearing = settings.gearing, redlineRpm = settings.redlineRpm, coDriverVoice = settings.coDriverVoice, speedAlarmMps = settings.speedAlarmMps,
        actions = widgetActions, onResetG = host::resetGStats,
    )
    val editingNow = editingId
    val editRail: (@Composable ColumnScope.() -> Unit)? = if (editingNow == null) null else {
        {
            val page = customs.firstOrNull { it.id == editingNow }
            EditRail(
                name = page?.name ?: "",
                canUndo = undo.isNotEmpty(),
                leds = page?.leds == true,
                onAdd = { libraryOpen = true },
                onUndo = {
                    undo.removeLastOrNull()?.let { prev -> updateCustom(editingNow) { it.copy(widgets = prev.widgets, leds = prev.leds) } }
                    selectedWidget = null
                },
                onLeds = { commitPage(editingNow) { it.copy(leds = !it.leds) } },
                onRename = { renameOpen = true },
                onReset = { resetOpen = true },
                onDone = ::stopEditing,
            )
        }
    }

    // The ignition sweep plays as Apex opens and again as the GPS locks on, unless it's switched off
    // or the car is moving.
    val gpsLocked by host.gpsLocked.collectAsStateWithLifecycle()
    var sweeps by remember { mutableIntStateOf(if (settings.startupSweep && state.speedMps < SWEEP_MAX_SPEED_MPS) 1 else 0) }
    LaunchedEffect(gpsLocked) {
        // Only a lock that has just happened, not one from while Apex was in the background.
        val fresh = gpsLocked > 0L && SystemClock.elapsedRealtime() - gpsLocked < 3_000
        if (fresh && settings.startupSweep && state.speedMps < SWEEP_MAX_SPEED_MPS) sweeps++
    }
    val ignition = rememberIgnition(sweeps)

    // Track mode: opening the Track screen turns the dash red (unless switched off in Setup).
    val trackMode = settings.trackRed && tab == Tab.TRACK
    ApexTheme(night, Skins.of(settings.skin), trackMode) {
        CompositionLocalProvider(LocalIgnition provides ignition) {
            DashScaffold(
                tab = tab,
                onTab = ::selectTab,
                state = state,
                clock = host.clock,
                banner = banner,
                message = message,
                onTabHold = { t ->
                    if (t == Tab.DRIVE) {
                        if (tab != Tab.DRIVE) openSession = null
                        tab = Tab.DRIVE
                        menuOpen = true
                    } else {
                        selectTab(t)
                    }
                },
                driveDots = profiles.size to profileIndex,
                onAuto = ::openAuto,
                railContent = editRail,
                overlay = {
                    val editing = editingId
                    when {
                        pickingApp -> AutoAppPicker(installed, settings.autoApp.component, onPick = { picked ->
                            pickingApp = false
                            setAuto { it.copy(component = picked.component, name = picked.name) }
                            if (openOncePicked) openAuto()
                        }, onDismiss = { pickingApp = false })
                        offeringStrip -> StripOffer(
                            onAllow = {
                                offeringStrip = false
                                setAuto { it.copy(asked = true) }
                                openOnceBack = allowStrip()
                            },
                            onSkip = {
                                offeringStrip = false
                                setAuto { it.copy(asked = true, strip = StripSize.OFF) }
                                openAuto()
                            },
                        )
                        editing != null && libraryOpen -> WidgetLibrary(widgetCtx, onPick = { type ->
                            libraryOpen = false
                            val layout = currentCustom(editing).widgets
                            val added = WidgetGrid.planAdd(layout, type)
                            if (added == null) {
                                host.showMessage("No room for that. Make something smaller or remove a widget first.")
                            } else {
                                commitLayout(editing, layout + added)
                                selectedWidget = added.id
                            }
                        }, onClose = { libraryOpen = false })
                        editing != null && renameOpen -> RenameDialog(customs.first { it.id == editing }.name, onSave = { name ->
                            renameOpen = false
                            if (name.isNotBlank()) {
                                updateCustom(editing) { it.copy(name = name) }
                                flashTrigger++
                            }
                        }, onDismiss = { renameOpen = false })
                        editing != null && resetOpen -> {
                            val name = customs.first { it.id == editing }.name
                            ConfirmDialog(
                                title = "Reset $name?",
                                body = "Its widgets and LED strip go back to how Apex first set them out. You can undo this.",
                                confirm = "RESET",
                                onConfirm = {
                                    resetOpen = false
                                    CustomLayouts.default(editing)?.let { d -> commitPage(editing) { it.copy(widgets = d.widgets, leds = d.leds) } }
                                    selectedWidget = null
                                },
                                onDismiss = { resetOpen = false },
                            )
                        }
                        menuOpen -> ProfileMenu(
                            profiles, profile.id, settings.profileSwipe,
                            onPick = { id ->
                                menuOpen = false
                                showProfile(id, if (DriveProfiles.indexOf(profiles, id) >= profileIndex) 1 else -1)
                            },
                            onDismiss = { menuOpen = false },
                            pages = customs,
                            onEdit = ::startEditing,
                        )
                    }
                },
            ) {
                when (tab) {
                    Tab.DRIVE -> DriveProfileTab(
                        profileId = profile.id,
                        direction = slideDir,
                        swipe = settings.profileSwipe && editingId == null,
                        onSwipe = ::stepProfile,
                        flashTrigger = flashTrigger,
                        flashName = profile.name,
                        count = profiles.size,
                        index = profileIndex,
                    ) { id ->
                        CustomProfilePage(
                            profile = customs.firstOrNull { it.id == id } ?: customs.first(),
                            ctx = widgetCtx,
                            editing = editingId == id,
                            selected = selectedWidget,
                            onSelect = { selectedWidget = it },
                            onLayout = { commitLayout(id, it) },
                            onHold = { startEditing(id) },
                        )
                    }
                    Tab.TRACK -> TrackScreen(
                        state = state,
                        map = map,
                        clock = host.clock,
                        units = units,
                        savedTracks = tracks.filter { it.demo == state.demo },
                        onSetHere = host::setStartFinishHere,
                        onTapMap = { local, tol ->
                            if (!host.setStartFinishAt(local, tol)) host.showMessage("Tap closer to your driving line.")
                        },
                        onSelectTrack = host::selectTrack,
                        onClearTrack = host::clearTrack,
                    )
                    Tab.TIMERS -> TimersScreen(state, if (state.demo) perfDemo else perfReal, units, host.clock, settings.rollout)
                    Tab.LOG -> {
                        val id = openSession
                        if (id == null) {
                            LogScreen(sessions, units, records) { openSession = it }
                        } else {
                            SessionDetailScreen(
                                id = id,
                                units = units,
                                load = host::loadReplay,
                                retime = host::retimeSession,
                                importAp = host::importApLog,
                                removeAp = host::removeApLog,
                                onExport = host::export,
                                onDelete = host::deleteSession,
                                onBack = { openSession = null },
                            )
                        }
                    }
                    Tab.SETUP -> {
                        var storage by remember { mutableLongStateOf(0L) }
                        LaunchedEffect(sessions) { storage = withContext(Dispatchers.IO) { app.sessions.totalBytes() } }
                        SetupScreen(
                            settings = settings,
                            state = state,
                            imuAvailable = host.imuAvailable,
                            tracks = tracks,
                            driveCount = sessions.size,
                            storageBytes = storage,
                            version = BuildConfig.VERSION_NAME,
                            actions = SetupActions(
                                update = app.settings::update,
                                deleteTrack = host::deleteTrack,
                                deleteAllDrives = host::deleteAllSessions,
                                resetDragBests = { app.perf.clear() },
                                recalibrateImu = host::recalibrateImu,
                                exit = onExit,
                                testVoice = host::testVoice,
                                testGreeting = host::testGreeting,
                                chooseAutoApp = {
                                    openOncePicked = false
                                    pickingApp = true
                                },
                                setStrip = { size ->
                                    setAuto { it.copy(strip = size, asked = true) }
                                    if (size != StripSize.OFF && !app.strip.allowed) allowStrip()
                                },
                            ),
                            night = night,
                        )
                    }
                }
            }
        }
    }
}
