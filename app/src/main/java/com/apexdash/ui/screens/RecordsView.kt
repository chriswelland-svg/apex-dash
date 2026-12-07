package com.apexdash.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.analysis.RecordEntry
import com.apexdash.core.analysis.RecordKind
import com.apexdash.core.analysis.Records
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.dashStyle
import com.apexdash.ui.components.gripOutline
import com.apexdash.ui.components.smoothClosed
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.TileStyle
import com.apexdash.ui.theme.u
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import com.apexdash.ui.components.dialFace

/** All-time bests from saved drives: the grip shape over time, and six records with where they happened. */
@Composable
fun RecordsView(records: Records?, units: UnitSystem, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    if (records == null || records.drives.isEmpty()) {
        Tile(modifier) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DText(if (records == null) "Working out your records…" else "No records yet", 40f, color = p.text)
                    VSpace(12f)
                    DText("Your hardest corner, hardest stop, best 0–60 and top speed appear here after your first saved drive.", 22f,
                        color = p.textDim, weight = FontWeight.Medium, maxLines = 2)
                }
            }
        }
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.u)) {
        GripHistory(records, Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1.3f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u)) {
            for (row in RecordKind.entries.chunked(2)) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                    for (kind in row) RecordCard(kind, records.entries[kind], units, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

private val DAY = SimpleDateFormat("d MMM yyyy", Locale.US)

@Composable
private fun RecordCard(kind: RecordKind, entry: RecordEntry?, units: UnitSystem, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = kind.title, labelRight = entry?.let { DAY.format(Date(it.utcMs)).uppercase(Locale.US) }) {
        if (entry == null) {
            Spacer(Modifier.weight(1f))
            DText(if (kind == RecordKind.ZERO_60 || kind == RecordKind.QUARTER) "No timed run yet" else "Not set yet", 21f, color = p.textDim, weight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            return@Tile
        }
        val spot = entry.spot
        val run = entry.run
        val speedU = Fmt.speedUnit(units)
        val (value, unit, detail, color) = when (kind) {
            RecordKind.CORNER -> Quad(Fmt.g(spot!!.value), "G", "${if (spot.right) "RIGHT" else "LEFT"} · ${Fmt.speed(spot.speedMps, units)} $speedU", p.accent)
            RecordKind.BRAKE -> Quad(Fmt.g(spot!!.value), "G", "AT ${Fmt.speed(spot.speedMps, units)} $speedU", p.accent)
            RecordKind.ACCEL -> Quad(Fmt.g(spot!!.value), "G", "AT ${Fmt.speed(spot.speedMps, units)} $speedU", p.accent)
            RecordKind.TOP_SPEED -> Quad(Fmt.speed(spot!!.value, units).toString(), speedU, "GPS SPEED", p.text)
            RecordKind.ZERO_60 -> Quad(Fmt.seconds(run!!.timeMs), "S", "IN ${Fmt.shortDistance(run.distanceM, units)} ${Fmt.shortDistanceUnit(units)}", p.purple)
            RecordKind.QUARTER -> Quad(Fmt.seconds(run!!.timeMs), "S", run.trapSpeedMps?.let { "AT ${Fmt.speed(it, units)} $speedU" } ?: "", p.purple)
        }
        Row(Modifier.weight(1f).fillMaxWidth().padding(top = 8.u), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Numeric(value, 52f, color = color)
                    HSpace(5f)
                    DText(unit, 18f, Modifier.padding(bottom = 6.u), p.label, FontWeight.SemiBold)
                }
                VSpace(8f)
                DText(detail, 17f, color = p.textDim, weight = FontWeight.SemiBold, tracking = 0.06f)
            }
            HSpace(10f)
            MiniMap(entry.drive.pathX, entry.drive.pathY, spot?.at, run?.from, run?.to, Modifier.width(118.u).fillMaxHeight())
        }
    }
}

private data class Quad(val value: String, val unit: String, val detail: String, val color: Color)

/** A small north-up map of a drive with the record's spot (or stretch, for a timed run) highlighted. */
@Composable
private fun MiniMap(xs: List<Float>, ys: List<Float>, at: Int?, from: Int?, to: Int?, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier.clip(RoundedCornerShape(4.u)).background(p.tileHi)) {
        if (xs.size < 2) return@Canvas
        val minX = xs.min()
        val maxX = xs.max()
        val minY = ys.min()
        val maxY = ys.max()
        val pad = size.minDimension * 0.12f
        val span = max(max(maxX - minX, maxY - minY), 50f)
        val k = (size.minDimension - 2 * pad) / span
        val cx = size.width / 2f
        val cy = size.height / 2f
        val mx = (minX + maxX) / 2f
        val my = (minY + maxY) / 2f
        fun pt(i: Int) = Offset(cx + (xs[i] - mx) * k, cy - (ys[i] - my) * k)
        fun line(a: Int, b: Int): Path = Path().apply {
            moveTo(pt(a).x, pt(a).y)
            for (i in a + 1..b) lineTo(pt(i).x, pt(i).y)
        }
        val w = size.minDimension / 60f
        drawPath(line(0, xs.size - 1), p.label.copy(alpha = 0.55f), style = Stroke(w * 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (from != null && to != null && to > from) {
            drawPath(line(from, to.coerceAtMost(xs.size - 1)), p.purple, style = Stroke(w * 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(p.text, w * 2.2f, pt(from))
        }
        if (at != null && at in xs.indices) {
            drawCircle(p.accent.copy(alpha = 0.3f), w * 6f, pt(at))
            drawCircle(p.accent, w * 3f, pt(at))
        }
    }
}

/**
 * The grip shape across every drive (filled), with your first and latest drives' outlines, so
 * you can see it grow; and each drive's peak G in order below.
 */
@Composable
private fun GripHistory(records: Records, modifier: Modifier) {
    val p = LocalPalette.current
    val bevel = LocalSkin.current.tileStyle == TileStyle.BEVEL
    val sunray = LocalSkin.current.sunray
    val measurer = rememberTextMeasurer()
    val ringStyle = dashStyle(14f, p.label, FontWeight.SemiBold)
    val axisStyle = dashStyle(15f, p.textDim, FontWeight.Bold, tracking = 0.16f)
    val first = records.first
    val latest = records.latest
    val several = records.drives.size > 1
    Tile(modifier, label = "GRIP SHAPE", labelRight = "${records.drives.size} ${if (records.drives.size == 1) "DRIVE" else "DRIVES"}${if (records.demo) " · DEMO" else ""}") {
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.u), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxHeight().aspectRatio(1f)) {
                val best = records.bestCombined
                val maxG = if (best > 1.15) 1.5f else 1.25f
                val r = size.minDimension / 2f * 0.94f
                val c = center
                val k = r / maxG
                val sw = size.minDimension / 260f
                dialFace(c, r, p, sunray)
                if (bevel) drawCircle(p.bevelHi, r, c, style = Stroke(sw * 2f))
                for (ring in floatArrayOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f)) {
                    if (ring > maxG - 0.01f) continue
                    drawCircle(p.faint, k * ring, c, style = Stroke(if (ring == 0.5f || ring == 1f) sw * 1.4f else sw * 0.8f))
                }
                drawLine(p.faint, Offset(c.x - r, c.y), Offset(c.x + r, c.y), sw)
                drawLine(p.faint, Offset(c.x, c.y - r), Offset(c.x, c.y + r), sw)
                for (ring in floatArrayOf(0.5f, 1.0f)) {
                    val m = measurer.measure(if (ring == 1f) "1.0" else "0.5", ringStyle)
                    drawText(m, topLeft = Offset(c.x + k * ring * 0.71f + 4f, c.y - k * ring * 0.71f - m.size.height - 2f))
                }
                val brake = measurer.measure("BRAKE", axisStyle)
                drawText(brake, topLeft = Offset(c.x + 10f, c.y - r + r * 0.06f))
                val accel = measurer.measure("ACCEL", axisStyle)
                drawText(accel, topLeft = Offset(c.x + 10f, c.y + r - r * 0.06f - accel.size.height))
                fun outline(env: FloatArray): Path? {
                    val hull = gripOutline(env, maxG)
                    if (hull.size < 3) return null
                    return smoothClosed(hull.map { Offset(c.x - k * it.x, c.y + k * it.y) })
                }
                outline(records.allTime)?.let {
                    drawPath(it, p.accent.copy(alpha = 0.14f))
                    drawPath(it, p.accent, style = Stroke(sw * 3f, join = StrokeJoin.Round))
                }
                if (several) {
                    first?.let { d ->
                        outline(d.envelope.toFloatArray())?.let { drawPath(it, p.label, style = Stroke(sw * 2f, join = StrokeJoin.Round)) }
                    }
                    latest?.let { d ->
                        outline(d.envelope.toFloatArray())?.let {
                            drawPath(it, p.text.copy(alpha = 0.85f), style = Stroke(sw * 2f, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(sw * 8f, sw * 6f))))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.u)) {
            if (several && first != null) LegendItem("FIRST", first.peakCombined, p.label, Modifier.weight(1f))
            if (several && latest != null) LegendItem("LATEST", latest.peakCombined, p.text, Modifier.weight(1f))
            LegendItem("ALL-TIME", records.bestCombined, p.accent, Modifier.weight(1f))
        }
        if (several) {
            VSpace(10f)
            Label("PEAK G, DRIVE BY DRIVE", size = 13f)
            VSpace(4f)
            val values = records.drives.map { it.peakCombined }
            Canvas(Modifier.fillMaxWidth().height(54.u)) { sparkline(values, p.textDim, p.accent, p.faint) }
        }
    }
}

@Composable
private fun LegendItem(name: String, g: Double, color: Color, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(18.u).height(4.u).background(color))
            HSpace(6f)
            Label(name, color = p.label, size = 13f)
        }
        VSpace(4f)
        Row(verticalAlignment = Alignment.Bottom) {
            Numeric(Fmt.g(g), 30f, color = if (color == p.label) p.textDim else color)
            HSpace(4f)
            DText("G", 15f, Modifier.padding(bottom = 3.u), p.label, FontWeight.SemiBold)
        }
    }
}

private fun DrawScope.sparkline(values: List<Double>, line: Color, best: Color, grid: Color) {
    if (values.isEmpty()) return
    val top = values.max().coerceAtLeast(0.2)
    val w = size.width
    val h = size.height
    val r = h / 14f
    fun pt(i: Int) = Offset(if (values.size == 1) w / 2 else r + (w - 2 * r) * i / (values.size - 1), h - r - ((values[i] / top) * (h - 2 * r)).toFloat())
    drawLine(grid, Offset(0f, h - r), Offset(w, h - r), 2f)
    val path = Path()
    values.indices.forEach { i -> if (i == 0) path.moveTo(pt(i).x, pt(i).y) else path.lineTo(pt(i).x, pt(i).y) }
    drawPath(path, line.copy(alpha = 0.7f), style = Stroke(2.5f, join = StrokeJoin.Round))
    val bi = values.indices.maxBy { values[it] }
    values.indices.forEach { i -> drawCircle(if (i == bi) best else line, if (i == bi) r * 1.5f else r * 0.8f, pt(i)) }
}
