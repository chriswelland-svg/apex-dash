package com.apexdash.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.model.Track
import com.apexdash.core.physics.ImuState
import com.apexdash.core.tyres.TyreScan
import com.apexdash.core.tyres.TyresState
import com.apexdash.core.tyres.Wheel
import com.apexdash.core.voice.Callouts
import com.apexdash.data.AppSettings
import com.apexdash.data.LedMode
import com.apexdash.data.NightMode
import com.apexdash.data.SkinId
import com.apexdash.data.VoiceMode
import com.apexdash.ui.components.ButtonStyle
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.DashButton
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Segmented
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.components.tileShape
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.Skin
import com.apexdash.ui.theme.Skins
import com.apexdash.ui.theme.u

private const val SETTING_H = 184f

class SetupActions(
    val update: ((AppSettings) -> AppSettings) -> Unit,
    val deleteTrack: (String) -> Unit,
    val deleteAllDrives: () -> Unit,
    val resetDragBests: () -> Unit,
    val recalibrateImu: () -> Unit,
    val exit: () -> Unit,
    val testVoice: () -> Unit = {},
    val testGreeting: () -> Unit = {},
    /** TYRE SENSORS' FIND: the next sensor whose pressure changes goes on the wheel. Null stops looking. */
    val findTyre: (Wheel?) -> Unit = {},
    val clearTyres: () -> Unit = {},
    /** The low warning (false) or the hot limit (true), a step up (true) or down. */
    val stepTyreLevel: (high: Boolean, up: Boolean) -> Unit = { _, _ -> },
    val requestBluetooth: () -> Unit = {},
)

/** The longest name the greeting takes. */
private const val MAX_GREET_NAME = 20

@Composable
fun SetupScreen(
    settings: AppSettings,
    state: DashState,
    imuAvailable: Boolean,
    tracks: List<Track>,
    driveCount: Int,
    storageBytes: Long,
    version: String,
    actions: SetupActions,
    night: Boolean = false,
    tyres: TyresState = TyresState(),
) {
    val p = LocalPalette.current
    var confirm by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.u)) {
            SkinPicker(settings.skin, night) { id -> actions.update { it.copy(skin = id) } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Setting("TRACK SCREEN COLORS", "Opening Track turns the dash red, like a race mode.", listOf("RED", "SKIN COLORS"),
                    if (settings.trackRed) 0 else 1, Modifier.weight(1f)) { i -> actions.update { it.copy(trackRed = i == 0) } }
                Setting("STARTUP SWEEP", "LEDs, needles and digits sweep up and back as Apex opens and as the GPS locks on.", listOf("ON", "OFF"),
                    if (settings.startupSweep) 0 else 1, Modifier.weight(1f)) { i -> actions.update { it.copy(startupSweep = i == 0) } }
            }
            GreetingSetting(settings, actions, onName = { naming = true }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                VoiceSetting(settings, actions, Modifier.weight(1f))
                Setting("DRIVE PROFILES", "Tap DRIVE to step through your profiles, hold it for the list. Hold a custom page to edit it. Swipe flips them too.",
                    listOf("SWIPE ON", "SWIPE OFF"), if (settings.profileSwipe) 0 else 1, Modifier.weight(1f)) { i ->
                    actions.update { it.copy(profileSwipe = i == 0) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Setting("G READOUTS", "Hold each peak for 1.5 s so it's easy to read, or show live values.", listOf("HOLD PEAK", "LIVE"),
                    if (settings.gHold) 0 else 1, Modifier.weight(1f)) { i -> actions.update { it.copy(gHold = i == 0) } }
                Setting("LED BAR", "What the LED strip shows, along the top of a page or as a widget.", listOf("G-LOAD", "SPEED", "OFF"),
                    settings.ledMode.ordinal, Modifier.weight(1f)) { i -> actions.update { it.copy(ledMode = LedMode.entries[i]) } }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Setting("UNITS", "Speed, distance and altitude.", listOf("MPH · FT", "KM/H · M"),
                    if (settings.units == UnitSystem.IMPERIAL) 0 else 1, Modifier.weight(1f)) { i ->
                    actions.update { it.copy(units = if (i == 0) UnitSystem.IMPERIAL else UnitSystem.METRIC) }
                }
                Setting("NIGHT MODE", "Auto dims the dash at sunset, worked out from your GPS position.", listOf("AUTO", "ON", "OFF"),
                    settings.nightMode.ordinal, Modifier.weight(1f)) { i -> actions.update { it.copy(nightMode = NightMode.entries[i]) } }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Setting("DEMO DRIVE", "A simulated track session so you can try everything while parked.", listOf("OFF", "1 HZ", "10 HZ"),
                    when {
                        !settings.demo -> 0
                        settings.demoRateHz < 5 -> 1
                        else -> 2
                    }, Modifier.weight(1f)) { i ->
                    actions.update { it.copy(demo = i > 0, demoRateHz = if (i == 2) 10.0 else 1.0) }
                }
                Setting("LAP DELTA AGAINST", "Which lap the live +/- compares you to.", listOf("ALL-TIME BEST", "SESSION BEST"),
                    if (settings.deltaVsAllTime) 0 else 1, Modifier.weight(1f)) { i -> actions.update { it.copy(deltaVsAllTime = i == 0) } }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Setting("DRAG TIMER START", "Drag strips start the clock after the first foot of movement (rollout).", listOf("INSTANT", "1-FT ROLLOUT"),
                    if (settings.rollout) 1 else 0, Modifier.weight(1f)) { i -> actions.update { it.copy(rollout = i == 1) } }
                Setting("FULL SCREEN", "Hides the head unit's own bars. Swipe in from an edge to bring them back.", listOf("ON", "OFF"),
                    if (settings.immersive) 0 else 1, Modifier.weight(1f)) { i -> actions.update { it.copy(immersive = i == 0) } }
            }
            run {
                val imuText = when {
                    !imuAvailable -> "This head unit has no motion sensor, so G-force comes from GPS. That works fine; it just updates once per GPS fix."
                    state.imuState == ImuState.READY -> "Motion sensor lined up with the car. G-force updates 50 times a second."
                    state.imuState == ImuState.UNUSABLE -> "The motion sensor gives unusable readings, so G-force comes from GPS."
                    state.imuState == ImuState.LEARNING -> "Learning which way is forward. Accelerate and brake in a straight line a few times."
                    else -> "Park on level ground for a few seconds so it can find which way is down."
                }
                Tile(Modifier.fillMaxWidth().height(SETTING_H.u), label = "MOTION SENSOR",
                    labelRight = if (!imuAvailable) "NOT FOUND" else state.imuState.name, labelRightColor = if (state.imuState == ImuState.READY) p.green else p.label) {
                    VSpace(8f)
                    DText(imuText, 21f, color = p.textDim, weight = FontWeight.Medium, maxLines = 3)
                    Spacer(Modifier.weight(1f))
                    VSpace(12f)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.u)) {
                        Segmented(listOf("USE IT", "GPS ONLY"), if (settings.imuEnabled) 0 else 1, { i -> actions.update { it.copy(imuEnabled = i == 0) } }, Modifier.weight(1f))
                        DashButton("RESET", actions.recalibrateImu, height = 58f)
                    }
                }
            }
            TyreSetupTile(settings, tyres, actions, onForget = { confirm = "tyres" })
            Tile(Modifier.fillMaxWidth(), label = "SAVED TRACKS", labelRight = "${tracks.count { !it.demo }}") {
                VSpace(10f)
                val real = tracks.filter { !it.demo }
                if (real.isEmpty()) {
                    DText("None yet. Set a start/finish line on the Track screen and it's saved here, then loads by itself when you return.", 21f, color = p.textDim, weight = FontWeight.Medium, maxLines = 2)
                }
                real.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().height(64.u).clip(RoundedCornerShape(4.u)).background(p.tileHi).padding(horizontal = 16.u),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DText(t.name, 26f, Modifier.weight(1f), p.text)
                        Label(t.bestLapMs?.let { "BEST ${Fmt.lapTime(it)}" } ?: "NO LAPS YET", color = p.textDim)
                        HSpace(16f)
                        DText("DELETE", 18f, Modifier.clickable { confirm = "track:${t.id}" }.padding(8.u), p.red, FontWeight.Bold, tracking = 0.1f)
                    }
                    VSpace(6f)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Tile(Modifier.weight(1f).height(170.u), label = "STORAGE") {
                    VSpace(10f)
                    DText("$driveCount drives · ${"%.1f".format(storageBytes / 1_048_576.0)} MB", 30f, color = p.text)
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.u)) {
                        DashButton("DELETE ALL DRIVES", { confirm = "drives" }, Modifier.weight(1f), ButtonStyle.DANGER, height = 56f, size = 19f)
                        DashButton("RESET DRAG BESTS", { confirm = "perf" }, Modifier.weight(1f), ButtonStyle.DANGER, height = 56f, size = 19f)
                    }
                }
                Tile(Modifier.weight(1f).height(170.u), label = "APEX", labelRight = "VERSION $version") {
                    VSpace(10f)
                    DText("GPS ${state.gps.status.name.lowercase()} · ${"%.1f".format(state.gps.hz)} Hz · ${state.gps.satellites ?: 0} satellites", 22f, color = p.textDim, weight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    DashButton("EXIT AND STOP RECORDING", actions.exit, Modifier.fillMaxWidth(), height = 56f, size = 19f)
                }
            }
            VSpace(4f)
        }
        confirm?.let { what ->
            val (title, body) = when {
                what == "drives" -> "Delete all drives?" to "Every recorded drive and its laps is removed from the head unit, with the roads CO-DRIVER learned from them. Saved tracks stay. This can't be undone."
                what == "perf" -> "Reset drag timer bests?" to "Your best 0-60, quarter mile and braking results are cleared."
                what == "tyres" -> "Forget the tyre sensors?" to "Apex stops reading them and forgets their cold pressures. FIND puts them back on their wheels any time."
                else -> "Delete this track?" to "Its start/finish line and best lap are removed. Drives that used it keep their lap times."
            }
            ConfirmDialog(title, body, if (what == "tyres") "FORGET" else "DELETE", onConfirm = {
                when {
                    what == "tyres" -> actions.clearTyres()
                    what == "drives" -> actions.deleteAllDrives()
                    what == "perf" -> actions.resetDragBests()
                    what.startsWith("track:") -> actions.deleteTrack(what.removePrefix("track:"))
                }
                confirm = null
            }, onDismiss = { confirm = null })
        }
        if (naming) {
            RenameDialog(
                settings.greetName,
                onSave = { name ->
                    actions.update { it.copy(greetName = name) }
                    naming = false
                },
                onDismiss = { naming = false },
                title = "Who should Apex greet?",
                hint = "Your name as you'd like it said. Leave it empty for just \"Hello\".",
                maxLength = MAX_GREET_NAME,
                capitals = false,
            )
        }
    }
}

/**
 * Which tyre sensor is on which wheel, and when to warn. FIND on a wheel listens for a sensor whose pressure
 * changes, so unscrewing that wheel's sensor a turn (or letting a little air out) is all it takes.
 */
@Composable
internal fun TyreSetupTile(settings: AppSettings, tyres: TyresState, actions: SetupActions, onForget: () -> Unit) {
    val p = LocalPalette.current
    val units = settings.units
    val problem = tyres.scan.takeIf { !tyres.demo && it != TyreScan.LISTENING && it != TyreScan.OFF }
    val heard = tyres.others.size + tyres.wheels.size
    val (right, rightColor) = when {
        tyres.demo -> "DEMO" to p.blue
        problem != null -> problem.words to p.amber
        tyres.scan == TyreScan.LISTENING -> (if (heard == 0) "LISTENING" else "HEARING $heard") to p.green
        else -> tyres.scan.words to p.label
    }
    val finding = tyres.finding
    Tile(Modifier.fillMaxWidth(), label = "TYRE SENSORS", labelRight = right, labelRightColor = rightColor) {
        VSpace(8f)
        val hint = when {
            tyres.demo -> "The demo car has made-up sensors. Turn DEMO DRIVE off to set up yours."
            finding != null -> "Now unscrew the ${finding.words} sensor a turn, or let a little air out: Apex spots the change. Then screw it back on."
            problem == TyreScan.NO_PERMISSION -> "Apex needs Bluetooth access to hear the sensors. Tap ALLOW, then FIND on each wheel."
            else -> "Bluetooth valve caps that work with the TPMSII or SYTPMS app. Tap FIND on a wheel, then unscrew that wheel's sensor."
        }
        DText(hint, 21f, color = if (finding != null) p.text else p.textDim, weight = FontWeight.Medium, maxLines = 2)
        VSpace(12f)
        Row(Modifier.fillMaxWidth().height(104.u), horizontalArrangement = Arrangement.spacedBy(10.u)) {
            for (w in Wheel.entries) {
                WheelSlot(w, tyres, settings.tyres.sensors[w], units, enabled = !tyres.demo && problem == null, Modifier.weight(1f).fillMaxHeight()) {
                    actions.findTyre(if (finding == w) null else w)
                }
            }
        }
        VSpace(12f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.u), verticalAlignment = Alignment.Bottom) {
            val unit = Fmt.pressureUnit(units)
            LevelStepper("WARN UNDER", "${Fmt.pressure(settings.tyres.lowKpa, units)} $unit", { actions.stepTyreLevel(false, false) }, { actions.stepTyreLevel(false, true) })
            LevelStepper("HOT LIMIT", "${Fmt.pressure(settings.tyres.highKpa, units)} $unit", { actions.stepTyreLevel(true, false) }, { actions.stepTyreLevel(true, true) })
            Spacer(Modifier.weight(1f))
            if (problem == TyreScan.NO_PERMISSION) DashButton("ALLOW", actions.requestBluetooth, style = ButtonStyle.PRIMARY, height = 58f, size = 19f)
            if (settings.tyres.sensors.isNotEmpty()) DashButton("FORGET", onForget, style = ButtonStyle.DANGER, height = 58f, size = 19f)
        }
        val others = tyres.others
        if (!tyres.demo && others.isNotEmpty()) {
            VSpace(10f)
            val list = others.take(4).joinToString("  ·  ") { "${it.tag} ${Fmt.pressure(it.kpa, units)} ${Fmt.pressureUnit(units)}" }
            DText("Also hearing: $list" + if (others.size > 4) "  ·  ${others.size - 4} more" else "", 18f, color = p.textDim, weight = FontWeight.Medium)
        }
    }
}

/** One wheel in TYRE SENSORS: its sensor and pressure, and FIND. [id] is the sensor Setup has for it. */
@Composable
private fun WheelSlot(w: Wheel, tyres: TyresState, id: String?, units: UnitSystem, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val finding = tyres.finding == w
    val info = tyres.wheels[w]
    val assigned = w in tyres.assigned
    val shape = controlShape()
    Column(
        modifier
            .clip(shape)
            .background(p.tileHi)
            .border(if (finding) 3.u else 1.u, if (finding) p.accent else p.tileBorder, shape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.u, vertical = 10.u),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(w.label, Modifier.weight(1f), size = 15f)
            val action = when {
                finding -> "LISTENING…"
                !enabled -> ""
                assigned -> "FIND AGAIN"
                else -> "FIND"
            }
            DText(action, 15f, color = p.accent, tracking = 0.1f)
        }
        DText(
            when {
                info != null -> "${Fmt.pressure(info.kpa, units)} ${Fmt.pressureUnit(units)}"
                assigned -> "NOT HEARD YET"
                else -> "NO SENSOR"
            },
            28f, color = if (info != null) p.text else p.faint,
        )
        val tag = info?.tag ?: id?.filter { it.isLetterOrDigit() }?.takeLast(6)?.uppercase()
        DText(tag?.let { "SENSOR $it" } ?: "", 15f, color = p.textDim, weight = FontWeight.SemiBold, tracking = 0.06f)
    }
}

/** A warning level with − and + either side. */
@Composable
private fun LevelStepper(label: String, value: String, down: () -> Unit, up: () -> Unit) {
    Column {
        Label(label, size = 15f)
        VSpace(6f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            DashButton("−", down, height = 54f, size = 26f)
            Box(Modifier.width(150.u), contentAlignment = Alignment.Center) { DText(value, 26f) }
            DashButton("+", up, height = 54f, size = 26f)
        }
    }
}

/** Three live previews, each drawn in its own skin. */
@Composable
private fun SkinPicker(current: SkinId, night: Boolean, onPick: (SkinId) -> Unit) {
    Tile(Modifier.fillMaxWidth(), label = "SKIN") {
        VSpace(10f)
        Row(Modifier.fillMaxWidth().height(150.u), horizontalArrangement = Arrangement.spacedBy(10.u)) {
            Skins.all.forEach { s ->
                SkinCard(s, s.id == current, night, { onPick(s.id) }, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun SkinCard(skin: Skin, selected: Boolean, night: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val sp = skin.palette(night)
    CompositionLocalProvider(LocalSkin provides skin, LocalPalette provides sp) {
        val shape = tileShape()
        Box(
            modifier
                .clip(shape)
                .clickable(onClick = onClick)
                .then(if (selected) Modifier.border(3.u, sp.accent, shape) else Modifier),
        ) {
            Tile(Modifier.fillMaxSize(), label = skin.title, labelRight = if (selected) "IN USE" else null, labelRightColor = sp.accent) {
                VSpace(10f)
                LedBar(0.75f, Modifier.fillMaxWidth().height(12.u), segments = 16)
                VSpace(8f)
                DText(skin.tagline, 16f, color = sp.textDim, weight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Numeric("0.84", 46f, color = sp.text)
                    HSpace(5f)
                    DText("G", 19f, Modifier.padding(bottom = 6.u), sp.label, FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun VoiceSetting(settings: AppSettings, actions: SetupActions, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier.height(SETTING_H.u), label = "VOICE CALLOUTS") {
        VSpace(8f)
        DText("Reads out lap times (and drag and rolling times on ALL) through the car's speakers, like a sat-nav.", 21f,
            color = p.textDim, weight = FontWeight.Medium, maxLines = 2)
        Spacer(Modifier.weight(1f))
        VSpace(12f)
        Row(horizontalArrangement = Arrangement.spacedBy(10.u)) {
            Segmented(listOf("OFF", "LAPS", "ALL"), settings.voice.ordinal, { i -> actions.update { it.copy(voice = VoiceMode.entries[i]) } }, Modifier.weight(1f))
            DashButton("TEST", actions.testVoice, height = 58f)
        }
    }
}

@Composable
private fun GreetingSetting(settings: AppSettings, actions: SetupActions, onName: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val hello = Callouts.greeting(settings.greetName).removeSuffix(".")
    Tile(modifier.height(SETTING_H.u), label = "VOICE GREETING") {
        VSpace(8f)
        DText("Says \"$hello\" when the GPS locks on. NAME changes who it greets; TEST plays it.", 21f,
            color = p.textDim, weight = FontWeight.Medium, maxLines = 2)
        Spacer(Modifier.weight(1f))
        VSpace(12f)
        Row(horizontalArrangement = Arrangement.spacedBy(10.u)) {
            Segmented(listOf("ON", "OFF"), if (settings.greeting) 0 else 1, { i -> actions.update { it.copy(greeting = i == 0) } }, Modifier.weight(1f))
            DashButton("NAME", onName, height = 58f)
            DashButton("TEST", actions.testGreeting, height = 58f)
        }
    }
}

@Composable
private fun Setting(title: String, hint: String, options: List<String>, selected: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    Tile(modifier.height(SETTING_H.u), label = title) {
        VSpace(8f)
        DText(hint, 21f, color = p.textDim, weight = FontWeight.Medium, maxLines = 2)
        Spacer(Modifier.weight(1f))
        VSpace(12f)
        Segmented(options, selected, onSelect, Modifier.fillMaxWidth())
    }
}
