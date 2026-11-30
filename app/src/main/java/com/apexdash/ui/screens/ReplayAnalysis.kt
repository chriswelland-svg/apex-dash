package com.apexdash.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.analysis.CornerReport
import com.apexdash.core.analysis.LapComparison
import com.apexdash.core.analysis.TrackCorner
import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.model.LapSummary
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.MapMarker
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.components.dashStyle
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.max

/** The three ways to look at a saved drive. */
enum class ReplayView(val label: String) { LAPS("LAPS"), CORNERS("CORNERS"), COMPARE("COMPARE") }

/** The lap the compare view sets against the best: the one picked, else the next fastest. */
internal fun compareLap(model: ReplayModel, picked: Int?): Int? {
    val best = model.bestLap ?: return null
    if (picked != null && picked != best && picked in model.meta.laps.indices) return picked
    return model.meta.laps.indices.filter { it != best }
        .minByOrNull { if (model.meta.laps[it].valid) model.meta.laps[it].timeMs else Long.MAX_VALUE }
}

/** The drive sample of the compared lap nearest [distM] along the best lap. */
internal fun LapComparison.sampleAt(distM: Double): Int {
    var lo = 0
    var hi = bDist.size - 1
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (bDist[mid] < distM) lo = mid + 1 else hi = mid
    }
    val k = if (lo > 0 && abs(bDist[lo - 1] - distM) < abs(bDist[lo] - distM)) lo - 1 else lo
    return b.index[k]
}

/** One chip per lap ("L3"); the best lap's number is purple. */
@Composable
internal fun LapChips(laps: List<LapSummary>, selected: Int?, bestIdx: Int?, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, exclude: Int? = null) {
    val p = LocalPalette.current
    val idx = laps.indices.filter { it != exclude }
    LazyRow(modifier.height(42.u), horizontalArrangement = Arrangement.spacedBy(6.u)) {
        items(idx) { i ->
            val on = i == selected
            val shape = controlShape()
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(66.u)
                    .clip(shape)
                    .background(if (on) p.accent else p.tileHi)
                    .border(1.u, if (on) p.accent else p.tileBorder, shape)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                val color = when {
                    on -> p.onAccent
                    i == bestIdx -> p.purple
                    !laps[i].valid -> p.label
                    else -> p.textDim
                }
                DText("L${laps[i].number}", 19f, color = color, weight = FontWeight.Bold, tracking = 0.06f)
            }
        }
    }
}

// ------------------------------------------------------------------------------------ corners

/** Map labels for the corner view: each corner's number and peak G at this lap's apex. */
internal fun cornerMarkers(model: ReplayModel, lap: Int?, p: Palette, selected: Int?): List<MapMarker> {
    val report = model.corners
    if (report != null && model.meta.laps.isNotEmpty()) {
        val l = lap ?: report.referenceLap
        val row = report.laps.getOrNull(l) ?: return emptyList()
        return report.corners.mapIndexedNotNull { ci, c ->
            val cl = row.getOrNull(ci) ?: return@mapIndexedNotNull null
            if (cl.apexSample !in model.samples.indices) return@mapIndexedNotNull null
            MapMarker(model.position(cl.apexSample), "T${c.number}", Fmt.g(cl.peakG), if (report.bestLap[ci] == l) p.purple else p.amber, ci == selected)
        }
    }
    return hardestCorners(model).take(8).mapIndexed { i, c ->
        MapMarker(model.position(c.apex), "#${i + 1}", Fmt.g(c.peakG), p.amber, i == selected)
    }
}

private fun hardestCorners(model: ReplayModel) = model.driveCorners.sortedByDescending { it.peakG }.take(30)

private const val TURN_COL = 66f
private const val G_COL = 70f
private const val SPD_COL = 58f

/**
 * Corner by corner: peak G, slowest speed, speed in and out, and how this lap's time through the
 * corner compares with the fastest lap there (purple BEST when it's this one). Without laps it
 * lists the drive's hardest corners instead. Tap a row to put the cursor on that apex.
 */
@Composable
internal fun CornerTable(
    model: ReplayModel,
    lap: Int?,
    units: UnitSystem,
    selected: Int?,
    onCorner: (Int, Int) -> Unit,
    onLap: (Int) -> Unit,
    modifier: Modifier,
) {
    val p = LocalPalette.current
    val laps = model.meta.laps
    val report = model.corners
    if (report == null || laps.isEmpty()) {
        DriveCorners(model, units, selected, onCorner, modifier)
        return
    }
    val l = lap ?: report.referenceLap
    Tile(modifier, label = "CORNERS", labelRight = "LAP ${laps[l].number}", labelRightColor = if (l == report.referenceLap) p.purple else p.text) {
        VSpace(8f)
        LapChips(laps, l, report.referenceLap, onLap, Modifier.fillMaxWidth())
        VSpace(10f)
        if (report.corners.isEmpty()) {
            DText("No corners hard enough to measure on this lap.", 20f, color = p.textDim, weight = FontWeight.Medium, maxLines = 2)
            return@Tile
        }
        CornerHeader("TURN", "VS BEST")
        VSpace(4f)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.u)) {
            items(report.corners.size) { ci ->
                val c = report.corners[ci]
                val cl = report.laps[l][ci]
                val delta = report.deltaMs(l, ci)
                val (dText, dColor) = when {
                    cl == null || delta == null -> "—" to p.label
                    report.bestLap[ci] == l -> "BEST" to p.purple
                    else -> Fmt.delta(delta.toLong()) to if (delta >= 50) p.red else p.amber
                }
                CornerRow(
                    "T${c.number}", if (c.right) "R" else "L", cl?.peakG, cl?.minSpeedMps, cl?.inSpeedMps, cl?.outSpeedMps,
                    units, dText, dColor, ci == selected,
                ) { if (cl != null) onCorner(ci, cl.apexSample) }
            }
        }
        report.idealLapMs?.let { ideal ->
            VSpace(8f)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label("IDEAL LAP", size = 14f)
                    DText("Every corner at its best", 16f, color = p.textDim, weight = FontWeight.Medium)
                }
                Numeric(Fmt.lapTime(ideal.toLong()), 34f, color = p.purple)
            }
        }
    }
}

@Composable
private fun DriveCorners(model: ReplayModel, units: UnitSystem, selected: Int?, onCorner: (Int, Int) -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val list = remember(model) { hardestCorners(model) }
    Tile(modifier, label = "HARDEST CORNERS", labelRight = if (list.isEmpty()) null else "${model.driveCorners.size} FOUND") {
        VSpace(10f)
        if (list.isEmpty()) {
            DText("No corners hard enough to measure on this drive.", 20f, color = p.textDim, weight = FontWeight.Medium, maxLines = 2)
            return@Tile
        }
        CornerHeader("RANK", "WHEN")
        VSpace(4f)
        val t0 = model.samples.firstOrNull()?.fix?.elapsedMs ?: 0L
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.u)) {
            items(list.size) { i ->
                val c = list[i]
                val at = model.samples[c.apex].fix.elapsedMs - t0
                CornerRow("#${i + 1}", if (c.right) "R" else "L", c.peakG, c.minSpeedMps, c.inSpeedMps, c.outSpeedMps,
                    units, Fmt.duration(at).removePrefix("0:"), p.textDim, i == selected) { onCorner(i, c.apex) }
            }
        }
    }
}

@Composable
private fun CornerHeader(first: String, last: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.u)) {
        Label(first, Modifier.width(TURN_COL.u), size = 13f)
        Label("PEAK G", Modifier.width(G_COL.u), size = 13f)
        Label("MIN", Modifier.width(SPD_COL.u), size = 13f)
        Label("IN", Modifier.width(SPD_COL.u), size = 13f)
        Label("OUT", Modifier.width(SPD_COL.u), size = 13f)
        Spacer(Modifier.weight(1f))
        Label(last, size = 13f)
    }
}

@Composable
private fun CornerRow(
    name: String,
    dir: String,
    peakG: Double?,
    minV: Double?,
    inV: Double?,
    outV: Double?,
    units: UnitSystem,
    detail: String,
    detailColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    fun spd(v: Double?) = v?.let { Fmt.speed(it, units).toString() } ?: "—"
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.u)
            .clip(RoundedCornerShape(4.u))
            .background(if (selected) p.tileHi else Color.Transparent)
            .border(1.u, if (selected) p.accent else Color.Transparent, RoundedCornerShape(4.u))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.width(TURN_COL.u), verticalAlignment = Alignment.CenterVertically) {
            DText(name, 20f, color = p.text, weight = FontWeight.Bold)
            HSpace(5f)
            DText(dir, 15f, color = p.amber, weight = FontWeight.Bold)
        }
        Box(Modifier.width(G_COL.u)) { Numeric(peakG?.let { Fmt.g(it) } ?: "—", 23f, color = p.amber) }
        Box(Modifier.width(SPD_COL.u)) { Numeric(spd(minV), 23f) }
        Box(Modifier.width(SPD_COL.u)) { Numeric(spd(inV), 21f, color = p.textDim) }
        Box(Modifier.width(SPD_COL.u)) { Numeric(spd(outV), 21f, color = p.textDim) }
        Spacer(Modifier.weight(1f))
        DText(detail, 19f, color = detailColor, weight = FontWeight.Bold, align = TextAlign.End)
    }
}

// ------------------------------------------------------------------------------------ compare

/**
 * Two laps on one graph against distance round the lap: speed (best lap purple), the running gap
 * (green while the chosen lap is ahead, red while behind) and lateral G. Corner numbers along the
 * top. Tap or drag to move the cursor.
 */
@Composable
internal fun CompareTrace(cmp: LapComparison, cursorM: Double, corners: List<TrackCorner>, onDist: (Double) -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val cornerStyle = dashStyle(13f, p.label, FontWeight.Bold)
    val lineDp = 2.u
    val hairDp = 1.u
    val gapDp = 6.u
    val len = cmp.lengthM.coerceAtLeast(1.0)
    val maxV = remember(cmp) { max(cmp.speedA.maxOrNull() ?: 1f, cmp.speedB.maxOrNull() ?: 1f).coerceAtLeast(5f) }
    val maxDelta = remember(cmp) { (cmp.deltaMs.maxOfOrNull { abs(it) } ?: 0f).coerceAtLeast(300f) * 1.15f }
    Row(modifier) {
        Column(Modifier.width(78.u).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gapDp)) {
            for (name in listOf("SPEED", "GAP", "LAT G")) Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { Label(name, size = 13f) }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(cmp) { detectTapGestures { o -> onDist(o.x / size.width * len) } }
                .pointerInput(cmp) { detectHorizontalDragGestures { change, _ -> onDist(change.position.x / size.width * len) } },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val gap = gapDp.toPx()
                val laneH = (size.height - gap * 2) / 3
                val lw = lineDp.toPx()
                val hair = hairDp.toPx()
                fun x(d: Double) = (d / len * size.width).toFloat()
                // Corner positions across all lanes, numbered along the top.
                for (c in corners) {
                    val cx = x(c.apexM)
                    drawLine(p.faint, Offset(cx, 0f), Offset(cx, size.height), hair)
                    val m = measurer.measure("T${c.number}", cornerStyle)
                    drawText(m, topLeft = Offset((cx - m.size.width / 2f).coerceIn(0f, size.width - m.size.width), 0f))
                }
                // Speed.
                val top0 = 0f
                drawSeries(cmp.gridM, cmp.speedA, len, top0, laneH, 0f, maxV * 1.05f, p.purple, lw)
                drawSeries(cmp.gridM, cmp.speedB, len, top0, laneH, 0f, maxV * 1.05f, p.text, lw)
                // Gap: area above the zero line (behind) red, below (ahead) green.
                val top1 = laneH + gap
                val zero = top1 + laneH / 2f
                drawLine(p.faint, Offset(0f, zero), Offset(size.width, zero), hair)
                val area = Path()
                val line = Path()
                for (k in cmp.gridM.indices) {
                    val px = x(cmp.gridM[k])
                    val py = zero - (cmp.deltaMs[k] / maxDelta) * (laneH / 2f)
                    if (k == 0) { line.moveTo(px, py); area.moveTo(px, zero); area.lineTo(px, py) } else { line.lineTo(px, py); area.lineTo(px, py) }
                }
                area.lineTo(x(cmp.gridM.last()), zero)
                area.close()
                clipRect(top = top1, bottom = zero) {
                    drawPath(area, p.red.copy(alpha = 0.25f))
                    drawPath(line, p.red, style = Stroke(lw, join = StrokeJoin.Round))
                }
                clipRect(top = zero, bottom = top1 + laneH) {
                    drawPath(area, p.green.copy(alpha = 0.25f))
                    drawPath(line, p.green, style = Stroke(lw, join = StrokeJoin.Round))
                }
                // Lateral G.
                val top2 = 2 * (laneH + gap)
                val mid2 = top2 + laneH / 2f
                drawLine(p.faint, Offset(0f, mid2), Offset(size.width, mid2), hair)
                drawSeries(cmp.gridM, cmp.latA, len, top2, laneH, -1.2f, 1.2f, p.purple, lw)
                drawSeries(cmp.gridM, cmp.latB, len, top2, laneH, -1.2f, 1.2f, p.amber, lw)
                // Cursor.
                val cx = x(cursorM)
                drawLine(p.text.copy(alpha = 0.85f), Offset(cx, 0f), Offset(cx, size.height), lw)
            }
        }
    }
}

private fun DrawScope.drawSeries(d: DoubleArray, v: FloatArray, len: Double, top: Float, h: Float, lo: Float, hi: Float, color: Color, lw: Float) {
    if (d.size < 2) return
    val path = Path()
    for (k in d.indices) {
        val px = (d[k] / len * size.width).toFloat()
        val py = top + h - (v[k].coerceIn(lo, hi) - lo) / (hi - lo) * h
        if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    drawPath(path, color, style = Stroke(lw, join = StrokeJoin.Round))
}

/** Best lap against the chosen one: both times, the gap and both speeds at the cursor. */
@Composable
internal fun ComparePanel(model: ReplayModel, cmp: LapComparison, aLap: Int, bLap: Int, cursorM: Double, units: UnitSystem, onPickB: (Int) -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val laps = model.meta.laps
    Tile(modifier, label = "COMPARE WITH BEST", labelRight = "LAP ${laps[aLap].number}", labelRightColor = p.purple) {
        VSpace(8f)
        LapChips(laps, bLap, aLap, onPickB, Modifier.fillMaxWidth(), exclude = aLap)
        VSpace(12f)
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Label("BEST · LAP ${laps[aLap].number}", color = p.purple, size = 14f)
                VSpace(2f)
                Numeric(Fmt.lapTime(laps[aLap].timeMs), 32f, color = p.purple)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Label("LAP ${laps[bLap].number}", size = 14f)
                VSpace(2f)
                Numeric(Fmt.lapTime(laps[bLap].timeMs), 32f)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            val gap = cmp.deltaAt(cursorM)
            Column(Modifier.weight(1f)) {
                Label(if (gap > 0) "BEHIND HERE" else "AHEAD HERE", color = if (gap > 0) p.red else p.green, size = 14f)
                Numeric(Fmt.delta(gap.toLong()), 52f, color = if (gap > 0) p.red else p.green)
            }
            Column(horizontalAlignment = Alignment.End) {
                Label("SPEED ${Fmt.speedUnit(units)}", size = 14f)
                Row(verticalAlignment = Alignment.Bottom) {
                    Numeric(Fmt.speed(cmp.aSpeedAt(cursorM), units).toString(), 34f, color = p.purple)
                    HSpace(8f)
                    Numeric(Fmt.speed(cmp.bSpeedAt(cursorM), units).toString(), 34f)
                }
            }
        }
    }
}

/**
 * Where the time went: one bar per corner, left (green) where the chosen lap was quicker than
 * the best lap, right (red) where it was slower. The bars add up to the lap-time difference.
 */
@Composable
internal fun CornerGains(report: CornerReport?, aLap: Int, bLap: Int, modifier: Modifier) {
    val p = LocalPalette.current
    val rows = remember(report, aLap, bLap) {
        report?.corners?.mapIndexedNotNull { ci, c ->
            val a = report.laps.getOrNull(aLap)?.getOrNull(ci)?.segmentMs
            val b = report.laps.getOrNull(bLap)?.getOrNull(ci)?.segmentMs
            if (a == null || b == null) null else c to (b - a)
        } ?: emptyList()
    }
    Tile(modifier, label = "WHERE THE TIME WENT", labelRight = rows.takeIf { it.isNotEmpty() }?.let { r -> Fmt.delta(r.sumOf { it.second }.toLong()) },
        labelRightColor = if ((rows.sumOf { it.second }) > 0) p.red else p.green) {
        VSpace(8f)
        if (rows.isEmpty()) {
            DText("No corners to compare on these laps.", 19f, color = p.textDim, weight = FontWeight.Medium)
            return@Tile
        }
        val scale = (rows.maxOf { abs(it.second) }).coerceAtLeast(100.0)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.u)) {
            items(rows) { (c, d) ->
                Row(Modifier.fillMaxWidth().height(30.u), verticalAlignment = Alignment.CenterVertically) {
                    DText("T${c.number}", 18f, Modifier.width(48.u), p.text, FontWeight.Bold)
                    Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical = 6.u)) {
                        val mid = size.width / 2f
                        drawLine(p.faint, Offset(mid, -6f), Offset(mid, size.height + 6f), 2f)
                        val w = (abs(d) / scale * (mid - 4f)).toFloat()
                        val color = if (d > 0) p.red else p.green
                        val x0 = if (d > 0) mid else mid - w
                        drawRoundRect(color, Offset(x0, 0f), Size(w.coerceAtLeast(2f), size.height), CornerRadius(3f))
                    }
                    DText(Fmt.delta(d.toLong()), 18f, Modifier.width(72.u), if (d > 0) p.red else p.green, FontWeight.Bold, align = TextAlign.End)
                }
            }
        }
    }
}
