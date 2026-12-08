package com.apexdash.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.apexdash.core.Fmt
import com.apexdash.core.MPS_TO_KMH
import com.apexdash.core.MPS_TO_MPH
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.GpsStatus
import com.apexdash.ui.components.CompassCard
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.LedArc
import com.apexdash.ui.components.NeedleDial
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.dialFit
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlin.math.max
import kotlin.math.roundToInt

/** A speed in the dash's units, unrounded. */
private fun inUnits(mps: Double, units: UnitSystem): Float =
    (mps.coerceAtLeast(0.0) * if (units == UnitSystem.IMPERIAL) MPS_TO_MPH else MPS_TO_KMH).toFloat()

private fun speedIn(s: DashState, units: UnitSystem): Float = inUnits(s.speedMps, units)

/** Top of the speed dials: 160 mph or 280 km/h. */
private fun speedTop(units: UnitSystem): Float = if (units == UnitSystem.IMPERIAL) 160f else 280f

/** True while there's no speed to show (no fix yet, outside the demo and the start-up sweep). */
@Composable
internal fun noSpeed(s: DashState): Boolean = s.gps.status != GpsStatus.FIX && !s.demo && !LocalIgnition.current.active

/** The digits under a speed dial count smoothly between 1 Hz fixes, like the Drive page's. */
@Composable
internal fun countingSpeed(s: DashState, units: UnitSystem): Int {
    val slow = s.gps.hz in 0.1..3.0
    val shown by animateFloatAsState(speedIn(s, units), tween(if (slow) 900 else 120, easing = LinearEasing), label = "dialDigits")
    val ign = LocalIgnition.current.level
    return max(shown, ign * speedTop(units)).roundToInt()
}

/**
 * A round speedometer: 270 degrees of scale, a needle that eases between fixes and joins the
 * start-up sweep, a pointer at this drive's top speed and the speed in digits under the hub.
 */
@Composable
internal fun AnalogSpeedoWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val units = ctx.units
    val top = speedTop(units)
    val none = noSpeed(s)
    val slow = s.gps.hz in 0.1..3.0
    Tile(modifier, label = "SPEED", labelRight = if (s.demo) "DEMO" else null, labelRightColor = p.blue) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 4.u)) {
            val d = LocalDims.current
            NeedleDial(
                value = if (none) null else speedIn(s, units),
                min = 0f, max = top, minor = 10f, major = if (units == UnitSystem.IMPERIAL) 20f else 40f,
                label = { it.roundToInt().toString() },
                modifier = Modifier.fillMaxSize(),
                sweepDeg = 270f,
                marks = listOf(inUnits(s.trip.maxSpeedMps, units)).filter { it > 1f },
                smoothMs = if (slow) 900 else 150, linear = true,
                below = 0.72f,
            )
            val fit = dialFit(maxWidth.value, maxHeight.value, 270f, 12f * d.scale * 1.6f, 0.72f)
            val size = fitNumber("188", null, fit.r * 0.8f / d.scale, fit.r * 0.36f / d.scale)
            Column(
                Modifier.align(Alignment.TopCenter).offset(y = (fit.c.y + max(fit.r * 0.2f, 14f * d.scale)).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Numeric(if (none) "—" else countingSpeed(s, units).toString(), size, color = if (none) p.faint else p.text)
                VSpace(4f)
                DText(Fmt.speedUnit(units), (size * 0.26f).coerceIn(12f, 24f), color = p.label, weight = FontWeight.SemiBold, tracking = 0.3f)
            }
        }
    }
}

/** A GT-style arc of LEDs that fills with speed around big digits. */
@Composable
internal fun SpeedArcWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val units = ctx.units
    val none = noSpeed(s)
    Tile(modifier, label = "SPEED", labelRight = if (s.demo) "DEMO" else null, labelRightColor = p.blue) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 4.u)) {
            val d = LocalDims.current
            LedArc(if (none) 0f else speedIn(s, units) / speedTop(units), Modifier.fillMaxSize(), sweepDeg = 240f, segments = 30, below = 0.5f)
            val fit = dialFit(maxWidth.value, maxHeight.value, 240f, 0f, 0.5f)
            val size = fitNumber("188", null, fit.r * 1.25f / d.scale, fit.r * 0.62f / d.scale)
            val unitSize = (size * 0.22f).coerceIn(12f, 28f)
            Column(
                Modifier.align(Alignment.TopCenter).offset(y = (fit.c.y - size * d.scale * 0.5f).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Numeric(if (none) "—" else countingSpeed(s, units).toString(), size, color = if (none) p.faint else p.text)
                VSpace(6f)
                DText(Fmt.speedUnit(units), unitSize, color = p.label, weight = FontWeight.SemiBold, tracking = 0.3f)
            }
        }
    }
}

/** A compass card that turns under a fixed pointer, with the heading in degrees in the middle. */
@Composable
internal fun CompassRoseWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val h = ctx.state.headingDeg
    Tile(modifier, label = "HEADING", labelRight = h?.let { Fmt.cardinal(it) }, labelRightColor = p.accent) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 4.u), contentAlignment = Alignment.Center) {
            val d = LocalDims.current
            CompassCard(h, Modifier.fillMaxSize())
            val r = minOf(maxWidth.value, maxHeight.value) / 2f
            val size = fitNumber("888°", null, r * 0.92f / d.scale, r * 0.34f / d.scale)
            Row(verticalAlignment = Alignment.Bottom) {
                Numeric(h?.let { "%03d".format(Fmt.heading(it)) } ?: "—", size, color = if (h == null) p.faint else p.text)
                if (h != null) {
                    HSpace(2f)
                    DText("°", size * 0.5f, Modifier.padding(bottom = (size * 0.35f).u), p.label, FontWeight.SemiBold)
                }
            }
        }
    }
}
