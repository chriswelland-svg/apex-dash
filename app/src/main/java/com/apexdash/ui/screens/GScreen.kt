package com.apexdash.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.gforce.BrakeEvent
import com.apexdash.core.gforce.CornerEvent
import com.apexdash.core.gforce.GInfo
import com.apexdash.core.gforce.GStats
import com.apexdash.core.gforce.GTrace
import com.apexdash.core.model.GSource
import com.apexdash.core.trip.PeakG
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.GCircle
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.loadFraction
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The G screen: a large friction circle with this drive's grip shape, big readouts that hold
 * their peak long enough to read, maxima in each direction, the last corner and braking zone,
 * and a 30-second trace.
 */
@Composable
fun GScreen(state: DashState, units: UnitSystem, clock: StateFlow<Long>, hold: Boolean, onReset: () -> Unit) {
    val p = LocalPalette.current
    val gi = state.gInfo
    val lat = if (hold) gi.holdLat else gi.lat
    val lon = if (hold) gi.holdLon else gi.lon
    val total = if (hold) gi.holdTotal else gi.total
    Column(Modifier.fillMaxSize()) {
        LedBar(state.g.loadFraction(1.0), Modifier.fillMaxWidth().height(18.u))
        VSpace(10f)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
            Tile(
                Modifier.width(600.u).fillMaxHeight(),
                label = "G-FORCE",
                labelRight = if (state.gSource == GSource.IMU) "MOTION SENSOR" else "GPS",
            ) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.u), contentAlignment = Alignment.Center) {
                    GCircle(
                        state.g, state.gTrail, gi, Modifier.fillMaxHeight(),
                        smoothMs = if (state.gSource == GSource.IMU) 90 else 700,
                        detailed = true,
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(18.u).height(12.u).clip(RoundedCornerShape(3.u)).background(p.accent.copy(alpha = 0.35f)))
                    HSpace(8f)
                    Label("YOUR GRIP SHAPE", size = 14f)
                    HSpace(20f)
                    Box(Modifier.width(16.u).height(3.u).background(p.accent))
                    HSpace(8f)
                    Label("MAX", size = 14f)
                    Spacer(Modifier.weight(1f))
                    Label("RINGS EVERY 0.25 G", size = 14f)
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                Row(Modifier.height(196.u).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                    val side = when {
                        lat > 0.05 -> "RIGHT"
                        lat < -0.05 -> "LEFT"
                        else -> null
                    }
                    BigReadout("LATERAL", abs(lat), side, p.amber, p.text, Modifier.weight(1f).fillMaxHeight())
                    val (word, color) = when {
                        lon < -0.05 -> "BRAKING" to p.red
                        lon > 0.05 -> "ACCEL" to p.green
                        else -> null to p.text
                    }
                    BigReadout("LONGITUDINAL", abs(lon), word, color, color, Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.height(140.u).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                    TotalTile(total, gi, Modifier.weight(1f).fillMaxHeight())
                    MaxTile(gi.peak, onReset, Modifier.weight(1.25f).fillMaxHeight())
                }
                Row(Modifier.height(130.u).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                    CornerTile(gi.lastCorner, units, Modifier.weight(1f).fillMaxHeight())
                    BrakeTile(gi.lastBrake, units, Modifier.weight(1f).fillMaxHeight())
                }
                GGraph(gi.trace, clock, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun BigReadout(label: String, value: Double, side: String?, sideColor: Color, valueColor: Color, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = label, labelRight = side, labelRightColor = sideColor) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Row(verticalAlignment = Alignment.Bottom) {
                Numeric(Fmt.g(value), 120f, color = valueColor)
                HSpace(6f)
                DText("G", 30f, Modifier.padding(bottom = 14.u), p.label, FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun TotalTile(total: Double, gi: GInfo, modifier: Modifier) {
    val p = LocalPalette.current
    val share = gi.shareOfMax(total)
    Tile(modifier, label = "TOTAL", labelRight = share?.let { "${(it * 100).roundToInt()}% OF MAX" }, labelRightColor = p.textDim) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Row(verticalAlignment = Alignment.Bottom) {
                Numeric(Fmt.g(total), 72f)
                HSpace(5f)
                DText("G", 22f, Modifier.padding(bottom = 8.u), p.label, FontWeight.SemiBold)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ShareBar(share ?: 0.0, Modifier.weight(1f).height(8.u))
            HSpace(10f)
            DText(if (gi.peak.combined > 0.05) Fmt.g(gi.peak.combined) else "—", 18f, color = p.label, weight = FontWeight.SemiBold)
        }
    }
}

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

@Composable
internal fun CornerTile(c: CornerEvent?, units: UnitSystem, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = "LAST CORNER", labelRight = c?.let { if (it.right) "RIGHT" else "LEFT" }, labelRightColor = p.amber) {
        Spacer(Modifier.weight(1f))
        if (c == null) {
            DText("Appears after a corner", 19f, color = p.textDim, weight = FontWeight.Medium)
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Numeric(Fmt.g(c.peakG), 52f)
                HSpace(4f)
                DText("G", 20f, Modifier.padding(bottom = 6.u), p.label, FontWeight.SemiBold)
            }
            VSpace(6f)
            DText("MIN SPEED ${Fmt.speed(c.minSpeedMps, units)} ${Fmt.speedUnit(units)}", 18f, color = p.textDim, weight = FontWeight.SemiBold, tracking = 0.04f)
        }
    }
}

@Composable
internal fun BrakeTile(b: BrakeEvent?, units: UnitSystem, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = "LAST BRAKING") {
        Spacer(Modifier.weight(1f))
        if (b == null) {
            DText("Appears after braking", 19f, color = p.textDim, weight = FontWeight.Medium)
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Numeric(Fmt.g(b.peakG), 52f, color = p.red)
                HSpace(4f)
                DText("G", 20f, Modifier.padding(bottom = 6.u), p.label, FontWeight.SemiBold)
            }
            VSpace(6f)
            DText(
                "FROM ${Fmt.speed(b.fromSpeedMps, units)} TO ${Fmt.speed(b.toSpeedMps, units)} ${Fmt.speedUnit(units)}",
                18f, color = p.textDim, weight = FontWeight.SemiBold, tracking = 0.04f,
            )
        }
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
