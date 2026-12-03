package com.apexdash.ui.screens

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.physics.Turning
import com.apexdash.ui.components.CentreBar
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.TurnGauge
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.VerticalMeter
import com.apexdash.ui.components.loadFraction
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The driving page, after the GT-R's: accelerator and brake meters and a steering-style turn dial.
 * Without pedal or steering sensors they show what the inputs achieve: acceleration and braking
 * G, and how fast and how tightly the car is turning.
 */
@Composable
fun DrivingScreen(state: DashState, units: UnitSystem, hold: Boolean) {
    val p = LocalPalette.current
    val gi = state.gInfo
    val lon = gi.lon
    val shownLon = if (hold) gi.holdLon else gi.lon
    Column(Modifier.fillMaxSize()) {
        LedBar(state.g.loadFraction(1.0), Modifier.fillMaxWidth().height(18.u))
        VSpace(10f)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
            PedalTile(
                "ACCEL", live = lon.coerceAtLeast(0.0), shown = shownLon.coerceAtLeast(0.0), peak = gi.peak.accel,
                scale = 0.6, color = p.green, ticks = listOf(0f to "0", 1 / 3f to ".2", 2 / 3f to ".4", 1f to ".6"),
                modifier = Modifier.width(172.u).fillMaxHeight(),
            )
            PedalTile(
                "BRAKING", live = (-lon).coerceAtLeast(0.0), shown = (-shownLon).coerceAtLeast(0.0), peak = gi.peak.brake,
                scale = 1.2, color = p.red, ticks = listOf(0f to "0", 1 / 3f to ".4", 2 / 3f to ".8", 1f to "1.2"),
                modifier = Modifier.width(172.u).fillMaxHeight(),
            )
            TurnTile(gi.lat, state.speedMps, units, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(238.u).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                Tile(Modifier.weight(1f).fillMaxWidth(), label = "SPEED") {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Numeric(Fmt.speed(state.speedMps, units).toString(), 110f)
                            HSpace(6f)
                            DText(Fmt.speedUnit(units), 20f, Modifier.padding(bottom = 12.u), p.label, FontWeight.SemiBold)
                        }
                    }
                }
                LateralBarTile(gi, hold, Modifier.weight(0.8f).fillMaxWidth())
            }
        }
    }
}

/** Lateral G as a number and a centre-zero bar that fills towards the side the car is turning. */
@Composable
internal fun LateralBarTile(gi: com.apexdash.core.gforce.GInfo, hold: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val lat = gi.lat
    Tile(
        modifier,
        label = "LATERAL G",
        labelRight = when {
            lat > 0.05 -> "RIGHT"
            lat < -0.05 -> "LEFT"
            else -> null
        },
        labelRightColor = p.amber,
    ) {
        Spacer(Modifier.weight(1f))
        Numeric(Fmt.g(abs(if (hold) gi.holdLat else lat)), 64f)
        VSpace(12f)
        CentreBar(lat.toFloat(), p.amber, Modifier.fillMaxWidth().height(14.u))
        VSpace(6f)
        Row(Modifier.fillMaxWidth()) {
            Label("1 G L", size = 14f)
            Spacer(Modifier.weight(1f))
            Label("0", size = 14f)
            Spacer(Modifier.weight(1f))
            Label("R 1 G", size = 14f)
        }
    }
}

@Composable
internal fun PedalTile(
    label: String,
    live: Double,
    shown: Double,
    peak: Double,
    scale: Double,
    color: Color,
    ticks: List<Pair<Float, String>>,
    modifier: Modifier,
) {
    val p = LocalPalette.current
    Tile(modifier, label = label) {
        VSpace(12f)
        VerticalMeter(
            level = (live / scale).toFloat(),
            peak = (peak / scale).toFloat().takeIf { peak > 0.02 },
            color = color,
            ticks = ticks,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        VSpace(12f)
        Row(verticalAlignment = Alignment.Bottom) {
            Numeric(Fmt.g(shown), 56f, color = if (shown > 0.05) color else p.text)
            HSpace(4f)
            DText("G", 20f, Modifier.padding(bottom = 7.u), p.label, FontWeight.SemiBold)
        }
        VSpace(4f)
        Label(if (peak > 0.02) "MAX ${Fmt.g(peak)}" else "MAX —", color = p.textDim, size = 15f)
    }
}

@Composable
internal fun TurnTile(latG: Double, speedMps: Double, units: UnitSystem, modifier: Modifier) {
    val p = LocalPalette.current
    val rate = Turning.rateDegS(latG, speedMps)
    val radius = Turning.radiusM(latG, speedMps)
    val direction = when {
        rate == null -> null
        radius == null -> "STRAIGHT"
        rate > 0 -> "TURNING RIGHT"
        else -> "TURNING LEFT"
    }
    Tile(modifier, label = "STEERING", labelRight = direction, labelRightColor = if (radius == null) p.label else p.amber) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.u)) {
            TurnGauge(rate?.toFloat(), Modifier.fillMaxSize())
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Label("TURN RATE", size = 15f)
                VSpace(4f)
                Row(verticalAlignment = Alignment.Bottom) {
                    Numeric(rate?.let { abs(it).roundToInt().toString() } ?: "—", 58f)
                    HSpace(5f)
                    DText("°/S", 20f, Modifier.padding(bottom = 7.u), p.label, FontWeight.SemiBold)
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Label("CORNER RADIUS", size = 15f)
                VSpace(4f)
                Row(verticalAlignment = Alignment.Bottom) {
                    Numeric(radius?.let { Fmt.shortDistance(it, units) } ?: "—", 58f)
                    HSpace(5f)
                    DText(Fmt.shortDistanceUnit(units), 20f, Modifier.padding(bottom = 7.u), p.label, FontWeight.SemiBold)
                }
            }
        }
    }
}
