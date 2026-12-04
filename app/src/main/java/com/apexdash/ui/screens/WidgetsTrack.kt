package com.apexdash.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.apexdash.core.Fmt
import com.apexdash.core.engine.LapInfo
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.LedStyle
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.SectorStrip
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.TrackMap
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.roundToInt

private const val NO_TRACK = "Set a start/finish line on the TRACK tab and your laps are timed here."

private fun lapTitle(lap: LapInfo?): String? = when {
    lap == null -> null
    lap.lapStartMs == null -> "OUT LAP"
    else -> "LAP ${lap.lapNumber}"
}

/** The live map: your line coloured by braking, throttle and cornering, the timing lines and the car. */
@Composable
internal fun TrackMapWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val lap = ctx.state.lap
    Tile(modifier, label = lap?.trackName ?: "MAP", labelRight = lapTitle(lap), labelRightColor = p.text) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (ctx.map.path.count < 2) {
                DText("Your line draws here as you drive", 18f, Modifier.align(Alignment.Center), p.faint, FontWeight.SemiBold, maxLines = 2)
            }
            TrackMap(ctx.map, Modifier.fillMaxSize(), alongLongSide = true)
        }
    }
}

/**
 * The live gap to your best lap as an LED bar that grows from the middle (green gaining, red
 * losing, full at a second) with the number beside it, or above it when there's height.
 */
@Composable
internal fun DeltaBarWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val lap = ctx.state.lap
    val delta = lap?.deltaMs
    val color = when {
        delta == null -> p.label
        delta <= 0 -> p.green
        else -> p.red
    }
    Tile(modifier, label = "Δ BEST LAP", labelRight = lap?.predictedMs?.let { "PRED ${Fmt.lapTime(it)}" } ?: lapTitle(lap)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val level = delta?.let { abs(it) / 1000f } ?: 0f
            val text = delta?.let { Fmt.delta(it) } ?: "—"
            if (hU < 110f) {
                // One row: the number on the left, the bar filling the rest.
                val size = fitNumber("+0.00", null, wU * 0.32f, hU)
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Numeric(text, size, color = color)
                    HSpace(14f)
                    LedBar(level, Modifier.weight(1f).height((hU * 0.34f).coerceIn(10f, 26f).u), LedStyle.CENTER, color, segments = ((wU * 0.6f) / 26f).roundToInt().coerceIn(8, 30) / 2 * 2)
                }
            } else {
                val barH = (hU * 0.16f).coerceIn(12f, 30f)
                val size = fitNumber("+0.00", null, wU, hU - barH - 16f)
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Numeric(text, size, color = color) }
                    VSpace(10f)
                    LedBar(level, Modifier.fillMaxWidth().height(barH.u), LedStyle.CENTER, color, segments = (wU / 30f).roundToInt().coerceIn(8, 32) / 2 * 2)
                }
            }
        }
    }
}

/** S1, S2 and S3 coloured like a timing screen; the strip scales with the space it's given. */
@Composable
internal fun SectorsWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val lap = ctx.state.lap
    if (lap != null && lap.sectors.isNotEmpty()) {
        Scaled(554f, 150f, modifier) { SectorStrip(lap.sectors, Modifier.fillMaxSize()) }
    } else {
        Tile(modifier, label = "SECTORS") {
            VSpace(6f)
            DText(if (lap == null) NO_TRACK else "Split automatically after your first full lap.", 18f, color = p.textDim, weight = FontWeight.Medium, maxLines = 3)
        }
    }
}

/** Last lap with its gap to your best, the best (purple when it's the all-time best) and the predicted time. */
@Composable
internal fun LastBestWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val lap = ctx.state.lap
    val rows = if (lap == null) emptyList() else buildList {
        val gap = lap.lastLapDeltaMs?.takeIf { it != 0L }
        add(ListRow("LAST", lap.lastLapMs?.let { Fmt.lapTime(it) } ?: "—", valueColor = if (lap.lastLapValid) p.text else p.label,
            note = gap?.let { Fmt.delta(it) }, noteColor = if ((gap ?: 0) <= 0) p.green else p.red))
        val allTime = lap.bestLapMs != null && lap.bestLapMs == lap.allTimeBestMs
        add(ListRow("BEST", lap.bestLapMs?.let { Fmt.lapTime(it) } ?: "—", valueColor = if (allTime) p.purple else p.text,
            note = lap.allTimeBestMs?.takeIf { !allTime && lap.bestLapMs != null }?.let { "ALL ${Fmt.lapTime(it)}" }, noteColor = p.purple))
        add(ListRow("PRED", lap.predictedMs?.let { Fmt.lapTime(it) } ?: "—", valueColor = p.textDim))
    }
    ListTile("LAST & BEST", rows, modifier, labelRight = lapTitle(lap), labelRightColor = p.text, empty = NO_TRACK)
}

/** Your best sectors added together: the lap you've already shown you can do. */
@Composable
internal fun IdealLapWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val lap = ctx.state.lap
    val ideal = lap?.theoreticalBestMs
    val best = lap?.bestLapMs
    val sub = when {
        lap == null -> "NO TRACK SET"
        ideal == null -> "AFTER A FULL LAP"
        best != null && best > ideal -> "${Fmt.seconds(best - ideal)} S TO FIND"
        else -> "YOUR BEST LAP"
    }
    ValueTile("IDEAL LAP", ideal?.let { Fmt.lapTime(it) } ?: "—", null, modifier, valueColor = if (ideal != null) p.purple else p.text, fitAs = "8:88.88", sub = sub)
}

/** This session's laps, newest first, with each one's gap to the best; the best in purple. */
@Composable
internal fun LapListWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val lap = ctx.state.lap
    val laps = lap?.laps.orEmpty()
    val best = laps.filter { it.valid }.minOfOrNull { it.timeMs }
    val rows = laps.asReversed().map { l ->
        val isBest = l.valid && l.timeMs == best
        val gap = if (best != null && l.valid && !isBest) l.timeMs - best else null
        ListRow(
            "LAP ${l.number}", Fmt.lapTime(l.timeMs),
            valueColor = when {
                !l.valid -> p.label
                isBest -> p.purple
                else -> p.text
            },
            note = when {
                !l.valid -> "VOID"
                isBest -> "BEST"
                else -> gap?.let { Fmt.delta(it) }
            },
            noteColor = if (isBest) p.purple else if (!l.valid) p.label else p.red,
        )
    }
    ListTile(
        "LAP LIST", rows, modifier,
        labelRight = if (laps.isEmpty()) lap?.trackName else "${laps.size} ${if (laps.size == 1) "LAP" else "LAPS"}",
        labelRightColor = p.textDim,
        empty = if (lap == null) NO_TRACK else "Laps appear here as you cross the line.",
        minRowH = 44f,
    )
}
