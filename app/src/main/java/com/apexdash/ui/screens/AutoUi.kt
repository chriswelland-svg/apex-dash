package com.apexdash.ui.screens

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.model.GSource
import com.apexdash.data.AutoApps
import com.apexdash.data.InstalledApp
import com.apexdash.ui.components.ButtonStyle
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.DashButton
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.components.panel
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlin.math.abs

/** The one button: opens Android Auto from any page. */
@Composable
fun AutoButton(onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = controlShape()
    Row(
        Modifier.fillMaxWidth().height(62.u).clip(shape).background(p.tileHi).border(1.u, p.accent, shape).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        // A map's arrow for where you are.
        Canvas(Modifier.size(22.u)) {
            val w = size.width
            val h = size.height
            drawPath(Path().apply { moveTo(w * 0.5f, 0f); lineTo(w * 0.94f, h); lineTo(w * 0.5f, h * 0.76f); lineTo(w * 0.06f, h); close() }, p.accent)
        }
        HSpace(9f)
        DText("AUTO", 22f, color = p.text, weight = FontWeight.Bold, tracking = 0.08f)
    }
}

/** Which of the head unit's apps is its Android Auto? Asked once; the likely ones come first. */
@Composable
fun AutoAppPicker(apps: List<InstalledApp>, current: String?, onPick: (InstalledApp) -> Unit, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Tile(
            Modifier.width(900.u).height(600.u).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            padH = 26f, padV = 22f,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    DText("Which app is your Android Auto?", 34f, color = p.text)
                    VSpace(6f)
                    DText("The one you normally use on this head unit. AUTO opens it from now on.", 20f, color = p.textDim, weight = FontWeight.Medium)
                }
                DashButton("CLOSE", onDismiss, style = ButtonStyle.GHOST, height = 54f)
            }
            VSpace(18f)
            LazyVerticalGrid(
                GridCells.Fixed(2), Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.u), verticalArrangement = Arrangement.spacedBy(10.u),
            ) {
                items(apps, key = { it.component }) { app ->
                    val shape = controlShape()
                    val likely = AutoApps.isLikely(app)
                    Row(
                        Modifier.fillMaxWidth().height(72.u).clip(shape).background(p.tileHi)
                            .border(if (likely) 2.u else 1.u, if (likely) p.accent else p.tileBorder, shape)
                            .clickable { onPick(app) }.padding(horizontal = 18.u),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DText(app.name, 25f, Modifier.weight(1f), p.text, FontWeight.SemiBold)
                        if (app.component == current) Label("IN USE", color = p.accent, size = 15f) else if (likely) Label("LIKELY", color = p.accent, size = 15f)
                    }
                }
            }
        }
    }
}

/** Says what the strip is before Android asks about it. */
@Composable
fun StripOffer(onAllow: () -> Unit, onSkip: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Tile(Modifier.width(720.u), padH = 28f, padV = 26f) {
            DText("Keep your G and speed on top?", 36f, color = p.text)
            VSpace(12f)
            DText(
                "A small Apex strip can float over Android Auto. Tap it to come back here, or drag it anywhere. Android asks you to allow it: switch on Apex, then press Back.",
                22f, color = p.textDim, weight = FontWeight.Medium, maxLines = 4,
            )
            VSpace(26f)
            Row(horizontalArrangement = Arrangement.spacedBy(12.u)) {
                DashButton("NO STRIP", onSkip, Modifier.weight(1f))
                DashButton("ALLOW", onAllow, Modifier.weight(1.4f), ButtonStyle.PRIMARY)
            }
        }
    }
}

/** How wide the strip's cross is, for telling a tap on it from a tap on the rest. */
const val STRIP_CLOSE = 62f

/**
 * Apex while another app has the screen: the G ball, how much G and which way, and your speed. Only drawn here;
 * its window handles touches. Everything has a fixed width, so it doesn't twitch as the numbers change.
 */
@Composable
fun ApexStrip(state: DashState, units: UnitSystem, hold: Boolean) {
    val p = LocalPalette.current
    val gi = state.gInfo
    val lat = if (hold) gi.holdLat else gi.lat
    val lon = if (hold) gi.holdLon else gi.lon
    val (word, color) = when {
        maxOf(abs(lat), abs(lon)) < 0.05 -> "G" to p.label
        abs(lat) >= abs(lon) -> (if (lat > 0) "RIGHT" else "LEFT") to p.amber
        lon < 0 -> "BRAKING" to p.red
        else -> "ACCEL" to p.green
    }
    Row(Modifier.height(88.u).panel(borderColor = p.accent).padding(start = 14.u), verticalAlignment = Alignment.CenterVertically) {
        MiniBall(state, Modifier.size(66.u))
        HSpace(16f)
        Column(Modifier.width(104.u)) {
            Numeric(Fmt.g(if (hold) gi.holdTotal else gi.total), 44f, color = p.text)
            VSpace(3f)
            Label(word, color = color, size = 15f)
        }
        Box(Modifier.width(1.u).height(54.u).background(p.tileBorder))
        HSpace(16f)
        Column(Modifier.width(92.u)) {
            Numeric(Fmt.speed(state.speedMps, units).toString(), 44f, color = p.text)
            VSpace(3f)
            Label(Fmt.speedUnit(units), size = 15f)
        }
        Box(Modifier.width(STRIP_CLOSE.u).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(18.u)) {
                val w = size.width
                drawLine(p.label, Offset(0f, 0f), Offset(w, w), w * 0.14f, StrokeCap.Round)
                drawLine(p.label, Offset(0f, w), Offset(w, 0f), w * 0.14f, StrokeCap.Round)
            }
        }
    }
}

/** The G ball at its simplest: rings at half a G and one G, and the dot where you're being pushed. */
@Composable
private fun MiniBall(state: DashState, modifier: Modifier) {
    val p = LocalPalette.current
    val ms = if (state.gSource == GSource.IMU) 90 else 700
    val x by animateFloatAsState((-state.g.lat).toFloat(), tween(ms, easing = LinearOutSlowInEasing), label = "stripX")
    val y by animateFloatAsState(state.g.lon.toFloat(), tween(ms, easing = LinearOutSlowInEasing), label = "stripY")
    Canvas(modifier) {
        val r = size.minDimension / 2f
        val k = r * 0.92f
        val line = Stroke(r * 0.06f)
        drawCircle(p.tileHi, r)
        drawCircle(p.faint, k / 2f, style = line)
        drawCircle(p.label, k, style = line)
        val push = Offset(x, y)
        val far = push.getDistance()
        // Past one G it rides the rim.
        drawCircle(p.accent, r * 0.2f, center + (if (far > 1f) push / far else push) * k)
    }
}
