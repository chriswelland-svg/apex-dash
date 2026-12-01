package com.apexdash.ui

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.ApexApp
import com.apexdash.BuildConfig
import com.apexdash.data.DriveProfiles
import com.apexdash.service.MediaListenerService
import com.apexdash.ui.screens.DashScaffold
import com.apexdash.ui.screens.DriveProfileTab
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
    val profiles = remember(settings.profileOrder) { DriveProfiles.all(settings.profileOrder) }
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

    // Head unit Back button: close the menu or a replay, return to Drive and its first profile, then leave.
    val firstProfile = profiles.first().id
    BackHandler(enabled = menuOpen || openSession != null || tab != Tab.DRIVE || profile.id != firstProfile) {
        when {
            menuOpen -> menuOpen = false
            openSession != null -> openSession = null
            tab != Tab.DRIVE -> tab = Tab.DRIVE
            else -> showProfile(firstProfile, -1)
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
                overlay = {
                    if (menuOpen) {
                        ProfileMenu(profiles, profile.id, settings.profileSwipe, onPick = { id ->
                            menuOpen = false
                            showProfile(id, if (DriveProfiles.indexOf(profiles, id) >= profileIndex) 1 else -1)
                        }, onDismiss = { menuOpen = false })
                    }
                },
            ) {
                when (tab) {
                    Tab.DRIVE -> DriveProfileTab(
                        profileId = profile.id,
                        direction = slideDir,
                        swipe = settings.profileSwipe,
                        onSwipe = ::stepProfile,
                        flashTrigger = flashTrigger,
                        flashName = profile.name,
                        count = profiles.size,
                        index = profileIndex,
                    ) { id ->
                        when (id) {
                            DriveProfiles.G_FORCE -> GScreen(state, units, host.clock, settings.gHold, host::resetGStats)
                            DriveProfiles.METRICS -> DrivingScreen(state, units, settings.gHold)
                            else -> DriveScreen(
                                state, units, settings.ledMode, settings.ledMaxSpeedMps, settings.gHold, onRequestPermission,
                                music = if (settings.musicTile) {
                                    MusicUi(nowPlaying, musicAccess, app.nowPlaying::previous, app.nowPlaying::playPause, app.nowPlaying::next)
                                } else null,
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
