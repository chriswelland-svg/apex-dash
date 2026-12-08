package com.apexdash.ui.screens

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.PerfResult
import com.apexdash.core.perf.PerfTimer
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlin.math.max

/** "0–60 MPH": the drag-strip conventions are in mph whatever the dash's units. */
private fun perfName(kind: PerfKind): String {
    val mph = kind == PerfKind.ZERO_30 || kind == PerfKind.ZERO_60 || kind == PerfKind.SIXTY_ZERO || kind.rolling
    return if (mph) "${kind.label} MPH" else kind.label
}

/** Braking is measured in distance; everything else in seconds. */
private fun perfValue(r: PerfResult, units: UnitSystem): String =
    if (r.kind == PerfKind.SIXTY_ZERO) Fmt.shortDistance(r.distanceM, units) else Fmt.seconds(r.timeMs)

private fun perfUnit(kind: PerfKind, units: UnitSystem): String =
    if (kind == PerfKind.SIXTY_ZERO) Fmt.shortDistanceUnit(units) else "S"

/**
 * The drag timer at a glance: ARMED when you've stopped, the running clock on launch, then the
 * result (purple when it's a best) until the next run.
 */
@Composable
internal fun DragTimerWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val perf = s.perf
    val book = ctx.perf
    val hz = s.gps.hz
    Tile(modifier, label = "DRAG TIMER", labelRight = if (hz >= 1.5) "${hz.toInt()} HZ" else "1 HZ", labelRightColor = p.textDim) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val subSize = (hU * 0.13f).coerceIn(14f, 22f)
            val box = lineBox()
            when (perf.phase) {
                PerfTimer.Phase.ARMED -> Column {
                    DText("ARMED", box.capWord(fitWord("ARMED", wU, hU - subSize - 10f), hU, 8f + box.line(subSize)), color = p.green, weight = FontWeight.ExtraBold, tracking = 0.04f)
                    VSpace(8f)
                    DText("Launch when ready", subSize, color = p.textDim, weight = FontWeight.Medium)
                }
                PerfTimer.Phase.RUNNING -> {
                    val now by ctx.clock.collectAsStateWithLifecycle()
                    val start = perf.runStartMs
                    val size = box.capNumber(fitNumber("88.88", "S", wU, hU - subSize - 10f), hU, 8f + box.bottomLine(subSize))
                    Column {
                        Numeric(if (start != null) Fmt.seconds((now - start).coerceAtLeast(0)) else "0.00", size, color = p.accent)
                        VSpace(8f)
                        DText("${Fmt.shortDistance(perf.runDistanceM, ctx.units)} ${Fmt.shortDistanceUnit(ctx.units)}", subSize, color = p.textDim, weight = FontWeight.SemiBold)
                    }
                }
                PerfTimer.Phase.IDLE -> {
                    val last = book.history.firstOrNull()
                    val status = if (s.speedMps < 0.5) "HOLD STILL TO ARM" else "STOP TO ARM"
                    if (last == null) {
                        Column {
                            DText(status, fitWord("HOLD STILL TO ARM", wU, (hU - subSize - 10f) * 0.6f), color = p.label, weight = FontWeight.ExtraBold, tracking = 0.04f)
                            VSpace(8f)
                            DText("Times arm when you come to a stop", subSize, color = p.textDim, weight = FontWeight.Medium, maxLines = 2)
                        }
                    } else {
                        val isBest = book.best[last.kind] == last
                        val unit = perfUnit(last.kind, ctx.units)
                        val line = subSize * 0.9f
                        val size = box.capNumber(fitNumber("88.88", unit, wU, hU - 2 * subSize - 20f), hU, box.line(line) + 12f + box.bottomLine(line))
                        Column {
                            Label("LAST · ${perfName(last.kind)}", size = subSize * 0.9f, color = if (isBest) p.purple else p.label)
                            VSpace(6f)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Numeric(perfValue(last, ctx.units), size, color = if (isBest) p.purple else p.text)
                                HSpace(max(4f, size * 0.05f))
                                DText(unit, max(14f, size * 0.24f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold)
                            }
                            VSpace(6f)
                            DText(status, subSize * 0.9f, color = p.textDim, weight = FontWeight.SemiBold, tracking = 0.04f)
                        }
                    }
                }
            }
        }
    }
}

/** Best 0–60, quarter mile (with trap speed) and 60–0 braking distance, across all drives. */
@Composable
internal fun PersonalBestsWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val units = ctx.units
    val rows = listOf(PerfKind.ZERO_60, PerfKind.QUARTER_MILE, PerfKind.SIXTY_ZERO).map { kind ->
        val best = ctx.perf.best[kind]
        ListRow(
            perfName(kind), best?.let { perfValue(it, units) } ?: "—", perfUnit(kind, units),
            valueColor = if (best != null) p.purple else p.faint,
            note = best?.trapSpeedMps?.let { "${Fmt.speed(it, units)} ${Fmt.speedUnit(units)}" },
            noteColor = p.textDim,
        )
    }
    ListTile("PERSONAL BESTS", rows, modifier, labelRight = if (ctx.state.demo) "DEMO" else null, labelRightColor = p.blue)
}

/** In-gear pulls: the latest of each (purple when it's your best) and the best beside it. */
@Composable
internal fun RollingTimesWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val rows = listOf(PerfKind.ROLL_30_70, PerfKind.ROLL_50_70, PerfKind.ROLL_60_100).map { kind ->
        val last = ctx.perf.last[kind]
        val best = ctx.perf.best[kind]
        ListRow(
            perfName(kind), last?.let { Fmt.seconds(it.timeMs) } ?: "—", "S",
            valueColor = when {
                last == null -> p.faint
                last == best -> p.purple
                else -> p.text
            },
            note = best?.takeIf { it != last }?.let { "BEST ${Fmt.seconds(it.timeMs)}" },
            noteColor = p.purple,
        )
    }
    ListTile("ROLLING TIMES", rows, modifier)
}
