package com.apexdash.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.analysis.Records
import com.apexdash.core.aplog.ApOverlay
import com.apexdash.core.aplog.ApRole
import com.apexdash.core.engine.LapG
import com.apexdash.core.engine.MapModel
import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.geo.Vec2
import com.apexdash.core.gforce.GInfo
import com.apexdash.core.model.GVec
import com.apexdash.core.model.SessionMeta
import com.apexdash.ui.components.ButtonStyle
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.DashButton
import com.apexdash.ui.components.GCircle
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Segmented
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.TrackMap
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.u
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun LogScreen(
    sessions: List<SessionMeta>,
    units: UnitSystem,
    records: Records? = null,
    showRecords: Boolean = false,
    onOpen: (String) -> Unit,
) {
    val p = LocalPalette.current
    var recordsView by rememberSaveable { mutableStateOf(showRecords) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(48.u), verticalAlignment = Alignment.CenterVertically) {
            Segmented(listOf("DRIVES", "RECORDS"), if (recordsView) 1 else 0, { recordsView = it == 1 }, Modifier.width(340.u), height = 46f, size = 18f)
            Spacer(Modifier.weight(1f))
            val right = when {
                recordsView -> records?.takeIf { it.drives.isNotEmpty() }?.let { "FROM YOUR SAVED DRIVES" } ?: ""
                sessions.isEmpty() -> ""
                sessions.size == 1 -> "1 SAVED DRIVE"
                else -> "${sessions.size} SAVED DRIVES"
            }
            Label(right, color = p.textDim, size = 18f)
        }
        VSpace(8f)
        if (recordsView) {
            RecordsView(records, units, Modifier.fillMaxSize())
        } else if (sessions.isEmpty()) {
            Tile(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        DText("No drives yet", 44f, color = p.text)
                        VSpace(12f)
                        DText("Drives record by themselves once you're moving.", 24f, color = p.textDim, weight = FontWeight.Medium)
                        VSpace(6f)
                        DText("To try it while parked, turn on Demo drive in Setup.", 24f, color = p.textDim, weight = FontWeight.Medium)
                    }
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                items(sessions, key = { it.id }) { SessionRow(it, units) { onOpen(it.id) } }
            }
        }
    }
}

@Composable
private fun SessionRow(m: SessionMeta, units: UnitSystem, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(5.u)
    val date = Date(m.startUtc)
    Row(
        Modifier
            .fillMaxWidth()
            .height(108.u)
            .clip(shape)
            .background(p.tile)
            .border(1.u, p.tileBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(150.u)) {
            Label(SimpleDateFormat("EEE d MMM", Locale.US).format(date))
            VSpace(6f)
            Row(verticalAlignment = Alignment.Bottom) {
                Numeric(SimpleDateFormat("h:mm", Locale.US).format(date), 38f)
                HSpace(4f)
                DText(SimpleDateFormat("a", Locale.US).format(date), 16f, Modifier.padding(bottom = 4.u), p.label, FontWeight.SemiBold)
            }
        }
        Box(Modifier.width(1.u).fillMaxHeight().padding(vertical = 18.u).background(p.tileBorder))
        HSpace(22f)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DText(m.trackName ?: "DRIVE", 32f, color = p.text)
                if (m.demo) {
                    HSpace(12f)
                    Chip("DEMO", p.blue)
                }
                if (m.apLog != null) {
                    HSpace(12f)
                    Chip("AP LOG", p.accent)
                }
            }
            VSpace(6f)
            val parts = listOfNotNull(
                "${Fmt.distance(m.distanceM, units)} ${Fmt.distanceUnit(units)}",
                Fmt.duration(m.durationMs),
                m.laps.size.takeIf { it > 0 }?.let { if (it == 1) "1 LAP" else "$it LAPS" },
                m.perf.size.takeIf { it > 0 }?.let { if (it == 1) "1 TIMED RUN" else "$it TIMED RUNS" },
            )
            Label(parts.joinToString("  ·  "), color = p.textDim)
        }
        RowStat("MAX", "${Fmt.speed(m.maxSpeedMps, units)}", Fmt.speedUnit(units))
        HSpace(34f)
        RowStat("BEST LAP", m.bestLapMs?.let { Fmt.lapTime(it) } ?: "—", null, p.purple.takeIf { m.bestLapMs != null })
        HSpace(34f)
        RowStat("PEAK G", Fmt.g(m.peakG), null)
        HSpace(20f)
        DText("›", 48f, color = p.label)
    }
}

@Composable
private fun RowStat(label: String, value: String, unit: String?, color: Color? = null) {
    val p = LocalPalette.current
    Column(horizontalAlignment = Alignment.End) {
        Label(label, size = 14f)
        VSpace(4f)
        Row(verticalAlignment = Alignment.Bottom) {
            Numeric(value, 34f, color = color ?: p.text)
            if (unit != null) {
                HSpace(4f)
                DText(unit, 15f, Modifier.padding(bottom = 3.u), p.label, FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun Chip(text: String, color: Color) {
    Box(
        Modifier.clip(RoundedCornerShape(3.u)).background(color.copy(alpha = 0.18f)).padding(horizontal = 8.u, vertical = 4.u),
    ) { DText(text, 15f, color = color, weight = FontWeight.Bold, tracking = 0.1f) }
}

/** Loads a saved drive and shows the replay. */
@Composable
fun SessionDetailScreen(
    id: String,
    units: UnitSystem,
    load: suspend (String) -> ReplayModel?,
    retime: suspend (ReplayModel, Vec2, Double) -> ReplayModel?,
    importAp: suspend (ReplayModel, Uri) -> ReplayModel?,
    removeAp: suspend (ReplayModel) -> ReplayModel,
    onExport: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    var model by remember(id) { mutableStateOf<ReplayModel?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        model = load(id)
        failed = model == null
    }
    val scope = rememberCoroutineScope()
    // The system file picker: the Accessport's CSV is usually on a USB stick or in Downloads.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val current = model
        if (uri != null && current != null) scope.launch { importAp(current, uri)?.let { model = it } }
    }
    val m = model
    if (m == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            DText(if (failed) "This drive couldn't be opened" else "LOADING…", 32f, color = p.label)
        }
        if (failed) Box(Modifier.fillMaxSize().padding(20.u), contentAlignment = Alignment.TopStart) { DashButton("‹ BACK", onBack, style = ButtonStyle.GHOST) }
        return
    }
    SessionDetailContent(
        model = m,
        units = units,
        onBack = onBack,
        onExport = { gpx -> onExport(id, gpx) },
        onDelete = { onDelete(id); onBack() },
        onPlaceLine = { local, tol -> scope.launch { retime(m, local, tol)?.let { model = it } } },
        onAddApLog = { picker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream", "*/*")) },
        onRemoveApLog = { scope.launch { model = removeAp(m) } },
    )
}

@Composable
fun SessionDetailContent(
    model: ReplayModel,
    units: UnitSystem,
    onBack: () -> Unit,
    onExport: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onPlaceLine: (Vec2, Double) -> Unit,
    onAddApLog: () -> Unit = {},
    onRemoveApLog: () -> Unit = {},
    initialLap: Int? = null,
    initialIndex: Int? = null,
    initialView: ReplayView = ReplayView.LAPS,
) {
    val p = LocalPalette.current
    val meta = model.meta
    val bestIdx = model.bestLap
    var view by remember { mutableStateOf(initialView) }
    var selectedLap by remember(model) { mutableStateOf(initialLap ?: bestIdx) }
    var selectedCorner by remember(model) { mutableStateOf<Int?>(null) }
    // Corners always look at a lap when there are laps; compare sets a lap against the best one.
    val compareB = if (view == ReplayView.COMPARE) compareLap(model, selectedLap) else null
    val shownLap: Int? = when (view) {
        ReplayView.LAPS -> selectedLap
        ReplayView.CORNERS -> if (meta.laps.isEmpty()) null else (selectedLap ?: bestIdx)
        ReplayView.COMPARE -> compareB
    }
    val comparison = remember(model, bestIdx, compareB) { if (bestIdx != null && compareB != null) model.compare(bestIdx, compareB) else null }
    val range = shownLap?.let { model.lapRanges.getOrNull(it) } ?: (0..(model.samples.size - 1).coerceAtLeast(0))
    var index by remember(model, shownLap) { mutableIntStateOf(initialIndex ?: range.first) }
    var playing by remember { mutableStateOf(false) }
    var placing by remember(model) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val gInfo = remember(model, range) { model.gInfo(range) }
    val at = index.coerceIn(0, (model.samples.size - 1).coerceAtLeast(0))
    val cursorM = comparison?.distOfSample(at.coerceIn(range))

    LaunchedEffect(playing, range) {
        while (playing && model.samples.isNotEmpty()) {
            delay(40)
            val cur = model.samples[index.coerceIn(range)].fix.elapsedMs
            var next = index
            while (next < range.last && model.samples[next].fix.elapsedMs < cur + 40 * REPLAY_SPEED) next++
            index = if (next >= range.last) range.first else next
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(64.u), verticalAlignment = Alignment.CenterVertically) {
                DashButton("‹ BACK", onBack, style = ButtonStyle.GHOST, height = 60f)
                HSpace(20f)
                Column(Modifier.weight(1f)) {
                    DText(meta.trackName ?: "DRIVE", 32f, color = p.text)
                    VSpace(4f)
                    Label(
                        SimpleDateFormat("EEE d MMM yyyy · h:mm a", Locale.US).format(Date(meta.startUtc)) +
                            "  ·  ${Fmt.distance(meta.distanceM, units)} ${Fmt.distanceUnit(units)}  ·  ${Fmt.duration(meta.durationMs)}",
                        color = p.textDim,
                    )
                }
                DashButton(
                    when {
                        placing -> "CANCEL"
                        meta.laps.isEmpty() -> "SET LINE"
                        else -> "MOVE LINE"
                    },
                    { placing = !placing },
                    style = if (meta.laps.isEmpty() && !placing) ButtonStyle.PRIMARY else ButtonStyle.SECONDARY,
                    height = 60f,
                )
                HSpace(10f)
                DashButton("GPX", { onExport(true) }, height = 60f)
                HSpace(10f)
                DashButton("CSV", { onExport(false) }, height = 60f)
                HSpace(10f)
                DashButton("DELETE", { confirmDelete = true }, style = ButtonStyle.DANGER, height = 60f)
            }
            VSpace(10f)
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Tile(Modifier.weight(1.55f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().height(44.u), verticalAlignment = Alignment.CenterVertically) {
                        if (placing) {
                            Label("TAP YOUR LINE WHERE START/FINISH IS", Modifier.weight(1f), color = p.accent)
                        } else {
                            Segmented(ReplayView.entries.map { it.label }, view.ordinal, { view = ReplayView.entries[it]; playing = false }, Modifier.width(430.u), height = 44f, size = 18f)
                            Spacer(Modifier.weight(1f))
                            Label(shownLap?.let { "LAP ${meta.laps[it].number}" } ?: "WHOLE DRIVE", color = p.text)
                        }
                    }
                    VSpace(8f)
                    val mapModel = remember(model) {
                        MapModel(0, model.path, null, null, model.gates, null, null, meta.trackId != null)
                    }
                    val markers = if (view == ReplayView.CORNERS) cornerMarkers(model, shownLap, p, selectedCorner) else emptyList()
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        TrackMap(
                            mapModel,
                            Modifier.fillMaxSize(),
                            rotateToFit = true,
                            highlight = range,
                            cursor = if (model.samples.isNotEmpty()) model.position(at) else null,
                            onTap = if (placing) { local, tol -> placing = false; onPlaceLine(local, tol) } else null,
                            secondary = if (comparison != null && bestIdx != null) model.lapRanges.getOrNull(bestIdx) else null,
                            ghost = if (comparison != null && cursorM != null) comparison.aPointAt(cursorM) else null,
                            markers = markers,
                        )
                    }
                    VSpace(8f)
                    if (comparison != null && cursorM != null) {
                        CompareTrace(comparison, cursorM, model.corners?.corners ?: emptyList(), { d -> index = comparison.sampleAt(d); playing = false },
                            Modifier.fillMaxWidth().height((30 + 42 * 3).u))
                    } else {
                        val lanes = remember(model, range, p) { traceLanes(model, range, p) }
                        ReplayTrace(model, range, at, lanes, { index = it; playing = false }, Modifier.fillMaxWidth().height((30 + 42 * lanes.size).u))
                    }
                    VSpace(6f)
                    Scrubber(at, range, model, { index = it }, playing) { playing = !playing }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                    when (view) {
                        ReplayView.LAPS -> {
                            CursorPanel(model, at, gInfo, units, Modifier.fillMaxWidth().height(226.u))
                            val ap = model.ap
                            if (ap != null) {
                                EnginePanel(ap, model.timeS(at), onRemoveApLog, Modifier.fillMaxWidth())
                            } else {
                                ApPrompt(onAddApLog, Modifier.fillMaxWidth().height(100.u))
                            }
                            LapTable(model, selectedLap, bestIdx, Modifier.weight(1f).fillMaxWidth()) { selectedLap = it }
                        }
                        ReplayView.CORNERS -> CornerTable(
                            model, shownLap, units, selectedCorner,
                            onCorner = { ci, sample -> selectedCorner = ci; index = sample; playing = false },
                            onLap = { selectedLap = it; selectedCorner = null },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                        ReplayView.COMPARE -> if (comparison != null && bestIdx != null && compareB != null) {
                            ComparePanel(model, comparison, bestIdx, compareB, cursorM ?: 0.0, units, { selectedLap = it }, Modifier.fillMaxWidth().height(300.u))
                            CornerGains(model.corners, bestIdx, compareB, Modifier.fillMaxWidth().weight(1f))
                        } else {
                            Tile(Modifier.fillMaxWidth().weight(1f), label = "COMPARE") {
                                VSpace(10f)
                                DText("Lap compare needs two timed laps. Use SET LINE to place a start/finish line and time this drive.", 21f,
                                    color = p.textDim, weight = FontWeight.Medium, maxLines = 3)
                            }
                        }
                    }
                }
            }
        }
        if (confirmDelete) {
            ConfirmDialog(
                title = "Delete this drive?",
                body = "The recording, its laps and any Accessport log are removed from the head unit. This can't be undone.",
                confirm = "DELETE",
                onConfirm = { confirmDelete = false; onDelete() },
                onDismiss = { confirmDelete = false },
            )
        }
    }
}

private const val REPLAY_SPEED = 6

@Composable
private fun Scrubber(index: Int, range: IntRange, model: ReplayModel, onIndex: (Int) -> Unit, playing: Boolean, onTogglePlay: () -> Unit) {
    val p = LocalPalette.current
    val count = (range.last - range.first).coerceAtLeast(1)
    fun toIndex(x: Float, width: Int): Int = (range.first + (x / width).coerceIn(0f, 1f) * count).toInt().coerceIn(range)
    Row(Modifier.fillMaxWidth().height(60.u), verticalAlignment = Alignment.CenterVertically) {
        DashButton(if (playing) "PAUSE" else "PLAY", onTogglePlay, Modifier.width(130.u), height = 56f)
        HSpace(18f)
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(range) { detectTapGestures { o -> onIndex(toIndex(o.x, size.width)) } }
                .pointerInput(range) { detectHorizontalDragGestures { change, _ -> onIndex(toIndex(change.position.x, size.width)) } },
        ) {
            val trackW = 6.u
            val thumbR = 13.u
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height / 2
                val frac = ((index - range.first).toFloat() / count).coerceIn(0f, 1f)
                drawLine(p.faint, Offset(0f, y), Offset(size.width, y), trackW.toPx(), StrokeCap.Round)
                drawLine(p.accent, Offset(0f, y), Offset(size.width * frac, y), trackW.toPx(), StrokeCap.Round)
                drawCircle(p.text, thumbR.toPx(), Offset(size.width * frac, y))
            }
        }
        HSpace(18f)
        val t = if (model.samples.isEmpty()) 0L else model.samples[index.coerceIn(0, model.samples.size - 1)].fix.elapsedMs - model.samples[range.first].fix.elapsedMs
        Numeric(Fmt.lapClock(t), 34f, Modifier.width(120.u))
    }
}

/** One row of the replay trace: times are drive seconds; area fills from [base] up in [up], down in [down]. */
private class TraceLane(
    val label: String,
    val t: FloatArray,
    val v: FloatArray,
    val min: Float,
    val max: Float,
    val base: Float,
    val up: Color,
    val down: Color,
)

/** Lateral and longitudinal G, plus boost and RPM when an Accessport log is attached. */
private fun traceLanes(model: ReplayModel, range: IntRange, p: Palette): List<TraceLane> {
    val idx = range.filter { it in model.samples.indices }
    val t = FloatArray(idx.size) { model.timeS(idx[it]).toFloat() }
    val lanes = mutableListOf(
        TraceLane("LAT G", t, FloatArray(idx.size) { model.samples[idx[it]].g.lat.toFloat() }, -1.1f, 1.1f, 0f, p.amber, p.amber),
        TraceLane("LONG G", t, FloatArray(idx.size) { model.samples[idx[it]].g.lon.toFloat() }, -1.1f, 1.1f, 0f, p.green, p.red),
    )
    val ap = model.ap ?: return lanes
    if (idx.isEmpty()) return lanes
    val t0 = t.first() - 1f
    val t1 = t.last() + 1f
    fun apLane(role: ApRole, label: String, lo: Float, hi: Float, base: Float?, up: Color, down: Color): TraceLane? {
        val ch = ap.log.channel(role) ?: return null
        val times = ap.log.timesS
        val keep = ArrayList<Int>()
        for (i in times.indices) {
            val d = times[i] + ap.import.offsetS.toFloat()
            if (d in t0..t1 && !ch.values[i].isNaN()) keep += i
        }
        if (keep.size < 2) return null
        val stride = max(1, keep.size / 1500)
        val pick = keep.filterIndexed { k, _ -> k % stride == 0 }
        val vt = FloatArray(pick.size) { times[pick[it]] + ap.import.offsetS.toFloat() }
        val vv = FloatArray(pick.size) { ch.values[pick[it]] }
        val dataMin = vv.min()
        val dataMax = vv.max()
        val mn = min(lo, dataMin)
        val mx = max(hi, dataMax)
        return TraceLane(label, vt, vv, mn, mx, base ?: mn, up, down)
    }
    apLane(ApRole.BOOST, "BOOST", -15f, 20f, 0f, p.accent, p.label)?.let { lanes += it }
    apLane(ApRole.RPM, "RPM", 0f, 7000f, null, p.blue, p.blue)?.let { lanes += it }
    if (lanes.size == 2) apLane(ApRole.THROTTLE, "THROTTLE", 0f, 100f, null, p.green, p.green)?.let { lanes += it }
    return lanes
}

/** Data-logger style trace of the selected lap; tap or drag on it to move the cursor. */
@Composable
private fun ReplayTrace(model: ReplayModel, range: IntRange, index: Int, lanes: List<TraceLane>, onIndex: (Int) -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val first = range.first.coerceIn(0, (model.samples.size - 1).coerceAtLeast(0))
    val last = range.last.coerceIn(first, (model.samples.size - 1).coerceAtLeast(0))
    val t0 = model.timeS(first).toFloat()
    val t1 = max(model.timeS(last).toFloat(), t0 + 1f)
    val gapDp = 6.u
    val lineDp = 2.u
    val hairDp = 1.u
    fun indexAt(frac: Float): Int {
        val target = t0 + frac.coerceIn(0f, 1f) * (t1 - t0)
        var lo = first
        var hi = last
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (model.timeS(mid) <= target) lo = mid else hi = mid
        }
        return if (abs(model.timeS(hi) - target) < abs(model.timeS(lo) - target)) hi else lo
    }
    Row(modifier) {
        Column(Modifier.width(78.u).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gapDp)) {
            lanes.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { Label(it.label, size = 13f) } }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(range) { detectTapGestures { o -> onIndex(indexAt(o.x / size.width)) } }
                .pointerInput(range) { detectHorizontalDragGestures { change, _ -> onIndex(indexAt(change.position.x / size.width)) } },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val gap = gapDp.toPx()
                val laneH = (size.height - gap * (lanes.size - 1)) / lanes.size
                lanes.forEachIndexed { i, lane ->
                    drawLane(lane, t0, t1, i * (laneH + gap), laneH, lineDp.toPx(), hairDp.toPx(), p.faint)
                }
                val x = (model.timeS(index).toFloat() - t0) / (t1 - t0) * size.width
                drawLine(p.text.copy(alpha = 0.85f), Offset(x, 0f), Offset(x, size.height), lineDp.toPx())
            }
        }
    }
}

private fun DrawScope.drawLane(l: TraceLane, t0: Float, t1: Float, top: Float, h: Float, lineW: Float, hair: Float, grid: Color) {
    val span = t1 - t0
    fun x(t: Float) = (t - t0) / span * size.width
    fun y(v: Float) = top + h - (v.coerceIn(l.min, l.max) - l.min) / (l.max - l.min) * h
    val baseY = y(l.base)
    drawLine(grid, Offset(0f, baseY), Offset(size.width, baseY), hair)
    val line = Path()
    val area = Path()
    var started = false
    var lastX = 0f
    for (i in l.t.indices) {
        val tt = l.t[i]
        if (tt < t0 || tt > t1 || l.v[i].isNaN()) continue
        val px = x(tt)
        val py = y(l.v[i])
        if (!started) {
            line.moveTo(px, py)
            area.moveTo(px, baseY)
            area.lineTo(px, py)
            started = true
        } else {
            line.lineTo(px, py)
            area.lineTo(px, py)
        }
        lastX = px
    }
    if (!started) return
    area.lineTo(lastX, baseY)
    area.close()
    val stroke = Stroke(lineW, join = StrokeJoin.Round)
    clipRect(top = top, bottom = baseY) {
        drawPath(area, l.up.copy(alpha = 0.22f))
        drawPath(line, l.up, style = stroke)
    }
    clipRect(top = baseY, bottom = top + h) {
        drawPath(area, l.down.copy(alpha = 0.22f))
        drawPath(line, l.down, style = stroke)
    }
}

/** The G circle and readouts at the cursor, like the GT-R's record playback. */
@Composable
private fun CursorPanel(model: ReplayModel, index: Int, gInfo: GInfo, units: UnitSystem, modifier: Modifier) {
    val p = LocalPalette.current
    val s = model.samples.getOrNull(index)
    val g = s?.g ?: GVec.ZERO
    val trail = if (s == null) emptyList() else (max(0, index - 3)..index).map { model.samples[it].g }
    Tile(modifier, label = "AT CURSOR") {
        Row(Modifier.weight(1f).fillMaxWidth().padding(top = 6.u), verticalAlignment = Alignment.CenterVertically) {
            GCircle(g, trail, gInfo, Modifier.fillMaxHeight(), smoothMs = 160)
            HSpace(16f)
            Column(Modifier.weight(1f)) {
                Label("SPEED", size = 14f)
                VSpace(2f)
                Row(verticalAlignment = Alignment.Bottom) {
                    Numeric(s?.fix?.speedMps?.let { Fmt.speed(it, units).toString() } ?: "—", 58f)
                    HSpace(5f)
                    DText(Fmt.speedUnit(units), 18f, Modifier.padding(bottom = 6.u), p.label, FontWeight.SemiBold)
                }
                VSpace(12f)
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Label(
                            when {
                                g.lat > 0.05 -> "RIGHT"
                                g.lat < -0.05 -> "LEFT"
                                else -> "LATERAL"
                            },
                            color = if (abs(g.lat) > 0.05) p.amber else p.label, size = 14f,
                        )
                        Numeric(Fmt.g(abs(g.lat)), 38f)
                    }
                    Column(Modifier.weight(1f)) {
                        val (word, color) = when {
                            g.lon < -0.05 -> "BRAKING" to p.red
                            g.lon > 0.05 -> "ACCEL" to p.green
                            else -> "LONG" to p.label
                        }
                        Label(word, color = color, size = 14f)
                        Numeric(Fmt.g(abs(g.lon)), 38f, color = if (color == p.label) p.text else color)
                    }
                }
            }
        }
    }
}

/** Engine readings from the imported Accessport log at the cursor. */
@Composable
private fun EnginePanel(ap: ApOverlay, driveS: Double, onRemove: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = "ACCESSPORT", labelRight = "REMOVE", onLabelRight = onRemove) {
        VSpace(10f)
        ap.roles.take(8).chunked(4).forEachIndexed { r, row ->
            if (r > 0) VSpace(10f)
            Row(Modifier.fillMaxWidth()) {
                row.forEach { role ->
                    val v = ap.valueAt(role, driveS)
                    Column(Modifier.weight(1f)) {
                        Label(roleLabel(role, ap.unit(role)), size = 13f)
                        VSpace(4f)
                        Numeric(v?.let { role.format(it) } ?: "—", 30f, color = engineColor(role, v, p))
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (ap.roles.isEmpty()) DText("This log has no readings Apex can show.", 19f, color = p.textDim, weight = FontWeight.Medium)
    }
}

private fun roleLabel(role: ApRole, unit: String): String {
    val u = when (unit.trim().uppercase(Locale.US)) {
        "F" -> "°F"
        "C" -> "°C"
        "%" -> "%"
        "PSI" -> "PSI"
        "BAR" -> "BAR"
        "KPA" -> "KPA"
        "°", "DEG" -> "°"
        else -> ""
    }
    return if (u.isEmpty()) role.label else "${role.label} $u"
}

/** Tuner cues: knock (timing pulled) in red, fine knock learn and a dropped DAM in amber. */
private fun engineColor(role: ApRole, v: Float?, p: Palette): Color = when {
    v == null -> p.faint
    role == ApRole.KNOCK && v < -0.01f -> p.red
    role == ApRole.FLKC && v < -0.01f -> p.amber
    role == ApRole.DAM && v < 0.75f -> p.red
    role == ApRole.DAM && v < 0.99f -> p.amber
    else -> p.text
}

@Composable
private fun ApPrompt(onAdd: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = "ACCESSPORT LOG") {
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DText("Add this drive's datalog to see boost, RPM and knock here.", 18f, Modifier.weight(1f), p.textDim, FontWeight.Medium, maxLines = 2)
            HSpace(12f)
            DashButton("ADD LOG", onAdd, height = 50f, size = 19f)
        }
        Spacer(Modifier.weight(1f))
    }
}

private const val LAP_COL = 104f
private const val TIME_COL = 104f
private const val G_COL = 64f

/** Laps with their time, peak cornering G and average cornering G. */
@Composable
private fun LapTable(model: ReplayModel, selected: Int?, bestIdx: Int?, modifier: Modifier, onSelect: (Int?) -> Unit) {
    val p = LocalPalette.current
    val laps = model.meta.laps
    val best = bestIdx?.let { laps[it].timeMs }
    Tile(modifier, label = "LAPS", labelRight = if (laps.isEmpty()) null else "${laps.size}") {
        VSpace(8f)
        if (laps.isEmpty()) {
            DText("No laps on this drive. Use SET LINE to place a start/finish line on the map and time it.", 20f, color = p.textDim, weight = FontWeight.Medium, maxLines = 3)
            return@Tile
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.u)) {
            Spacer(Modifier.width(LAP_COL.u))
            Label("TIME", Modifier.width(TIME_COL.u), size = 13f)
            Label("PEAK G", Modifier.width(G_COL.u), size = 13f)
            Label("AVG G", Modifier.width(G_COL.u), size = 13f)
        }
        VSpace(4f)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.u)) {
            item {
                LapRow("WHOLE DRIVE", null, model.driveG, null, selected == null, p.textDim) { onSelect(null) }
            }
            items(laps.size) { i ->
                val lap = laps[i]
                val delta = if (best != null && lap.valid && i != bestIdx) Fmt.delta(lap.timeMs - best) else null
                val color = when {
                    !lap.valid -> p.label
                    i == bestIdx -> p.purple
                    else -> p.text
                }
                LapRow("LAP ${lap.number}", Fmt.lapTime(lap.timeMs), model.lapG.getOrNull(i), delta, selected == i, color) { onSelect(i) }
            }
        }
    }
}

@Composable
private fun LapRow(label: String, time: String?, g: LapG?, detail: String?, selected: Boolean, color: Color, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(50.u)
            .clip(RoundedCornerShape(4.u))
            .background(if (selected) p.tileHi else Color.Transparent)
            .border(1.u, if (selected) p.accent else Color.Transparent, RoundedCornerShape(4.u))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DText(label, 19f, Modifier.width(LAP_COL.u), p.textDim, FontWeight.SemiBold)
        Box(Modifier.width(TIME_COL.u)) { if (time != null) Numeric(time, 26f, color = color) }
        Box(Modifier.width(G_COL.u)) { Numeric(g?.peakLat?.takeIf { it > 0.01 }?.let { Fmt.g(it) } ?: "—", 22f) }
        Box(Modifier.width(G_COL.u)) { Numeric(g?.avgCornerLat?.let { Fmt.g(it) } ?: "—", 22f, color = p.textDim) }
        Spacer(Modifier.weight(1f))
        if (detail != null) DText(detail, 18f, color = if (detail.startsWith("+")) p.red else p.label, weight = FontWeight.SemiBold)
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Tile(Modifier.width(620.u).clickable(enabled = false) {}, padH = 28f, padV = 24f) {
            DText(title, 38f, color = p.text)
            VSpace(14f)
            DText(body, 23f, color = p.textDim, weight = FontWeight.Medium, maxLines = 3)
            VSpace(26f)
            Row(horizontalArrangement = Arrangement.spacedBy(12.u)) {
                DashButton("CANCEL", onDismiss, Modifier.weight(1f))
                DashButton(confirm, onConfirm, Modifier.weight(1f), ButtonStyle.DANGER)
            }
        }
    }
}
