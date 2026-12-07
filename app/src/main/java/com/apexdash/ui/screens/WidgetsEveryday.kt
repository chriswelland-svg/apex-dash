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
import androidx.compose.ui.graphics.PathEffect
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
import com.apexdash.core.weather.OutsideAir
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
import kotlin.math.tan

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
        0 -> MiniStat("TRIP", Fmt.distance(trip.distanceM, units), Fmt.distanceUnit(units), m, fitAs = "188.8", top = true)
        1 -> MiniStat("DRIVE TIME", Fmt.duration(trip.durationMs), null, m, fitAs = "0:00:00", top = true)
        2 -> MiniStat("AVERAGE", Fmt.speed(trip.avgMovingMps, units).toString(), Fmt.speedUnit(units), m, fitAs = "188", top = true)
        else -> MiniStat("TOP SPEED", Fmt.speed(trip.maxSpeedMps, units).toString(), Fmt.speedUnit(units), m, fitAs = "188", top = true)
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
    } ?: "WAITING FOR GPS"
    val d = LocalDims.current
    BoxWithConstraints(modifier) {
        // "APPROX." only where the title row has room for it next to GRADIENT.
        val roomy = maxWidth.value / d.scale >= 230f
        Tile(Modifier.fillMaxSize(), label = "GRADIENT", labelRight = if (roomy) "APPROX." else null, labelRightColor = p.label) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wU = maxWidth.value / d.scale
                val hU = maxHeight.value / d.scale
                val subSize0 = (hU * 0.14f).coerceIn(13f, 19f)
                // The road drawing only where it still leaves the climb line room to read in full.
                val iconW = min(hU * 1.1f, wU * 0.34f)
                val showRoad = wU - iconW - 14f >= CLIMB_SAMPLE.length * subSize0 * CLIMB_EM
                val textW = if (showRoad) wU - iconW - 14f else wU
                val subSize = min(subSize0, textW / (CLIMB_SAMPLE.length * CLIMB_EM)).coerceAtLeast(12f)
                val size = fitNumber("+88", "%", textW, hU - subSize - 10f)
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    if (showRoad) {
                        Slope(grade, color, Modifier.width(iconW.u).fillMaxHeight(0.7f))
                        HSpace(14f)
                    }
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
}

/** The longest usual climb line, for sizing. */
private const val CLIMB_SAMPLE = "DOWN 100 FT/MIN"

/** Rough width of one character of the climb line, in ems. */
private const val CLIMB_EM = 0.5f

/**
 * The road seen side-on: it tilts about its middle to follow [gradePct] (four times steeper than
 * life, so a few percent shows), over a dashed level line, with the ground shaded under it and the
 * car as a dot in the middle.
 */
@Composable
private fun Slope(gradePct: Double?, color: Color, modifier: Modifier) {
    val p = LocalPalette.current
    val roadDp = 5.u
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cy = h * 0.5f
        val road = roadDp.toPx()
        val angle = atan((gradePct ?: 0.0) / 100.0 * 4.0)
        // Half the rise across the drawing, kept inside it.
        val half = (tan(angle) * w / 2).toFloat().coerceIn(-(cy - road), cy - road)
        val left = Offset(0f, cy + half)
        val right = Offset(w, cy - half)
        val ground = Path().apply {
            moveTo(left.x, left.y)
            lineTo(right.x, right.y)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(ground, color.copy(alpha = 0.16f))
        drawLine(p.label.copy(alpha = 0.5f), Offset(0f, cy), Offset(w, cy), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        drawLine(color, left, right, road, StrokeCap.Round)
        drawCircle(p.tile, road * 1.9f, Offset(w / 2, cy))
        drawCircle(color, road * 1.3f, Offset(w / 2, cy))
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
    // Saved drives, plus this one while it's being recorded.
    val counted = drives + if (live > 0) 1 else 0
    val sub = if (counted == 0) "NO DRIVES YET" else "$counted ${if (counted == 1) "DRIVE" else "DRIVES"}"
    ValueTile("ODOMETER", shown.toString(), Fmt.distanceUnit(ctx.units), modifier, fitAs = "888888", sub = sub)
}

/**
 * The outside air temperature where you are, from the weather service (so it needs the head unit
 * online). Blue with ICE RISK at 3 °C (37 °F) and below, like a car's own gauge; faded, with the
 * time it's from, once it's over an hour old.
 */
@Composable
internal fun OutsideTempWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val (now, _) = wallClock(s)
    val reading = ctx.outside.reading
    val fit = "−88"
    if (reading == null) {
        val why = when {
            s.demo -> "NOT IN DEMO"
            s.gps.status != GpsStatus.FIX -> "WAITING FOR GPS"
            ctx.outside.offline -> "NO INTERNET"
            else -> "CHECKING"
        }
        ValueTile("OUTSIDE", "—", Fmt.temperatureUnit(ctx.units), modifier, valueColor = p.faint, fitAs = fit, sub = why)
        return
    }
    val icy = OutsideAir.icy(reading.celsius)
    val stale = now - reading.fetchedUtcMs > OutsideAir.STALE_MS
    val sub = when {
        stale -> "FROM ${timeOfDay(reading.fetchedUtcMs, is24h())}"
        icy -> "ICE RISK"
        else -> "LOCAL WEATHER"
    }
    ValueTile(
        "OUTSIDE", Fmt.temperature(reading.celsius, ctx.units), Fmt.temperatureUnit(ctx.units), modifier,
        valueColor = when {
            stale -> p.textDim
            icy -> p.blue
            else -> p.text
        },
        fitAs = fit, sub = sub,
    )
}
