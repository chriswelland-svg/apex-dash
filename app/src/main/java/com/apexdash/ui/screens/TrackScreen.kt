package com.apexdash.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.LapInfo
import com.apexdash.core.engine.MapModel
import com.apexdash.core.geo.Vec2
import com.apexdash.core.model.Track
import com.apexdash.ui.components.ButtonStyle
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.DashButton
import com.apexdash.ui.components.Dot
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.LedStyle
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.SectorStrip
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.TrackMap
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.apexdash.ui.theme.LocalSkin

@Composable
fun TrackScreen(
    state: DashState,
    map: MapModel,
    clock: StateFlow<Long>,
    units: UnitSystem,
    savedTracks: List<Track>,
    onSetHere: () -> Unit,
    onTapMap: (Vec2, Double) -> Unit,
    onSelectTrack: (Track) -> Unit,
    onClearTrack: () -> Unit,
) {
    val p = LocalPalette.current
    val lap = state.lap
    var picker by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            val delta = lap?.deltaMs
            LedBar(
                level = delta?.let { (abs(it) / 1000f) } ?: 0f,
                modifier = Modifier.fillMaxWidth().height(18.u),
                style = LedStyle.CENTER,
                color = if ((delta ?: 0) <= 0) p.green else p.red,
            )
            VSpace(10f)
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                Tile(
                    Modifier.weight(1.55f).fillMaxHeight(),
                    label = lap?.trackName ?: "TRACK MAP",
                    labelRight = when {
                        lap == null -> null
                        lap.lapStartMs == null -> "OUT LAP"
                        else -> "LAP ${lap.lapNumber}"
                    },
                    labelRightColor = p.text,
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (map.path.count < 2) {
                            DText("Your driving line will draw here", 24f, Modifier.align(Alignment.Center), p.faint, FontWeight.SemiBold)
                        }
                        TrackMap(map, Modifier.fillMaxSize(), onTap = if (lap == null) onTapMap else null)
                        Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.CenterVertically) {
                            Legend(p.red, "BRAKE")
                            HSpace(16f)
                            Legend(p.green, "THROTTLE")
                            HSpace(16f)
                            Legend(p.amber, "CORNER")
                        }
                        Row(Modifier.align(Alignment.TopEnd)) {
                            Numeric(Fmt.speed(state.speedMps, units).toString(), 40f, color = p.textDim)
                            HSpace(6f)
                            DText(Fmt.speedUnit(units), 16f, Modifier.padding(top = 18.u), p.label, FontWeight.SemiBold)
                        }
                        if (lap != null) {
                            DashButton("TRACK", { picker = true }, Modifier.align(Alignment.BottomEnd), ButtonStyle.GHOST, size = 18f, height = 48f)
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                    if (lap == null) {
                        NoTrackPanel(state.pendingGate, savedTracks.isNotEmpty(), onSetHere, { picker = true }, Modifier.fillMaxSize())
                    } else {
                        LapPanels(lap, clock)
                    }
                }
            }
        }
        if (picker) {
            TrackPicker(
                tracks = savedTracks,
                current = lap?.trackName,
                onSelect = { onSelectTrack(it); picker = false },
                onNewHere = { onSetHere(); picker = false },
                onClear = { onClearTrack(); picker = false },
                onDismiss = { picker = false },
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.LapPanels(lap: LapInfo, clock: StateFlow<Long>) {
    val p = LocalPalette.current
    Tile(
        Modifier.weight(1.2f).fillMaxWidth(),
        label = "LAP TIME",
        labelRight = lap.predictedMs?.let { "PRED ${Fmt.lapTime(it)}" },
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            LapClock(lap.lapStartMs, clock, roundel = lap.lapNumber.takeIf { LocalSkin.current.roundel })
        }
    }
    val d = lap.deltaMs
    Tile(Modifier.weight(1f).fillMaxWidth(), label = "Δ BEST LAP") {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Numeric(d?.let { Fmt.delta(it) } ?: "—", 104f, color = when {
                d == null -> p.faint
                d <= 0 -> p.green
                else -> p.red
            })
        }
    }
    Row(Modifier.weight(0.8f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
        Tile(Modifier.weight(1f).fillMaxHeight(), label = "BEST", labelRight = lap.allTimeBestMs?.takeIf { it != lap.bestLapMs }?.let { "ALL ${Fmt.lapTime(it)}" }) {
            Spacer(Modifier.weight(1f))
            Numeric(lap.bestLapMs?.let { Fmt.lapTime(it) } ?: "—", 46f, color = if (lap.bestLapMs != null && lap.bestLapMs == lap.allTimeBestMs) p.purple else p.text)
        }
        Tile(Modifier.weight(1f).fillMaxHeight(), label = "LAST", labelRight = lap.lastLapDeltaMs?.takeIf { it != 0L }?.let { Fmt.delta(it) }, labelRightColor = p.red) {
            Spacer(Modifier.weight(1f))
            Numeric(lap.lastLapMs?.let { Fmt.lapTime(it) } ?: "—", 46f, color = if (lap.lastLapValid) p.text else p.label)
        }
    }
    if (lap.sectors.isNotEmpty()) {
        SectorStrip(lap.sectors, Modifier.fillMaxWidth().height(96.u))
    } else {
        Tile(Modifier.fillMaxWidth().height(96.u), label = "SECTORS") {
            Spacer(Modifier.weight(1f))
            DText("Split automatically after your first full lap", 20f, color = p.textDim, weight = FontWeight.Medium)
        }
    }
}

@Composable
private fun LapClock(lapStartMs: Long?, clock: StateFlow<Long>, roundel: Int? = null) {
    val p = LocalPalette.current
    val now by clock.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        if (lapStartMs == null) {
            Numeric("—:——.—", 112f, color = p.faint)
        } else {
            Numeric(Fmt.lapClock(now - lapStartMs), 112f)
            // The lap number on its door, beside the clock while a lap time leaves it the room (under 10 minutes).
            if (roundel != null && now - lapStartMs < 600_000) LapRoundel(roundel, Modifier.align(Alignment.CenterEnd))
        }
    }
}

/** A lap number in an ivory race-number roundel, like the number on a Le Mans car's door. */
@Composable
private fun LapRoundel(number: Int, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val text = number.toString()
    Box(modifier.size(84.u).clip(CircleShape).background(p.roundel), contentAlignment = Alignment.Center) {
        Numeric(text, when (text.length) { 1 -> 60f; 2 -> 48f; else -> 36f }, color = p.roundelText)
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(18.u).height(5.u).clip(RoundedCornerShape(2.u)).background(color))
        HSpace(6f)
        Label(label, size = 14f)
    }
}

@Composable
private fun NoTrackPanel(pending: Boolean, hasSaved: Boolean, onSetHere: () -> Unit, onPick: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = "START / FINISH") {
        VSpace(14f)
        DText(if (pending) "Line placed" else "No timing line yet", 40f, color = p.text, weight = FontWeight.Bold)
        VSpace(12f)
        DText(
            if (pending) "Drive off and the line will face your direction of travel."
            else "Press the button while crossing the line, or tap your driving line on the map. Laps you've already driven are timed too.",
            22f, color = p.textDim, weight = FontWeight.Medium, maxLines = 4,
        )
        Spacer(Modifier.weight(1f))
        DashButton("SET LINE HERE", onSetHere, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, height = 76f, size = 26f)
        if (hasSaved) {
            VSpace(10f)
            DashButton("SAVED TRACKS", onPick, Modifier.fillMaxWidth(), height = 64f)
        }
    }
}

@Composable
private fun TrackPicker(
    tracks: List<Track>,
    current: String?,
    onSelect: (Track) -> Unit,
    onNewHere: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Tile(Modifier.width(640.u).fillMaxHeight(0.86f).clickable(enabled = false) {}, label = "TRACKS") {
            VSpace(8f)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.u)) {
                items(tracks, key = { it.id }) { t ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(72.u)
                            .clip(RoundedCornerShape(5.u))
                            .background(p.tileHi)
                            .clickable { onSelect(t) }
                            .padding(horizontal = 18.u),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (t.name == current) {
                            Dot(p.accent, 10f)
                            HSpace(12f)
                        }
                        DText(t.name, 28f, Modifier.weight(1f), p.text)
                        Label(t.bestLapMs?.let { "BEST ${Fmt.lapTime(it)}" } ?: "NO LAPS", color = p.textDim)
                    }
                }
            }
            VSpace(10f)
            Row(horizontalArrangement = Arrangement.spacedBy(10.u)) {
                DashButton("NEW LINE HERE", onNewHere, Modifier.weight(1f), ButtonStyle.PRIMARY)
                DashButton("STOP TIMING", onClear, Modifier.weight(1f))
                DashButton("CLOSE", onDismiss, Modifier.weight(0.7f), ButtonStyle.GHOST)
            }
        }
    }
}
