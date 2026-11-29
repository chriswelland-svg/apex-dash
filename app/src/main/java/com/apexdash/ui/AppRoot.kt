package com.apexdash.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.ApexApp
import com.apexdash.BuildConfig
import com.apexdash.ui.screens.DashScaffold
import com.apexdash.ui.screens.DriveScreen
import com.apexdash.ui.screens.DrivingScreen
import com.apexdash.ui.screens.GScreen
import com.apexdash.ui.screens.LogScreen
import com.apexdash.ui.screens.SessionDetailScreen
import com.apexdash.ui.screens.SetupActions
import com.apexdash.ui.screens.SetupScreen
import com.apexdash.ui.screens.Tab
import com.apexdash.ui.screens.TimersScreen
import com.apexdash.ui.screens.TrackScreen
import com.apexdash.ui.theme.ApexTheme
import com.apexdash.ui.theme.Skins
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

    var tab by rememberSaveable { mutableStateOf(Tab.DRIVE) }
    var openSession by rememberSaveable { mutableStateOf<String?>(null) }
    val units = settings.units

    // Head unit Back button: close a replay, then return to Drive, then leave (recording carries on).
    BackHandler(enabled = openSession != null || tab != Tab.DRIVE) {
        if (openSession != null) openSession = null else tab = Tab.DRIVE
    }

    // Track mode: opening the Track screen turns the dash red (unless switched off in Setup).
    val trackMode = settings.trackRed && tab == Tab.TRACK
    ApexTheme(night, Skins.of(settings.skin), trackMode) {
        DashScaffold(
            tab = tab,
            onTab = {
                if (it != Tab.LOG || tab == Tab.LOG) openSession = null
                tab = it
            },
            state = state,
            clock = host.clock,
            banner = banner,
            message = message,
        ) {
            when (tab) {
                Tab.DRIVE -> DriveScreen(state, units, settings.ledMode, settings.ledMaxSpeedMps, settings.gHold, onRequestPermission)
                Tab.G -> GScreen(state, units, host.clock, settings.gHold, host::resetGStats)
                Tab.DRIVING -> DrivingScreen(state, units, settings.gHold)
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
                        LogScreen(sessions, units) { openSession = it }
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
                        ),
                        night = night,
                    )
                }
            }
        }
    }
}
