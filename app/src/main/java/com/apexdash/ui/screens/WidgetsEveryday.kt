package com.apexdash.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.apexdash.core.Fmt
import com.apexdash.core.M_PER_MILE
import com.apexdash.core.M_TO_FT
import com.apexdash.core.UnitSystem
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.GpsStatus
import com.apexdash.core.sun.Sun
import com.apexdash.core.trip.TripInfo
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.u
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Wall-clock time: satellite time while there's a fix (so it's right even if the head unit's
 * clock has drifted), the head unit's own clock, ticking every second, when there isn't.
 */
@Composable
private fun wallClock(s: DashState): Pair<Long, Boolean> {
    val gps = s.gps.status == GpsStatus.FIX && s.utcMs > 0
    val ticker by produceState(System.currentTimeMillis(), gps) {
        while (!gps) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    return (if (gps) s.utcMs else ticker) to gps
}

@Composable
private fun is24h(): Boolean = DateFormat.is24HourFormat(LocalContext.current)

/** "4:38 PM" or "16:38", as the head unit is set. */
private fun timeOfDay(utcMs: Long, h24: Boolean): String =
    SimpleDateFormat(if (h24) "HH:mm" else "h:mm a", Locale.US).format(Date(utcMs))

/** The time, big, with the date underneath. */
@Composable
internal fun ClockWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val (now, gps) = wallClock(ctx.state)
    val h24 = is24h()
    val date = Date(now)
    val time = SimpleDateFormat(if (h24) "HH:mm" else "h:mm", Locale.US).format(date)
    val amPm = if (h24) null else SimpleDateFormat("a", Locale.US).format(date)
    ValueTile(
        "TIME", time, amPm, modifier, labelRight = if (gps) "GPS" else null, labelRightColor = p.textDim,
        fitAs = "88:88", sub = SimpleDateFormat("EEE MMM d", Locale.US).format(date).uppercase(Locale.US),
    )
}

/**
 * Time until the sun sets (or rises), worked out from where you are, so you know when the dash
 * will dim and the headlights go on. Turns amber in the last half hour before sunset.
 */
@Composable
internal fun SunsetWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val (now, _) = wallClock(s)
    val lat = s.lat
    val lon = s.lon
    val h24 = is24h()
    // Worked out once a minute (and when you've moved a few km), not every frame.
    val event = remember(now / 60_000, lat?.let { (it * 20).roundToInt() }, lon?.let { (it * 20).roundToInt() }) {
        if (lat != null && lon != null) Sun.nextEvent(now, lat, lon) else null
    }
    when {
        lat == null || lon == null -> ValueTile("SUNSET", "—", null, modifier, sub = "WAITING FOR GPS", fitAs = "8:88")
        event == null -> ValueTile("SUNSET", "—", null, modifier, sub = "NO SUNSET TODAY", fitAs = "8:88")
        else -> {
            val left = (event.utcMs - now).coerceAtLeast(0)
            val mins = (left + 59_999) / 60_000
            val (value, unit) = if (mins >= 60) "%d:%02d".format(Locale.US, mins / 60, mins % 60) to "HRS" else mins.toString() to "MIN"
            ValueTile(
                if (event.sunset) "SUNSET IN" else "SUNRISE IN", value, unit, modifier,
                valueColor = if (event.sunset && mins <= 30) p.amber else p.text,
                fitAs = "88:88", sub = "AT ${timeOfDay(event.utcMs, h24)}",
            )
        }
    }
}

/** Trip, drive time, average and top speed together: two by two, or in a row when it's wide. */
@Composable
internal fun TripComputerWidget(ctx: WidgetContext, modifier: Modifier) {
    val trip = ctx.state.trip
    val units = ctx.units
    Tile(modifier, label = "TRIP COMPUTER") {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            if (wU > hU * 3f) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.u)) {
                    for (i in 0..3) TripCell(i, trip, units, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.u)) {
                    for (row in 0..1) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.u)) {
                            for (i in row * 2..row * 2 + 1) TripCell(i, trip, units, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripCell(i: Int, trip: TripInfo, units: UnitSystem, m: Modifier) {
    when (i) {
        0 -> MiniStat("TRIP", Fmt.distance(trip.distanceM, units), Fmt.distanceUnit(units), m, fitAs = "188.8")
        1 -> MiniStat("DRIVE TIME", Fmt.duration(trip.durationMs), null, m, fitAs = "0:00:00")
        2 -> MiniStat("AVERAGE", Fmt.speed(trip.avgMovingMps, units).toString(), Fmt.speedUnit(units), m, fitAs = "188")
        else -> MiniStat("TOP SPEED", Fmt.speed(trip.maxSpeedMps, units).toString(), Fmt.speedUnit(units), m, fitAs = "188")
    }
}

/**
 * Road gradient (big) and climb rate, from smoothed GPS altitude, with a slope that tilts to
 * match (exaggerated so a few percent shows). Approximate: GPS altitude is the noisiest thing it measures.
 */
@Composable
internal fun ClimbWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val grade = s.gradePct
    val climb = s.climbMps
    val color = when {
        grade == null -> p.faint
        grade >= 4 -> p.amber
        grade <= -4 -> p.blue
        else -> p.text
    }
    val gradeText = grade?.let {
        val g = it.roundToInt()
        when {
            g > 0 -> "+$g"
            g < 0 -> "−${-g}"
            else -> "0"
        }
    } ?: "—"
    val climbText = climb?.let {
        val perMin = if (ctx.units == UnitSystem.IMPERIAL) it * 60 * M_TO_FT else it * 60
        val rounded = (abs(perMin) / 10).roundToInt() * 10
        val unit = if (ctx.units == UnitSystem.IMPERIAL) "FT/MIN" else "M/MIN"
        when {
            rounded == 0 -> "LEVEL"
            perMin > 0 -> "UP $rounded $unit"
            else -> "DOWN $rounded $unit"
        }
    } ?: "NEEDS A STEADY RUN"
    Tile(modifier, label = "GRADIENT", labelRight = "APPROX.", labelRightColor = p.label) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val iconW = min(hU * 1.1f, wU * 0.34f)
            val subSize = (hU * 0.14f).coerceIn(13f, 19f)
            val size = fitNumber("+88", "%", wU - iconW - 14f, hU - subSize - 10f)
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Slope(grade, color, Modifier.width(iconW.u).fillMaxHeight(0.6f))
                HSpace(14f)
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Numeric(gradeText, size, color = color)
                        if (grade != null) {
                            HSpace(max(3f, size * 0.04f))
                            DText("%", max(13f, size * 0.3f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold)
                        }
                    }
                    VSpace(6f)
                    DText(climbText, subSize, color = p.textDim, weight = FontWeight.SemiBold, tracking = 0.04f)
                }
            }
        }
    }
}

/** A hillside whose slope follows [gradePct] (three times steeper than life, up to 35 degrees). */
@Composable
private fun Slope(gradePct: Double?, color: Color, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val angle = atan((gradePct ?: 0.0) / 100.0 * 3.0).coerceIn(-0.61, 0.61)
        val rise = (kotlin.math.tan(angle) * w).toFloat().coerceIn(-h, h)
        val baseY = if (rise >= 0) h else h + rise
        val left = Offset(0f, baseY)
        val right = Offset(w, baseY - rise)
        val ground = Path().apply {
            moveTo(left.x, left.y)
            lineTo(right.x, right.y)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(ground, color.copy(alpha = 0.22f))
        drawLine(color, left, right, h * 0.07f, StrokeCap.Round)
        drawLine(p.tileBorder, Offset(0f, h), Offset(w, h), 2f)
    }
}

/**
 * GPS health: signal bars from the fix's accuracy, the satellites in use, and the accuracy and
 * update rate (or what's wrong, when there's no fix).
 */
@Composable
internal fun GpsSignalWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val gps = s.gps
    val fix = gps.status == GpsStatus.FIX
    val acc = gps.accuracyM
    val bars = when {
        !fix -> 0
        acc == null -> 2
        acc <= 3 -> 4
        acc <= 6 -> 3
        acc <= 12 -> 2
        else -> 1
    }
    val barColor = when (bars) {
        4, 3 -> p.green
        2 -> p.amber
        else -> p.red
    }
    val status = when (gps.status) {
        GpsStatus.FIX -> buildString {
            if (acc != null) {
                append("±")
                append(if (ctx.units == UnitSystem.IMPERIAL) (acc * M_TO_FT).roundToInt() else acc.roundToInt())
                append(if (ctx.units == UnitSystem.IMPERIAL) " FT · " else " M · ")
            }
            append(if (gps.hz >= 1.5) gps.hz.roundToInt() else 1)
            append(" HZ")
        }
        GpsStatus.SEARCHING -> "SEARCHING"
        GpsStatus.DISABLED -> "GPS IS OFF"
        GpsStatus.NO_PERMISSION -> "NO PERMISSION"
    }
    Tile(modifier, label = "GPS", labelRight = if (s.demo) "DEMO" else gps.source, labelRightColor = if (s.demo) p.blue else p.textDim) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val iconW = min(hU * 0.9f, wU * 0.3f)
            val subSize = (hU * 0.14f).coerceIn(13f, 19f)
            val size = fitNumber("88", "SATS", wU - iconW - 14f, hU - subSize - 10f)
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                SignalBars(bars, barColor, Modifier.width(iconW.u).fillMaxHeight(0.62f))
                HSpace(14f)
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Numeric(gps.satellites?.takeIf { fix }?.toString() ?: "—", size, color = if (fix) p.text else p.faint)
                        HSpace(max(4f, size * 0.05f))
                        DText("SATS", max(13f, size * 0.24f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold, tracking = 0.08f)
                    }
                    VSpace(6f)
                    DText(status, subSize, color = if (fix) p.textDim else p.amber, weight = FontWeight.SemiBold, tracking = 0.04f)
                }
            }
        }
    }
}

/** Four rising bars, like a phone's signal, [lit] of them in [color]. */
@Composable
private fun SignalBars(lit: Int, color: Color, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier) {
        val gap = size.width * 0.1f
        val w = (size.width - gap * 3) / 4f
        for (i in 0 until 4) {
            val h = size.height * (0.3f + 0.7f * (i + 1) / 4f)
            drawRect(if (i < lit) color else p.ledOff, Offset(i * (w + gap), size.height - h), Size(w, h))
        }
    }
}

/** Everything you've driven with Apex: saved drives plus the one in progress, in whole miles (or km). */
@Composable
internal fun OdometerWidget(ctx: WidgetContext, modifier: Modifier) {
    val s = ctx.state
    val live = if (s.recording && !s.demo) s.trip.distanceM else 0.0
    val total = ctx.odometer.distanceM + live
    val shown = floor(if (ctx.units == UnitSystem.IMPERIAL) total / M_PER_MILE else total / 1000.0).toLong()
    val drives = ctx.odometer.drives
    val sub = when {
        drives == 0 && live == 0.0 -> "NO SAVED DRIVES YET"
        live > 0 -> "$drives SAVED + THIS DRIVE"
        else -> "$drives ${if (drives == 1) "DRIVE" else "DRIVES"}"
    }
    ValueTile("ODOMETER", shown.toString(), Fmt.distanceUnit(ctx.units), modifier, fitAs = "888888", sub = sub)
}
