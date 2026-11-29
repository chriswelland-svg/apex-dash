package com.apexdash.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.MPH_TO_MPS
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.PerfResult
import com.apexdash.core.perf.PerfTimer
import com.apexdash.data.PerfBook
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlinx.coroutines.flow.StateFlow

@Composable
fun TimersScreen(state: DashState, book: PerfBook, units: UnitSystem, clock: StateFlow<Long>, rollout: Boolean) {
    val perf = state.perf
    Column(Modifier.fillMaxSize()) {
        val active = perf.phase != PerfTimer.Phase.IDLE
        LedBar(if (active) (state.speedMps / (60 * MPH_TO_MPS)).toFloat() else 0f, Modifier.fillMaxWidth().height(18.u))
        VSpace(10f)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
            StatusTile(state, book, units, clock, rollout, Modifier.weight(1.05f).fillMaxHeight())
            Column(Modifier.weight(2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                    ResultTile(PerfKind.ZERO_30, book, units, Modifier.weight(1f).fillMaxHeight())
                    ResultTile(PerfKind.ZERO_60, book, units, Modifier.weight(1f).fillMaxHeight())
                    ResultTile(PerfKind.ZERO_100KMH, book, units, Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                    ResultTile(PerfKind.EIGHTH_MILE, book, units, Modifier.weight(1f).fillMaxHeight())
                    ResultTile(PerfKind.QUARTER_MILE, book, units, Modifier.weight(1f).fillMaxHeight())
                    ResultTile(PerfKind.SIXTY_ZERO, book, units, Modifier.weight(1f).fillMaxHeight())
                }
                // Rolling pulls: timed whenever you accelerate hard through both speeds.
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                    for (kind in listOf(PerfKind.ROLL_30_70, PerfKind.ROLL_40_60, PerfKind.ROLL_50_70, PerfKind.ROLL_60_100)) {
                        ResultTile(kind, book, units, Modifier.weight(1f).fillMaxHeight(), compact = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusTile(state: DashState, book: PerfBook, units: UnitSystem, clock: StateFlow<Long>, rollout: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val perf = state.perf
    val hz = state.gps.hz
    Tile(modifier, label = "DRAG TIMER", labelRight = if (hz >= 1.5) "${hz.toInt()} HZ GPS" else "1 HZ GPS") {
        VSpace(16f)
        when (perf.phase) {
            PerfTimer.Phase.ARMED -> {
                DText("ARMED", 76f, color = p.green, weight = FontWeight.ExtraBold, tracking = 0.04f)
                VSpace(8f)
                DText("Launch when ready", 24f, color = p.textDim, weight = FontWeight.Medium)
            }
            PerfTimer.Phase.RUNNING -> {
                val now by clock.collectAsStateWithLifecycle()
                val start = perf.runStartMs
                Numeric(if (start != null) Fmt.seconds((now - start).coerceAtLeast(0)) else "0.00", 96f, color = p.accent)
                VSpace(8f)
                DText("${Fmt.shortDistance(perf.runDistanceM, units)} ${Fmt.shortDistanceUnit(units)}", 26f, color = p.textDim, weight = FontWeight.SemiBold)
            }
            PerfTimer.Phase.IDLE -> {
                val stopped = state.speedMps < 0.5
                DText(if (stopped) "HOLD STILL" else "STOP TO ARM", 56f, color = p.label, weight = FontWeight.ExtraBold, tracking = 0.04f)
                VSpace(8f)
                DText("Times arm when you come to a stop", 22f, color = p.textDim, weight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.weight(1f))
        if (book.history.isNotEmpty()) {
            Label("RECENT RUNS", size = 15f)
            VSpace(8f)
            book.history.take(4).forEach { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.u), verticalAlignment = Alignment.Bottom) {
                    DText(r.kind.label, 21f, Modifier.weight(1f), p.textDim, FontWeight.SemiBold, tracking = 0.04f)
                    Numeric(valueOf(r, units), 28f, color = if (book.best[r.kind] == r) p.purple else p.text)
                    HSpace(4f)
                    DText(unitOf(r.kind, units), 16f, Modifier.padding(bottom = 2.u), p.label, FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.weight(0.6f))
        }
        Label("SPEED")
        Row(verticalAlignment = Alignment.Bottom) {
            Numeric(Fmt.speed(state.speedMps, units).toString(), 64f)
            HSpace(8f)
            DText(Fmt.speedUnit(units), 22f, Modifier.padding(bottom = 6.u), p.label, FontWeight.SemiBold)
        }
        VSpace(14f)
        val accuracy = when {
            hz >= 9 -> "±0.05 S"
            hz >= 4 -> "±0.1 S"
            else -> "±0.3 S"
        }
        Label("ACCURACY ABOUT $accuracy · ROLLOUT ${if (rollout) "ON" else "OFF"}", color = p.label, size = 14f)
    }
}

@Composable
private fun ResultTile(kind: PerfKind, book: PerfBook, units: UnitSystem, modifier: Modifier, compact: Boolean = false) {
    val p = LocalPalette.current
    val last = book.last[kind]
    val best = book.best[kind]
    // Targets are fixed (drag-strip conventions), so the label always names the real target.
    val mph = kind == PerfKind.ZERO_30 || kind == PerfKind.ZERO_60 || kind == PerfKind.SIXTY_ZERO || kind.rolling
    val label = if (mph) "${kind.label} MPH" else kind.label
    // Narrow tiles move "BEST" from the title row to the line under the time.
    Tile(modifier, label = label, labelRight = if (compact) null else best?.let { "BEST ${valueOf(it, units)}" }, labelRightColor = p.purple) {
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.Bottom) {
            Numeric(last?.let { valueOf(it, units) } ?: "—", if (compact) 56f else 64f, color = if (last != null && last == best) p.purple else p.text)
            HSpace(8f)
            DText(unitOf(kind, units), 22f, Modifier.padding(bottom = 6.u), p.label, FontWeight.SemiBold)
        }
        VSpace(6f)
        val sub = when {
            compact && best != null && best != last -> "BEST ${valueOf(best, units)}"
            last == null -> if (compact) "NO PULL YET" else " "
            last.trapSpeedMps != null -> "TRAP ${Fmt.speed(last.trapSpeedMps!!, units)} ${Fmt.speedUnit(units)}"
            kind == PerfKind.SIXTY_ZERO -> "${Fmt.seconds(last.timeMs)} S"
            else -> "${Fmt.shortDistance(last.distanceM, units)} ${Fmt.shortDistanceUnit(units)}"
        }
        Label(sub, color = if (sub.startsWith("BEST")) p.purple else p.textDim, size = 15f)
        Spacer(Modifier.weight(0.3f))
    }
}

private fun valueOf(r: PerfResult, units: UnitSystem): String =
    if (r.kind == PerfKind.SIXTY_ZERO) Fmt.shortDistance(r.distanceM, units) else Fmt.seconds(r.timeMs)

private fun unitOf(kind: PerfKind, units: UnitSystem): String =
    if (kind == PerfKind.SIXTY_ZERO) Fmt.shortDistanceUnit(units) else "S"
