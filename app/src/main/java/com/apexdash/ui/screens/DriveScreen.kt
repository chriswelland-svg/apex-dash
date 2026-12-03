package com.apexdash.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.GpsStatus
import com.apexdash.core.model.GSource
import com.apexdash.data.LedMode
import com.apexdash.service.NowPlaying
import com.apexdash.ui.components.ButtonStyle
import com.apexdash.ui.components.CompassTape
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.DashButton
import com.apexdash.ui.components.GCircle
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.StatTile
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.components.loadFraction
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** What the Drive screen's music tile shows, and what its buttons do. */
class MusicUi(
    val now: NowPlaying?,
    /** Notification access granted, so Apex can see what's playing (the buttons work either way). */
    val access: Boolean,
    val onPrevious: () -> Unit,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
)

@Composable
fun DriveScreen(
    state: DashState,
    units: UnitSystem,
    ledMode: LedMode,
    ledMaxSpeedMps: Double,
    gHold: Boolean,
    onRequestPermission: () -> Unit,
    music: MusicUi? = null,
) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        val level = when (ledMode) {
            LedMode.G_LOAD -> state.g.loadFraction(1.0)
            LedMode.SPEED -> (state.speedMps / ledMaxSpeedMps).toFloat()
            LedMode.OFF -> 0f
        }
        LedBar(level, Modifier.fillMaxWidth().height(18.u))
        VSpace(10f)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
            GForceTile(state, gHold, Modifier.weight(1.15f).fillMaxHeight())
            SpeedTile(state, units, onRequestPermission, Modifier.weight(1.6f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                if (music != null) {
                    // Altitude moves up into the heading panel's header to make room for the music.
                    HeadingTile(state, Modifier.weight(1f).fillMaxWidth(), altitude = state.altitudeM?.let { "ALT ${Fmt.altitude(it, units)} ${Fmt.altitudeUnit(units)}" } ?: "ALT —")
                    MusicTile(music, Modifier.weight(1f).fillMaxWidth())
                } else {
                    HeadingTile(state, Modifier.weight(1.2f).fillMaxWidth())
                    Tile(Modifier.weight(0.8f).fillMaxWidth(), label = "ALTITUDE") {
                        Spacer(Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Numeric(state.altitudeM?.let { Fmt.altitude(it, units).toString() } ?: "—", 66f)
                            HSpace(8f)
                            DText(Fmt.altitudeUnit(units), 22f, Modifier.padding(bottom = 6.u), p.label, FontWeight.SemiBold, tracking = 0.1f)
                        }
                        Spacer(Modifier.weight(0.4f))
                    }
                }
            }
        }
        VSpace(10f)
        val trip = state.trip
        Row(Modifier.height(116.u).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
            StatTile("TRIP", Fmt.distance(trip.distanceM, units), Fmt.distanceUnit(units), Modifier.weight(1f).fillMaxHeight())
            StatTile("DRIVE TIME", Fmt.duration(trip.durationMs), null, Modifier.weight(1.15f).fillMaxHeight())
            StatTile("AVG", Fmt.speed(trip.avgMovingMps, units).toString(), Fmt.speedUnit(units), Modifier.weight(1f).fillMaxHeight())
            StatTile("MAX", Fmt.speed(trip.maxSpeedMps, units).toString(), Fmt.speedUnit(units), Modifier.weight(1f).fillMaxHeight())
            StatTile("PEAK G", Fmt.g(state.peak.combined), null, Modifier.weight(0.9f).fillMaxHeight(), valueColor = p.accent)
        }
    }
}

@Composable
private fun GForceTile(state: DashState, hold: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val gi = state.gInfo
    val sweep = LocalIgnition.current.level * 1.5
    val lat = if (hold) gi.holdLat else gi.lat
    val lon = if (hold) gi.holdLon else gi.lon
    Tile(modifier, label = "G-FORCE", labelRight = if (state.gSource == GSource.IMU) "SENSOR" else "GPS") {
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.u), contentAlignment = Alignment.Center) {
            GCircle(state.g, state.gTrail, gi, Modifier.fillMaxHeight(), smoothMs = if (state.gSource == GSource.IMU) 90 else 700)
        }
        Row(Modifier.fillMaxWidth()) {
            val side = when {
                lat > 0.05 -> "RIGHT"
                lat < -0.05 -> "LEFT"
                else -> "LATERAL"
            }
            GReadout(max(abs(lat), sweep), side, if (side == "LATERAL") p.label else p.amber, p.text, Alignment.Start, Modifier.weight(1f))
            val (word, color) = when {
                lon < -0.05 -> "BRAKING" to p.red
                lon > 0.05 -> "ACCEL" to p.green
                else -> "FORE / AFT" to p.label
            }
            GReadout(max(abs(lon), sweep), word, color, if (color == p.label) p.text else color, Alignment.End, Modifier.weight(1f))
        }
    }
}

/** A G number with the direction spelled out underneath ("0.84" / "LEFT"). */
@Composable
private fun GReadout(value: Double, word: String, wordColor: Color, valueColor: Color, align: Alignment.Horizontal, modifier: Modifier) {
    Column(modifier, horizontalAlignment = align) {
        Numeric(Fmt.g(value), 64f, color = valueColor)
        VSpace(6f)
        Label(word, color = wordColor, size = 17f)
    }
}

@Composable
private fun SpeedTile(state: DashState, units: UnitSystem, onRequestPermission: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val status = state.gps.status
    val noFix = status != GpsStatus.FIX && !state.demo
    Tile(modifier, label = "SPEED", labelRight = if (state.demo) "DEMO DRIVE" else null, labelRightColor = p.blue) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // With a 1 Hz GPS the digits count through each second instead of jumping.
                val target = Fmt.speed(state.speedMps, units)
                val slow = state.gps.hz in 0.1..3.0
                val shown by animateFloatAsState(target.toFloat(), tween(if (slow) 900 else 120, easing = LinearEasing), label = "speed")
                // Start-up sweep: the digits run up to the top of the scale and back.
                val ign = LocalIgnition.current.level
                if (ign > 0f) {
                    Numeric(max(shown, ign * if (units == UnitSystem.IMPERIAL) 160f else 260f).roundToInt().toString(), 300f, color = p.text)
                } else {
                    Numeric(if (noFix && status != GpsStatus.SEARCHING) "—" else shown.roundToInt().toString(), 300f, color = if (noFix) p.faint else p.text)
                }
                VSpace(10f)
                DText(Fmt.speedUnit(units), 28f, color = p.label, weight = FontWeight.SemiBold, tracking = 0.4f)
            }
        }
        when (status) {
            GpsStatus.NO_PERMISSION -> if (!state.demo) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DText("Location access is off", 22f, Modifier.weight(1f), p.textDim, FontWeight.Medium)
                DashButton("ALLOW GPS", onRequestPermission, style = ButtonStyle.PRIMARY, height = 54f)
            }
            GpsStatus.DISABLED -> if (!state.demo) DText("GPS is switched off in Android settings", 22f, Modifier.fillMaxWidth(), p.textDim, FontWeight.Medium, align = TextAlign.Center)
            GpsStatus.SEARCHING -> if (!state.demo) DText("Searching for satellites…", 22f, Modifier.fillMaxWidth(), p.amber, FontWeight.Medium, align = TextAlign.Center)
            GpsStatus.FIX -> Unit
        }
    }
}

@Composable
internal fun HeadingTile(state: DashState, modifier: Modifier, altitude: String? = null) {
    val p = LocalPalette.current
    val h = state.headingDeg
    Tile(modifier, label = "HEADING", labelRight = altitude) {
        VSpace(6f)
        Row(verticalAlignment = Alignment.Bottom) {
            Numeric(h?.let { "%03d°".format(Fmt.heading(it)) } ?: "—", 72f)
            HSpace(12f)
            DText(h?.let { Fmt.cardinal(it) } ?: "", 40f, Modifier.padding(bottom = 4.u), p.accent, FontWeight.Bold)
        }
        VSpace(6f)
        CompassTape(h, Modifier.fillMaxWidth().weight(1f))
    }
}

/** What's playing, with big previous / play-pause / next buttons styled in the skin. */
@Composable
internal fun MusicTile(m: MusicUi, modifier: Modifier) {
    val p = LocalPalette.current
    val now = m.now
    Tile(modifier, label = "NOW PLAYING", labelRight = now?.app?.uppercase()) {
        VSpace(8f)
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Artwork(now?.art, Modifier.height(92.u).aspectRatio(1f))
            HSpace(12f)
            Column(Modifier.weight(1f)) {
                when {
                    now != null -> {
                        DText(now.title, 23f, color = p.text, maxLines = 2)
                        if (!now.artist.isNullOrBlank()) {
                            VSpace(4f)
                            DText(now.artist, 19f, color = p.textDim, weight = FontWeight.SemiBold)
                        }
                    }
                    !m.access -> DText("Allow music access in Setup to see the song here.", 18f, color = p.textDim, weight = FontWeight.Medium, maxLines = 3)
                    else -> DText("Nothing playing", 22f, color = p.textDim, weight = FontWeight.Medium)
                }
            }
        }
        VSpace(10f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.u)) {
            MediaButton(MediaIcon.PREVIOUS, m.onPrevious, Modifier.weight(1f))
            MediaButton(if (now?.playing == true) MediaIcon.PAUSE else MediaIcon.PLAY, m.onPlayPause, Modifier.weight(1.3f), primary = true)
            MediaButton(MediaIcon.NEXT, m.onNext, Modifier.weight(1f))
        }
    }
}

private enum class MediaIcon { PREVIOUS, PLAY, PAUSE, NEXT }

@Composable
private fun MediaButton(icon: MediaIcon, onClick: () -> Unit, modifier: Modifier, primary: Boolean = false) {
    val p = LocalPalette.current
    val shape = controlShape()
    val fg = if (primary) p.onAccent else p.text
    Box(
        modifier
            .height(56.u)
            .clip(shape)
            .background(if (primary) p.accent else p.tileHi)
            .border(1.u, if (primary) p.accent else p.tileBorder, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.width(30.u).height(24.u)) {
            val w = size.width
            val h = size.height
            fun tri(x0: Float, x1: Float) = Path().apply { moveTo(x0, 0f); lineTo(x1, h / 2f); lineTo(x0, h); close() }
            val bar = w * 0.14f
            when (icon) {
                MediaIcon.PLAY -> drawPath(tri(w * 0.22f, w * 0.86f), fg)
                MediaIcon.PAUSE -> {
                    drawRect(fg, Offset(w * 0.24f, 0f), Size(bar * 1.4f, h))
                    drawRect(fg, Offset(w * 0.76f - bar * 1.4f, 0f), Size(bar * 1.4f, h))
                }
                MediaIcon.NEXT -> {
                    drawPath(tri(w * 0.12f, w * 0.72f), fg)
                    drawRect(fg, Offset(w * 0.74f, 0f), Size(bar, h))
                }
                MediaIcon.PREVIOUS -> {
                    drawRect(fg, Offset(w * 0.26f - bar, 0f), Size(bar, h))
                    drawPath(Path().apply { moveTo(w * 0.88f, 0f); lineTo(w * 0.28f, h / 2f); lineTo(w * 0.88f, h); close() }, fg)
                }
            }
        }
    }
}

/** Album art, or a music note when the player doesn't share any. */
@Composable
private fun Artwork(art: ImageBitmap?, modifier: Modifier) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(4.u)
    if (art != null) {
        Image(art, contentDescription = null, modifier = modifier.clip(shape), contentScale = ContentScale.Crop)
        return
    }
    Box(modifier.clip(shape).background(p.tileHi).border(1.u, p.tileBorder, shape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize(0.46f)) {
            val w = size.width
            val h = size.height
            val r = w * 0.2f
            drawCircle(p.label, r, Offset(w * 0.28f, h - r))
            drawCircle(p.label, r, Offset(w * 0.78f, h * 0.86f - r))
            drawRect(p.label, Offset(w * 0.28f + r * 0.7f, h * 0.12f), Size(w * 0.08f, h * 0.76f))
            drawRect(p.label, Offset(w * 0.78f + r * 0.7f, 0f), Size(w * 0.08f, h * 0.74f))
            drawPath(Path().apply {
                moveTo(w * 0.28f + r * 0.7f, h * 0.12f)
                lineTo(w * 0.86f + r * 0.7f, 0f)
                lineTo(w * 0.86f + r * 0.7f, h * 0.14f)
                lineTo(w * 0.28f + r * 0.7f, h * 0.26f)
                close()
            }, p.label)
        }
    }
}
