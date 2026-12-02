package com.apexdash.ui

import android.content.ComponentName
import android.content.Intent
import android.os.Build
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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.ApexApp
import com.apexdash.BuildConfig
import com.apexdash.data.CustomLayouts
import com.apexdash.data.CustomProfile
import com.apexdash.data.DriveProfiles
import com.apexdash.data.PlacedWidget
import com.apexdash.data.WidgetGrid
import com.apexdash.service.MediaListenerService
import com.apexdash.ui.screens.ConfirmDialog
import com.apexdash.ui.screens.CustomProfilePage
import com.apexdash.ui.screens.DashScaffold
import com.apexdash.ui.screens.DriveProfileTab
import com.apexdash.ui.screens.EditRail
import com.apexdash.ui.screens.RenameDialog
import com.apexdash.ui.screens.WidgetContext
import com.apexdash.ui.screens.WidgetLibrary
import com.apexdash.ui.screens.DriveScreen
import com.apexdash.ui.screens.DrivingScreen
import com.apexdash.ui.screens.GScreen
import com.apexdash.ui.screens.LogScreen
import com.apexdash.ui.screens.MusicUi
import com.apexdash.ui.screens.ProfileMenu
import com.apexdash.ui.screens.SessionDetailScreen
import com.apexdash.ui.screens.SetupActions
import com.apexdash.ui.screens.SetupScreen
import com.apexdash.ui.screens.Tab
import com.apexdash.ui.screens.TimersScreen
import com.apexdash.ui.screens.TrackScreen
import com.apexdash.ui.theme.ApexTheme
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.Skins
import com.apexdash.ui.theme.rememberIgnition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Custom profiles can only be edited below this speed (about 7 mph); editing closes above it. */
private const val EDIT_MAX_SPEED_MPS = 3.0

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
    val nowPlaying by app.nowPlaying.state.collectAsStateWithLifecycle()
    val musicAccess by app.nowPlaying.access.collectAsStateWithLifecycle()
    val context = LocalContext.current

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

    // Editing a custom profile: only while stopped. The rail becomes the editing toolbar until DONE.
    var editingId by remember { mutableStateOf<String?>(null) }
    var selectedWidget by remember { mutableStateOf<Int?>(null) }
    val undo = remember { mutableStateListOf<List<PlacedWidget>>() }
    var libraryOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var resetOpen by remember { mutableStateOf(false) }
    val parked = state.demo || state.speedMps < EDIT_MAX_SPEED_MPS
    fun updateCustom(id: String, change: (CustomProfile) -> CustomProfile) = app.settings.update { s ->
        s.copy(customProfiles = CustomLayouts.withDefaults(s.customProfiles).map { if (it.id == id) change(it) else it })
    }
    fun currentCustom(id: String) = CustomLayouts.withDefaults(app.settings.value.customProfiles).first { it.id == id }
    fun commitLayout(id: String, widgets: List<PlacedWidget>) {
        val before = currentCustom(id).widgets
        if (widgets == before || !WidgetGrid.isValid(widgets)) return
        undo += before
        if (undo.size > 40) undo.removeAt(0)
        updateCustom(id) { it.copy(widgets = widgets) }
    }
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

    // Head unit Back button: close dialogs or editing, the menu or a replay, return to Drive and its
    // first profile, then leave.
    val firstProfile = profiles.first().id
    BackHandler(enabled = editingId != null || menuOpen || openSession != null || tab != Tab.DRIVE || profile.id != firstProfile) {
        when {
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
    val widgetCtx = WidgetContext(
        state, units, settings.gHold, host.clock,
        music = if (settings.musicTile) MusicUi(nowPlaying, musicAccess, app.nowPlaying::previous, app.nowPlaying::playPause, app.nowPlaying::next) else null,
        ledMode = settings.ledMode, ledMaxSpeedMps = settings.ledMaxSpeedMps, onResetG = host::resetGStats,
    )
    val editingNow = editingId
    val editRail: (@Composable ColumnScope.() -> Unit)? = if (editingNow == null) null else {
        {
            EditRail(
                name = customs.firstOrNull { it.id == editingNow }?.name ?: "",
                canUndo = undo.isNotEmpty(),
                onAdd = { libraryOpen = true },
                onUndo = {
                    undo.removeLastOrNull()?.let { prev -> updateCustom(editingNow) { it.copy(widgets = prev) } }
                    selectedWidget = null
                },
                onRename = { renameOpen = true },
                onReset = { resetOpen = true },
                onDone = ::stopEditing,
            )
        }
    }

    // The ignition sweep plays as Apex opens, unless it's switched off or the car is already moving.
    val ignition = rememberIgnition(remember { settings.startupSweep && state.speedMps < 2.0 })

    val openMusicAccess = {
        val detail = Build.VERSION.SDK_INT >= 30
        val intent = if (detail) {
            Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, MediaListenerService::class.java).flattenToString())
        } else {
            Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: Exception) {
                host.showMessage("Open Android Settings > Apps > Special access > Notification access, and allow Apex.")
            }
        }
    }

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
                railContent = editRail,
                overlay = {
                    val editing = editingId
                    when {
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
                                body = "Its widgets go back to how Apex first set them out. You can undo this.",
                                confirm = "RESET",
                                onConfirm = {
                                    resetOpen = false
                                    CustomLayouts.default(editing)?.let { d -> commitLayout(editing, d.widgets) }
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
                            custom = customs,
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
                        val custom = customs.firstOrNull { it.id == id }
                        when {
                            custom != null -> CustomProfilePage(
                                profile = custom,
                                ctx = widgetCtx,
                                editing = editingId == id,
                                selected = selectedWidget,
                                onSelect = { selectedWidget = it },
                                onLayout = { commitLayout(id, it) },
                                onHold = { startEditing(id) },
                            )
                            id == DriveProfiles.G_FORCE -> GScreen(state, units, host.clock, settings.gHold, host::resetGStats)
                            id == DriveProfiles.METRICS -> DrivingScreen(state, units, settings.gHold)
                            else -> DriveScreen(
                                state, units, settings.ledMode, settings.ledMaxSpeedMps, settings.gHold, onRequestPermission,
                                music = widgetCtx.music,
                            )
                        }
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
                                deleteAllDrives = { app.sessions.deleteAll() },
                                resetDragBests = { app.perf.clear() },
                                recalibrateImu = host::recalibrateImu,
                                exit = onExit,
                                testVoice = host::testVoice,
                                openMusicAccess = openMusicAccess,
                            ),
                            night = night,
                            musicAccess = musicAccess,
                        )
                    }
                }
            }
        }
    }
}
