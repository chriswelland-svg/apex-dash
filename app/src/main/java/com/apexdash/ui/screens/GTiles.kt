package com.apexdash.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.gforce.GStats
import com.apexdash.core.gforce.GTrace
import com.apexdash.core.trip.PeakG
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlinx.coroutines.flow.StateFlow

// The tiles the G-FORCE page was built from before 2.0 that its widgets still draw: the drive's
// maximum G each way and the 30-second G trace.

/** How much of this drive's best total G is in use right now. */
@Composable
internal fun ShareBar(share: Double, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(p.ledOff, cornerRadius = r)
        if (share > 0.0) drawRoundRect(p.accent, size = Size(size.width * share.toFloat(), size.height), cornerRadius = r)
    }
}

@Composable
internal fun MaxTile(peak: PeakG, onReset: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = "MAX THIS DRIVE", labelRight = "RESET", onLabelRight = onReset) {
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.u)) {
            MaxCell("BRAKE", peak.brake, p.red, Modifier.weight(1f))
            MaxCell("ACCEL", peak.accel, p.green, Modifier.weight(1f))
        }
        VSpace(8f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.u)) {
            MaxCell("LEFT", peak.left, p.amber, Modifier.weight(1f))
            MaxCell("RIGHT", peak.right, p.amber, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MaxCell(label: String, value: Double, color: Color, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.weight(1f), color = color, size = 15f)
        Numeric(if (value > 0.005) Fmt.g(value) else "—", 36f)
    }
}

/** Two lanes: lateral (right turns up) and longitudinal (accelerating up in green, braking down in red). */
@Composable
internal fun GGraph(trace: GTrace, clock: StateFlow<Long>, modifier: Modifier) {
    val p = LocalPalette.current
    val now by clock.collectAsStateWithLifecycle()
    val laneGapDp = 8.u
    val lineDp = 2.u
    val hairDp = 1.u
    Tile(modifier, label = "LAST 30 SECONDS", padV = 10f) {
        VSpace(6f)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.width(58.u).fillMaxHeight()) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { Label("LAT", size = 14f) }
                Spacer(Modifier.height(laneGapDp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { Label("LONG", size = 14f) }
            }
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                val t1 = now
                val t0 = t1 - GStats.TRACE_MS
                val gap = laneGapDp.toPx()
                val laneH = (size.height - gap) / 2f
                val style = LaneStyle(lineDp.toPx(), hairDp.toPx(), p.faint)
                lane(trace, trace.lat, t0, 0f, laneH, p.amber, p.amber, style)
                lane(trace, trace.lon, t0, laneH + gap, laneH, p.green, p.red, style)
            }
        }
    }
}

private class LaneStyle(val line: Float, val hair: Float, val grid: Color)

private fun DrawScope.lane(trace: GTrace, values: FloatArray, t0: Long, top: Float, h: Float, up: Color, down: Color, s: LaneStyle) {
    val mid = top + h / 2f
    val k = h / 2f / 1.1f // +/- 1.1 g fills the lane
    drawLine(s.grid, Offset(0f, mid), Offset(size.width, mid), s.hair)
    for (g in floatArrayOf(-1f, 1f)) {
        drawLine(s.grid.copy(alpha = 0.45f), Offset(0f, mid - g * k), Offset(size.width, mid - g * k), s.hair)
    }
    if (trace.count < 2) return
    val line = Path()
    val area = Path()
    var started = false
    var lastX = 0f
    for (i in 0 until trace.count) {
        val x = (trace.t[i] - t0).toFloat() / GStats.TRACE_MS * size.width
        if (x < 0f) continue
        val y = mid - values[i].coerceIn(-1.1f, 1.1f) * k
        if (!started) {
            line.moveTo(x, y)
            area.moveTo(x, mid)
            area.lineTo(x, y)
            started = true
        } else {
            line.lineTo(x, y)
            area.lineTo(x, y)
        }
        lastX = x
    }
    if (!started) return
    area.lineTo(lastX, mid)
    area.close()
    val stroke = Stroke(s.line, join = StrokeJoin.Round)
    clipRect(top = top, bottom = mid) {
        drawPath(area, up.copy(alpha = 0.22f))
        drawPath(line, up, style = stroke)
    }
    clipRect(top = mid, bottom = top + h) {
        drawPath(area, down.copy(alpha = 0.22f))
        drawPath(line, down, style = stroke)
    }
}
