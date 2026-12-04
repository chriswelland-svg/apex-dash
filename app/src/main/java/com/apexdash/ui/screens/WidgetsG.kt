package com.apexdash.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.apexdash.core.Fmt
import com.apexdash.core.analysis.RecordKind
import com.apexdash.core.gforce.GInfo
import com.apexdash.core.model.GSource
import com.apexdash.core.model.Zone
import com.apexdash.ui.components.ArcGauge
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.NeedleDial
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.components.dialFit
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * How much of your best grip you're using right now: total G against the best you've ever
 * pulled (saved drives or this one), as an arc that turns amber, then red, near the limit.
 */
@Composable
internal fun GripUsedWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val gi = ctx.state.gInfo
    val best = max(ctx.records?.bestCombined ?: 0.0, gi.peak.combined)
    val total = if (ctx.hold) gi.holdTotal else gi.total
    val share = if (best >= GInfo.MIN_MAX_FOR_SHARE) (total / best).coerceIn(0.0, 1.0) else null
    val ign = LocalIgnition.current.level
    val shown = max(share ?: 0.0, ign.toDouble())
    val color = when {
        shown >= 0.85 -> p.red
        shown >= 0.6 -> p.amber
        else -> p.green
    }
    Tile(modifier, label = "GRIP USED") {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 4.u)) {
            val d = LocalDims.current
            ArcGauge(share?.toFloat() ?: 0f, color, Modifier.fillMaxSize())
            val fit = dialFit(maxWidth.value, maxHeight.value, 270f, 0f)
            val text = if (share == null && ign <= 0f) "—" else (shown * 100).roundToInt().toString()
            val size = fitNumber("100", "%", fit.r * 1.15f / d.scale, fit.r * 0.58f / d.scale)
            Column(
                Modifier.align(Alignment.TopCenter).offset(y = (fit.c.y - size * d.scale * 0.55f).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Numeric(text, size, color = if (share == null) p.faint else p.text)
                    if (text != "—") {
                        HSpace(max(3f, size * 0.04f))
                        DText("%", size * 0.36f, Modifier.padding(bottom = (size * 0.07f).u), p.label, FontWeight.SemiBold)
                    }
                }
                VSpace(4f)
                DText(
                    if (share == null) "AFTER A FEW CORNERS" else "OF ${Fmt.g(best)} G BEST",
                    (size * 0.2f).coerceIn(12f, 18f), Modifier.width((fit.r * 1.4f).dp),
                    color = p.textDim, weight = FontWeight.SemiBold, align = TextAlign.Center, maxLines = 2,
                )
            }
        }
    }
}

/**
 * Cornering G on a needle, left to right like a boost gauge, with pointers at the drive's
 * hardest left and right. The scale stretches to 1.6 G once you've gone past 1.1.
 */
@Composable
internal fun GNeedleWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val gi = s.gInfo
    val lat = if (ctx.hold) gi.holdLat else gi.lat
    val peakSide = max(gi.peak.left, gi.peak.right)
    val top = if (peakSide > 1.1) 1.6f else 1.2f
    val word = side(lat)
    Tile(modifier, label = "CORNERING G", labelRight = word, labelRightColor = p.amber) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 4.u)) {
            val d = LocalDims.current
            NeedleDial(
                value = gi.lat.toFloat(),
                min = -top, max = top, minor = 0.1f, major = 0.4f,
                label = ::gLabel,
                modifier = Modifier.fillMaxSize(),
                fill = p.amber, fillFrom = 0f,
                marks = listOf(-gi.peak.left.toFloat(), gi.peak.right.toFloat()).filter { abs(it) > 0.05f },
                ends = "L" to "R",
                smoothMs = if (s.gSource == GSource.IMU) 120 else 700,
                below = 0.62f,
            )
            // The number sits under the hub, between the ends of the arc.
            val margin = 12f * d.scale * 2.6f
            val fit = dialFit(maxWidth.value, maxHeight.value, 240f, margin, 0.62f)
            val size = fitNumber("0.00", "G", fit.r * 0.95f / d.scale, fit.r * 0.42f / d.scale)
            Row(
                Modifier.align(Alignment.TopCenter).offset(y = (fit.c.y + max(fit.r * 0.14f, 14f * d.scale)).dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Numeric(Fmt.g(abs(lat)), size, color = if (word != null) p.text else p.textDim)
                HSpace(max(3f, size * 0.05f))
                DText("G", max(13f, size * 0.26f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold)
            }
        }
    }
}

/** Dial numbers: "0", ".4", ".8", "1.2". */
private fun gLabel(v: Float): String {
    val a = (abs(v) * 10).roundToInt()
    return when {
        a == 0 -> "0"
        a < 10 -> ".$a"
        else -> "${a / 10}.${a % 10}"
    }
}

/** A big lamp that says what the car is doing, in the track map's colours. */
@Composable
internal fun DrivingStateWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val stopped = s.speedMps < 1.0 && !LocalIgnition.current.active
    val (word, color) = when {
        stopped -> "STOPPED" to p.textDim
        s.zone == Zone.BRAKE -> "BRAKING" to p.red
        s.zone == Zone.THROTTLE -> "THROTTLE" to p.green
        s.zone == Zone.CORNER -> "CORNERING" to p.amber
        else -> "COASTING" to p.slate
    }
    val active = !stopped && s.zone != Zone.COAST
    Tile(modifier, label = "DRIVING STATE") {
        VSpace(6f)
        val shape = controlShape()
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(shape)
                .background(color.copy(alpha = if (active) 0.2f else 0.08f))
                .border(if (active) 2.u else 1.u, color.copy(alpha = if (active) 0.9f else 0.4f), shape),
            contentAlignment = Alignment.Center,
        ) {
            val d = LocalDims.current
            val size = fitWord("CORNERING", maxWidth.value / d.scale - 24f, maxHeight.value / d.scale)
            DText(word, size, color = if (active) color else p.textDim, weight = FontWeight.ExtraBold, tracking = 0.04f)
        }
    }
}

private val RECORD_DAY = SimpleDateFormat("d MMM yyyy", Locale.US)

/**
 * Your best-ever cornering and braking G (and launch, when there's room) from saved drives, with
 * the date, and this drive's best underneath: green once today's beats it.
 */
@Composable
internal fun GRecordsWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val records = ctx.records
    val peak = ctx.state.gInfo.peak
    Tile(modifier, label = "G RECORDS", labelRight = if (records?.demo == true) "DEMO" else "ALL TIME", labelRightColor = p.purple) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            when {
                records == null -> DText("Working out your records…", 19f, Modifier.align(Alignment.CenterStart), p.textDim, FontWeight.Medium)
                records.drives.isEmpty() -> DText("Set after your first saved drive.", 19f, Modifier.align(Alignment.CenterStart), p.textDim, FontWeight.Medium, maxLines = 2)
                else -> {
                    val kinds = buildList {
                        add(Triple(RecordKind.CORNER, "CORNER", max(peak.left, peak.right)))
                        add(Triple(RecordKind.BRAKE, "BRAKING", peak.brake))
                        if (wU >= 460f) add(Triple(RecordKind.ACCEL, "LAUNCH", peak.accel))
                    }
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.u)) {
                        for ((kind, title, today) in kinds) {
                            val best = records.entries[kind]
                            val value = best?.spot?.value
                            val beaten = value != null && today > value + 0.005
                            MiniStat(
                                title, value?.let { Fmt.g(it) } ?: "—", "G", Modifier.weight(1f).fillMaxHeight(),
                                valueColor = p.purple, fitAs = "0.00",
                                sub = if (today > 0.02) "TODAY ${Fmt.g(today)}" else "TODAY —",
                                subColor = if (beaten) p.green else p.textDim,
                                note = best?.let { RECORD_DAY.format(Date(it.utcMs)).uppercase(Locale.US) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Corners taken this drive, with their average and best peak G. */
@Composable
internal fun CornerStatsWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val gi = ctx.state.gInfo
    Tile(modifier, label = "CORNER STATS") {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.u)) {
            MiniStat("CORNERS", gi.corners.toString(), null, Modifier.weight(0.8f).fillMaxHeight(), fitAs = "888")
            MiniStat("AVERAGE", gi.avgCornerG?.let { Fmt.g(it) } ?: "—", "G", Modifier.weight(1f).fillMaxHeight(), fitAs = "0.00")
            MiniStat(
                "BEST", if (gi.corners > 0) Fmt.g(gi.bestCornerG) else "—", "G", Modifier.weight(1f).fillMaxHeight(),
                valueColor = if (gi.corners > 0) p.accent else p.text, fitAs = "0.00",
            )
        }
    }
}
