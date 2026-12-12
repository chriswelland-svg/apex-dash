package com.apexdash.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.MPH_TO_MPS
import com.apexdash.core.UnitSystem
import com.apexdash.core.analysis.Records
import com.apexdash.core.engine.DashState
import com.apexdash.core.engine.GpsStatus
import com.apexdash.core.engine.MapModel
import com.apexdash.core.gears.Gearing
import com.apexdash.core.model.GSource
import com.apexdash.core.temp.DeviceTempState
import com.apexdash.core.tyres.TyresState
import com.apexdash.data.LedMode
import com.apexdash.data.PerfBook
import com.apexdash.data.WidgetGrid
import com.apexdash.data.WidgetType
import com.apexdash.ui.components.ButtonStyle
import com.apexdash.ui.components.CompassTape
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.DashButton
import com.apexdash.ui.components.GCircle
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Label
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.dashStyle
import com.apexdash.ui.components.loadFraction
import com.apexdash.ui.theme.Dims
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow

/** Totals over every saved drive (demo drives don't count), for the odometer. */
data class Odometer(val distanceM: Double = 0.0, val drives: Int = 0)

/** What the buttons on widgets do. */
class WidgetActions(
    val refillCup: () -> Unit = {},
    val runLights: () -> Unit = {},
    val setLevel: () -> Unit = {},
    val toggleCoDriverVoice: () -> Unit = {},
    val stepRedline: () -> Unit = {},
    val stepSpeedAlarm: (up: Boolean) -> Unit = {},
    /** Asks for location access again, from SPEED when it's been turned down. */
    val requestGps: () -> Unit = {},
    /** Asks for Bluetooth access, from the tyre widgets. */
    val requestBluetooth: () -> Unit = {},
)

/** Everything a widget can draw from. */
class WidgetContext(
    val state: DashState,
    val units: UnitSystem,
    val hold: Boolean,
    val clock: StateFlow<Long>,
    val ledMode: LedMode,
    val ledMaxSpeedMps: Double,
    /** The live map: this drive's line, the track's timing lines and the car. */
    val map: MapModel = MapModel.EMPTY,
    /** All-time bests from saved drives; null while they're still being worked out. */
    val records: Records? = null,
    /** Drag timer results (the demo's own while the demo drive runs). */
    val perf: PerfBook = PerfBook(),
    val odometer: Odometer = Odometer(),
    /** The head unit's own temperature reading, for TEMPERATURE. */
    val deviceTemp: DeviceTempState = DeviceTempState(),
    /** The tyre sensors, for the TYRES tab's widgets. */
    val tyres: TyresState = TyresState(),
    /** The car's gears, if it has learned them, and where its red line starts, for GEAR LADDER. */
    val gearing: Gearing? = null,
    val redlineRpm: Int = 6_500,
    val coDriverVoice: Boolean = false,
    /** SPEED ALARM's limit. */
    val speedAlarmMps: Double = 80 * MPH_TO_MPS,
    val actions: WidgetActions = WidgetActions(),
    val onResetG: () -> Unit,
)

/** The DRIVE tab's content area on the 1280 x 720 design canvas, and the gap between grid cells. */
const val GRID_W = 1136f
const val GRID_H = 696f
const val GRID_GAP = 10f

/** A widget's size in design units when it's [cols] x [rows] cells (on the standard canvas). */
fun cellsWide(cols: Int): Float = cols * (GRID_W - GRID_GAP * (WidgetGrid.COLS - 1)) / WidgetGrid.COLS + (cols - 1) * GRID_GAP
fun cellsTall(rows: Int): Float = rows * (GRID_H - GRID_GAP * (WidgetGrid.ROWS - 1)) / WidgetGrid.ROWS + (rows - 1) * GRID_GAP

/**
 * One widget, filling [modifier]'s box at whatever size it's been given. Numbers grow and shrink
 * to fill their panel; the richer tiles (pedal meters, steering, G graph) scale as a whole.
 */
@Composable
fun DashWidget(type: WidgetType, ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val gi = s.gInfo
    val units = ctx.units
    val hold = ctx.hold
    when (type) {
        WidgetType.SPEED -> SpeedWidget(ctx, modifier)
        WidgetType.G_BALL -> GBallWidget(ctx, modifier)
        WidgetType.LATERAL_G -> {
            val lat = if (hold) gi.holdLat else gi.lat
            ValueTile("LATERAL", Fmt.g(abs(lat)), "G", modifier, labelRight = side(lat), labelRightColor = p.amber, fitAs = "0.00")
        }
        WidgetType.LONG_G -> {
            val lon = if (hold) gi.holdLon else gi.lon
            val (word, color) = when {
                lon < -0.05 -> "BRAKING" to p.red
                lon > 0.05 -> "ACCEL" to p.green
                else -> null to p.text
            }
            ValueTile("BRAKE / ACCEL", Fmt.g(abs(lon)), "G", modifier, valueColor = color, labelRight = word, labelRightColor = color, fitAs = "0.00")
        }
        WidgetType.TOTAL_G -> {
            val total = if (hold) gi.holdTotal else gi.total
            val share = gi.shareOfMax(total)
            ValueTile(
                "TOTAL", Fmt.g(total), "G", modifier, labelRight = share?.let { "${(it * 100).roundToInt()}% OF MAX" },
                labelRightColor = p.textDim, fitAs = "0.00",
                footer = { ShareBar(share ?: 0.0, Modifier.fillMaxWidth().height(8.u)) },
            )
        }
        WidgetType.MAX_G -> Scaled(330f, 150f, modifier) { MaxTile(gi.peak, ctx.onResetG, Modifier.fillMaxSize()) }
        WidgetType.LAST_CORNER -> {
            val c = gi.lastCorner
            ValueTile(
                "LAST CORNER", c?.let { Fmt.g(it.peakG) } ?: "—", "G", modifier,
                labelRight = c?.let { if (it.right) "RIGHT" else "LEFT" }, labelRightColor = p.amber, fitAs = "0.00",
                sub = c?.let { "MIN ${Fmt.speed(it.minSpeedMps, units)} ${Fmt.speedUnit(units)}" } ?: "AFTER A CORNER",
            )
        }
        WidgetType.LAST_BRAKE -> {
            val b = gi.lastBrake
            ValueTile(
                "LAST BRAKING", b?.let { Fmt.g(it.peakG) } ?: "—", "G", modifier, valueColor = if (b != null) p.red else p.text, fitAs = "0.00",
                sub = b?.let { "${Fmt.speed(it.fromSpeedMps, units)} TO ${Fmt.speed(it.toSpeedMps, units)} ${Fmt.speedUnit(units)}" } ?: "AFTER BRAKING",
            )
        }
        WidgetType.G_GRAPH -> Scaled(420f, 190f, modifier) { GGraph(gi.trace, ctx.clock, Modifier.fillMaxSize()) }
        WidgetType.ACCEL_METER, WidgetType.BRAKE_METER -> {
            val lon = gi.lon
            val shown = if (hold) gi.holdLon else gi.lon
            Scaled(172f, 520f, modifier) {
                if (type == WidgetType.ACCEL_METER) {
                    PedalTile(
                        "ACCEL", live = lon.coerceAtLeast(0.0), shown = shown.coerceAtLeast(0.0), peak = gi.peak.accel,
                        scale = 0.6, color = p.green, ticks = listOf(0f to "0", 1 / 3f to ".2", 2 / 3f to ".4", 1f to ".6"), modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    PedalTile(
                        "BRAKING", live = (-lon).coerceAtLeast(0.0), shown = (-shown).coerceAtLeast(0.0), peak = gi.peak.brake,
                        scale = 1.2, color = p.red, ticks = listOf(0f to "0", 1 / 3f to ".4", 2 / 3f to ".8", 1f to "1.2"), modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        WidgetType.STEERING -> Scaled(440f, 540f, modifier) { TurnTile(gi.lat, s.speedMps, units, Modifier.fillMaxSize()) }
        WidgetType.LATERAL_BAR -> Scaled(238f, 250f, modifier) { LateralBarTile(gi, hold, Modifier.fillMaxSize()) }
        WidgetType.HEADING -> Scaled(290f, 300f, modifier) { HeadingTile(s, Modifier.fillMaxSize()) }
        WidgetType.LAP -> LapWidget(ctx, modifier)
        // Retired: saved pages have it swapped for a trip computer before they're drawn.
        WidgetType.MUSIC, WidgetType.TRIP_COMPUTER -> TripComputerWidget(ctx, modifier)
        WidgetType.TRIP -> ValueTile("TRIP", Fmt.distance(s.trip.distanceM, units), Fmt.distanceUnit(units), modifier, fitAs = "188.8")
        WidgetType.DRIVE_TIME -> ValueTile("DRIVE TIME", Fmt.duration(s.trip.durationMs), null, modifier, fitAs = "0:00:00")
        WidgetType.AVG_SPEED -> ValueTile("AVERAGE", Fmt.speed(s.trip.avgMovingMps, units).toString(), Fmt.speedUnit(units), modifier, fitAs = "188")
        WidgetType.MAX_SPEED -> ValueTile("TOP SPEED", Fmt.speed(s.trip.maxSpeedMps, units).toString(), Fmt.speedUnit(units), modifier, fitAs = "188")
        WidgetType.PEAK_G -> ValueTile("PEAK G", Fmt.g(s.peak.combined), null, modifier, valueColor = p.accent, fitAs = "0.00")
        WidgetType.ALTITUDE -> ValueTile("ALTITUDE", s.altitudeM?.let { Fmt.altitude(it, units).toString() } ?: "—", Fmt.altitudeUnit(units), modifier, fitAs = "8888")
        WidgetType.LED_BAR -> LedWidget(ctx, modifier)
        WidgetType.GRIP_USED -> GripUsedWidget(ctx, modifier)
        WidgetType.G_NEEDLE -> GNeedleWidget(ctx, modifier)
        WidgetType.DRIVING_STATE -> DrivingStateWidget(ctx, modifier)
        WidgetType.G_RECORDS -> GRecordsWidget(ctx, modifier)
        WidgetType.CORNER_STATS -> CornerStatsWidget(ctx, modifier)
        WidgetType.TRACK_MAP -> TrackMapWidget(ctx, modifier)
        WidgetType.DELTA_BAR -> DeltaBarWidget(ctx, modifier)
        WidgetType.SECTORS -> SectorsWidget(ctx, modifier)
        WidgetType.LAST_BEST -> LastBestWidget(ctx, modifier)
        WidgetType.IDEAL_LAP -> IdealLapWidget(ctx, modifier)
        WidgetType.LAP_LIST -> LapListWidget(ctx, modifier)
        WidgetType.DRAG_TIMER -> DragTimerWidget(ctx, modifier)
        WidgetType.PERSONAL_BESTS -> PersonalBestsWidget(ctx, modifier)
        WidgetType.ROLLING_TIMES -> RollingTimesWidget(ctx, modifier)
        WidgetType.ANALOG_SPEEDO -> AnalogSpeedoWidget(ctx, modifier)
        WidgetType.SPEED_ARC -> SpeedArcWidget(ctx, modifier)
        WidgetType.COMPASS_ROSE -> CompassRoseWidget(ctx, modifier)
        WidgetType.CLOCK -> ClockWidget(ctx, modifier)
        WidgetType.SUNSET -> SunsetWidget(ctx, modifier)
        WidgetType.CLIMB -> ClimbWidget(ctx, modifier)
        WidgetType.GPS_SIGNAL -> GpsSignalWidget(ctx, modifier)
        WidgetType.ODOMETER -> OdometerWidget(ctx, modifier)
        WidgetType.DEVICE_TEMP -> DeviceTempWidget(ctx, modifier)
        WidgetType.WEIGHT_SHIFT -> WeightShiftWidget(ctx, modifier)
        WidgetType.LIQUID_G -> LiquidGWidget(ctx, modifier)
        WidgetType.NEON_ROAD -> NeonRoadWidget(ctx, modifier)
        WidgetType.WARP -> WarpWidget(ctx, modifier)
        WidgetType.SPOOL -> SpoolWidget(ctx, modifier)
        WidgetType.BRAKE_GLOW -> BrakeGlowWidget(ctx, modifier)
        WidgetType.HELD_G -> HeldGWidget(ctx, modifier)
        WidgetType.CORNER_SHAPE -> CornerShapeWidget(ctx, modifier)
        WidgetType.WATER_CUP -> WaterCupWidget(ctx, modifier)
        WidgetType.CO_DRIVER -> CoDriverWidget(ctx, modifier)
        WidgetType.TILT -> TiltWidget(ctx, modifier)
        WidgetType.GEAR_LADDER -> GearLadderWidget(ctx, modifier)
        WidgetType.TURBO_TIMER -> TurboTimerWidget(ctx, modifier)
        WidgetType.TIMESLIP -> TimeslipWidget(ctx, modifier)
        WidgetType.SPEED_ALARM -> SpeedAlarmWidget(ctx, modifier)
        WidgetType.BREAK_TIME -> BreakTimeWidget(ctx, modifier)
        WidgetType.TYRES -> TyresWidget(ctx, modifier)
        WidgetType.TYRE_TEMPS -> TyreTempsWidget(ctx, modifier)
        WidgetType.TYRE_GAIN -> TyreGainWidget(ctx, modifier)
        WidgetType.LOWEST_TYRE -> LowestTyreWidget(ctx, modifier)
        WidgetType.TYRE_BALANCE -> TyreBalanceWidget(ctx, modifier)
        WidgetType.TYRE_CHECK -> TyreCheckWidget(ctx, modifier)
    }
}

internal fun side(lat: Double): String? = when {
    lat > 0.05 -> "RIGHT"
    lat < -0.05 -> "LEFT"
    else -> null
}

/**
 * [content] designed for about [natW] x [natH] design units, drawn at the slot's size: the panel
 * fills the slot while its text, padding and gauges grow or shrink together.
 */
@Composable
fun Scaled(natW: Float, natH: Float, modifier: Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        val d = LocalDims.current
        val k = min(maxWidth.value / d.scale / natW, maxHeight.value / d.scale / natH).coerceIn(0.5f, 2.2f)
        CompositionLocalProvider(LocalDims provides Dims(d.scale * k, LocalDensity.current.fontScale)) { content() }
    }
}

/**
 * A miniature of a widget at its usual size, for the widget picker: laid out full size, then
 * drawn shrunk to fit [modifier]'s box, so it looks exactly as it will on the dash.
 */
@Composable
fun WidgetMiniature(type: WidgetType, ctx: WidgetContext, modifier: Modifier) {
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val d = LocalDims.current
        val natW = cellsWide(type.defW)
        val natH = cellsTall(type.defH)
        val k = min(maxWidth.value / d.scale / natW, maxHeight.value / d.scale / natH)
        Box(Modifier.requiredSize(natW.u, natH.u).graphicsLayer { scaleX = k; scaleY = k }) {
            DashWidget(type, ctx, Modifier.fillMaxSize())
        }
    }
}

/** Room left under a number for a stacked unit line, for the first sizing pass. */
private const val STACKED_UNIT_SPACE = 40f

/** Rough width of one letter of a [Label] (spaced-out capitals), in ems, for sizing labels to fit. */
private const val LABEL_EM = 0.68f

/** Rough width of one character of a list note, in ems. */
private const val NOTE_EM = 0.55f

/**
 * The size (design units, before the skin's correction) that makes [sample] fill [wU] x [hU]:
 * as tall as the space allows, unless it would run out of width first.
 */
internal fun fitNumber(sample: String, unit: String?, wU: Float, hU: Float): Float {
    var ems = 0f
    for (ch in sample) ems += when {
        ch.isDigit() -> 0.54f
        ch == '.' || ch == ':' || ch == ',' -> 0.27f
        ch == ' ' -> 0.25f
        else -> 0.62f
    }
    if (unit != null) ems += 0.08f + unit.length * 0.15f
    val byWidth = wU * 0.92f / ems.coerceAtLeast(0.5f)
    val byHeight = hU * 0.9f
    return min(byWidth, byHeight).coerceIn(18f, 420f)
}

/** Like [fitNumber] for a word in capitals (wider letters, a little tracking), smallest 14. */
internal fun fitWord(word: String, wU: Float, hU: Float): Float {
    val ems = word.sumOf { if (it == ' ') 0.3 else 0.72 }.toFloat().coerceAtLeast(1f)
    return min(wU * 0.94f / ems, hU * 0.85f).coerceIn(14f, 260f)
}

/**
 * How tall the current skin draws a line for its size, so a number never pushes the lines under it
 * out of their panel. Typefaces leave room above and below the letters ([textEm] is 1.2 for Barlow
 * Condensed); Retro's segment digits don't ([digitEm]).
 */
internal class LineBox(private val textEm: Float, private val digitEm: Float) {
    /** The height of a line of text this [size]. */
    fun line(size: Float): Float = size * textEm

    /** The height a bottom line in capitals needs: it can lose the empty space under its letters. */
    fun bottomLine(size: Float): Float = size * (textEm - 0.2f)

    /** A number's [size], or less if it would leave [others] (the lines and gaps sharing [hU]) short of room. */
    fun capNumber(size: Float, hU: Float, others: Float): Float = min(size, (hU - others) / digitEm).coerceAtLeast(14f)

    /** The same for a word in the skin's typeface. */
    fun capWord(size: Float, hU: Float, others: Float): Float = min(size, (hU - others) / textEm).coerceAtLeast(14f)
}

@Composable
internal fun lineBox(): LineBox {
    val skin = LocalSkin.current
    val measurer = rememberTextMeasurer()
    val style = dashStyle(100f, Color.White, FontWeight.Bold)
    val px = with(LocalDensity.current) { 100.u.toPx() }
    return remember(skin, style, px) {
        val text = measurer.measure("0", style).size.height / px
        LineBox(text, if (skin.segments) skin.sizeScale else text)
    }
}

/**
 * One labelled number in a widget that shows several: the number fills the space it's given,
 * with [sub] and [note] as small lines under it. With [top], it sits at the top of its space
 * instead of in the middle, so the labels of a row of them line up whatever their numbers' sizes.
 */
@Composable
internal fun MiniStat(
    label: String,
    value: String,
    unit: String?,
    modifier: Modifier,
    valueColor: Color = LocalPalette.current.text,
    fitAs: String = value,
    sub: String? = null,
    subColor: Color = LocalPalette.current.textDim,
    note: String? = null,
    align: Alignment.Horizontal = Alignment.Start,
    top: Boolean = false,
    noteColor: Color = LocalPalette.current.label,
) {
    val p = LocalPalette.current
    BoxWithConstraints(modifier) {
        val d = LocalDims.current
        val wU = maxWidth.value / d.scale
        val hU = maxHeight.value / d.scale
        // Small enough for the whole label to fit across (labels are spaced-out capitals).
        val labelSize = min((hU * 0.15f).coerceIn(13f, 18f), wU / (label.length.coerceAtLeast(1) * LABEL_EM)).coerceAtLeast(11f)
        val subSize = (hU * 0.14f).coerceIn(13f, 17f)
        // At the top, a little air under the panel's title (the same for every cell of a row).
        val topGap = if (top) hU * 0.06f else 0f
        val reserved = topGap + labelSize + 6f + (if (sub != null) subSize + 6f else 0f) + (if (note != null) subSize + 4f else 0f)
        val sample = if (fitAs.length >= value.length) fitAs else value
        val box = lineBox()
        val fitted = fitNumber(sample, unit, wU, hU - reserved)
        val size = if (sub == null && note == null) fitted else box.capNumber(
            fitted, hU,
            topGap + box.line(labelSize) + 4f + (if (sub != null) 4f + box.line(subSize) else 0f) + (if (note != null) 2f + box.bottomLine(subSize) else 0f),
        )
        Column(Modifier.fillMaxSize(), horizontalAlignment = align, verticalArrangement = if (top) Arrangement.Top else Arrangement.Center) {
            if (top) VSpace(topGap)
            Label(label, size = labelSize)
            VSpace(4f)
            Row(verticalAlignment = Alignment.Bottom) {
                Numeric(value, size, color = valueColor)
                if (unit != null) {
                    HSpace(max(3f, size * 0.05f))
                    DText(unit, max(13f, size * 0.24f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold, tracking = 0.08f)
                }
            }
            if (sub != null) {
                VSpace(4f)
                DText(sub, subSize, color = subColor, weight = FontWeight.SemiBold, tracking = 0.04f)
            }
            if (note != null) {
                VSpace(2f)
                DText(note, subSize, color = noteColor, weight = FontWeight.SemiBold, tracking = 0.04f)
            }
        }
    }
}

/** One line of a [ListTile]: a name, a number (and unit) and an optional note after it. */
internal class ListRow(
    val name: String,
    val value: String,
    val unit: String? = null,
    val valueColor: Color? = null,
    val note: String? = null,
    val noteColor: Color? = null,
)

/**
 * A panel of lines sharing the height: the first rows that fit at a readable size, names on the
 * left and numbers lined up on the right. With no rows it shows [empty].
 */
@Composable
internal fun ListTile(
    label: String,
    rows: List<ListRow>,
    modifier: Modifier,
    labelRight: String? = null,
    labelRightColor: Color? = null,
    empty: String = "Nothing yet",
    minRowH: Float = 40f,
) {
    val p = LocalPalette.current
    Tile(modifier, label = label, labelRight = labelRight, labelRightColor = labelRightColor) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            if (rows.isEmpty()) {
                DText(empty, 19f, Modifier.align(Alignment.CenterStart), p.textDim, FontWeight.Medium, maxLines = 3)
            } else {
                val n = rows.size.coerceAtMost(max(1, (hU / minRowH).toInt()))
                val shown = rows.take(n)
                // Rows share the height, but a short list stays at the top instead of spreading out.
                val rowH = min(hU / n, minRowH * 2.2f)
                val noteChars = shown.maxOf { it.note?.length ?: 0 }
                val widest = shown.maxBy { it.value.length + (it.unit?.length ?: 0) }
                fun valueFit(budget: Float) = fitNumber(widest.value, widest.unit, budget, rowH * 0.7f).coerceAtMost(rowH * 0.62f)
                var valueSize = valueFit(wU * (if (noteChars > 0) 0.46f else 0.6f))
                // Notes ("BEST 4.87", "154 KM/H") get the width their longest needs, within reason: the
                // numbers make room, and the notes shrink a little if that's still not enough.
                val noteW = if (noteChars == 0) 0f else (noteChars * max(13f, valueSize * 0.42f) * NOTE_EM).coerceIn(wU * 0.2f, wU * 0.32f)
                if (noteW > wU * 0.2f) valueSize = valueFit(wU * 0.66f - noteW)
                val noteSize = if (noteChars == 0) 13f else min(max(13f, valueSize * 0.42f), noteW / (noteChars * NOTE_EM)).coerceAtLeast(11f)
                val nameSize = (valueSize * 0.42f).coerceIn(14f, 24f)
                Column(Modifier.fillMaxSize()) {
                    for (r in shown) {
                        Row(Modifier.height(rowH.u).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            DText(r.name, nameSize, Modifier.weight(1f), p.label, FontWeight.SemiBold, tracking = 0.06f)
                            Numeric(r.value, valueSize, color = r.valueColor ?: p.text)
                            if (r.unit != null) {
                                HSpace(4f)
                                DText(r.unit, max(13f, valueSize * 0.3f), color = p.label, weight = FontWeight.SemiBold)
                            }
                            if (noteChars > 0) {
                                Box(Modifier.width(noteW.u), contentAlignment = Alignment.CenterEnd) {
                                    if (r.note != null) DText(r.note, noteSize, color = r.noteColor ?: p.textDim, weight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A panel with one big number that sizes itself to the panel: [fitAs] is the widest value it
 * should leave room for (so the digits don't jump size as the value changes). With [stackUnit],
 * the unit moves under the number whenever that lets the digits be bigger (tall panels), the way
 * the Drive page shows MPH.
 */
@Composable
internal fun ValueTile(
    label: String,
    value: String,
    unit: String?,
    modifier: Modifier,
    valueColor: Color = LocalPalette.current.text,
    labelRight: String? = null,
    labelRightColor: Color? = null,
    sub: String? = null,
    fitAs: String = value,
    center: Boolean = false,
    stackUnit: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
    note: (@Composable () -> Unit)? = null,
) {
    val p = LocalPalette.current
    Tile(modifier, label = label, labelRight = labelRight, labelRightColor = labelRightColor) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = if (center) Alignment.Center else Alignment.CenterStart) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val reserved = (if (sub != null) 30f else 0f) + (if (footer != null) 24f else 0f)
            val sample = if (fitAs.length >= value.length) fitAs else value
            val box = lineBox()
            val under = (if (sub != null) 8f + box.bottomLine(18f) else 0f) + (if (footer != null) 20f else 0f)
            val fitted = fitNumber(sample, unit, wU, hU - reserved)
            val beside = if (under > 0f) box.capNumber(fitted, hU, under) else fitted
            val stackedRaw = fitNumber(sample, null, wU, hU - reserved - STACKED_UNIT_SPACE)
            val stackedUnit = (stackedRaw * 0.1f).coerceIn(18f, 30f)
            val stacked = fitNumber(sample, null, wU, hU - reserved - stackedUnit - 14f)
            val below = stackUnit && unit != null && stacked > beside * 1.08f
            val size = if (below) stacked else beside
            Column(horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
                if (below) {
                    Numeric(value, size, color = valueColor)
                    VSpace(10f)
                    DText(unit!!, stackedUnit, color = p.label, weight = FontWeight.SemiBold, tracking = 0.4f)
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Numeric(value, size, color = valueColor)
                        if (unit != null) {
                            HSpace(max(4f, size * 0.05f))
                            DText(unit, max(14f, size * 0.24f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold, tracking = 0.08f)
                        }
                    }
                }
                if (sub != null) {
                    VSpace(8f)
                    DText(sub, 18f, color = p.textDim, weight = FontWeight.SemiBold, tracking = 0.04f)
                }
                if (footer != null) {
                    VSpace(12f)
                    footer()
                }
            }
        }
        note?.invoke()
    }
}

/**
 * Speed: counts smoothly between 1 Hz fixes and joins in the start-up sweep. In a big panel it says
 * why there's no speed yet, with a button to allow location access if that's been turned down.
 */
@Composable
private fun SpeedWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val target = Fmt.speed(s.speedMps, ctx.units)
    val slow = s.gps.hz in 0.1..3.0
    val shown by animateFloatAsState(target.toFloat(), tween(if (slow) 900 else 120, easing = LinearEasing), label = "speedWidget")
    val ign = LocalIgnition.current.level
    val value = max(shown, ign * if (ctx.units == UnitSystem.IMPERIAL) 160f else 260f).roundToInt()
    val noFix = s.gps.status != GpsStatus.FIX && !s.demo && ign <= 0f
    BoxWithConstraints(modifier) {
        val d = LocalDims.current
        val roomy = maxWidth.value / d.scale >= 400f && maxHeight.value / d.scale >= 300f
        val note: (@Composable () -> Unit)? = if (!noFix || !roomy) null else {
            {
                when (s.gps.status) {
                    GpsStatus.NO_PERMISSION -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        DText("Location access is off", 22f, Modifier.weight(1f), p.textDim, FontWeight.Medium)
                        DashButton("ALLOW GPS", ctx.actions.requestGps, style = ButtonStyle.PRIMARY, height = 54f)
                    }
                    GpsStatus.DISABLED -> DText("GPS is switched off in Android settings", 22f, Modifier.fillMaxWidth(), p.textDim, FontWeight.Medium, align = TextAlign.Center)
                    GpsStatus.SEARCHING -> DText("Searching for satellites…", 22f, Modifier.fillMaxWidth(), p.amber, FontWeight.Medium, align = TextAlign.Center)
                    GpsStatus.FIX -> Unit
                }
            }
        }
        ValueTile(
            "SPEED", if (noFix) "—" else value.toString(), Fmt.speedUnit(ctx.units), Modifier.fillMaxSize(),
            valueColor = if (noFix) p.faint else p.text, labelRight = if (s.demo) "DEMO" else null, labelRightColor = p.blue,
            fitAs = "188", center = true, stackUnit = true, note = note,
        )
    }
}

/** Heading in degrees and the compass point, over a moving compass tape. */
@Composable
internal fun HeadingTile(state: DashState, modifier: Modifier) {
    val p = LocalPalette.current
    val h = state.headingDeg
    Tile(modifier, label = "HEADING") {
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

/**
 * The friction circle, as big as the panel allows (with rings and the point cloud when it's big).
 * In a tall panel the G each way goes under it, as on the DRIVE page; in a big one, a key to it.
 */
@Composable
private fun GBallWidget(ctx: WidgetContext, modifier: Modifier) {
    val s = ctx.state
    Tile(modifier, label = "G-FORCE", labelRight = if (s.gSource == GSource.IMU) "SENSOR" else "GPS") {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val box = lineBox()
            // Readouts only where a ball as wide as the panel still leaves room for them underneath.
            val numberSize = min(64f, fitNumber("0.00", null, wU * 0.46f, 80f))
            val readouts = hU - wU >= box.line(numberSize) + 6f + box.line(READOUT_WORD) + 8f
            val key = !readouts && wU >= 480f && hU - wU >= 30f
            Column(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.u), contentAlignment = Alignment.Center) {
                    val side = if (maxWidth < maxHeight) maxWidth else maxHeight
                    GCircle(
                        s.g, s.gTrail, s.gInfo, Modifier.size(side),
                        smoothMs = if (s.gSource == GSource.IMU) 90 else 700,
                        detailed = side.value / d.scale >= 330f,
                    )
                }
                if (readouts) GReadouts(ctx, numberSize)
                if (key) GripKey()
            }
        }
    }
}

private const val READOUT_WORD = 17f

/** Cornering G and which way, and braking or accelerating G, under the G ball. */
@Composable
private fun GReadouts(ctx: WidgetContext, size: Float) {
    val p = LocalPalette.current
    val gi = ctx.state.gInfo
    val sweep = LocalIgnition.current.level * 1.5
    val lat = if (ctx.hold) gi.holdLat else gi.lat
    val lon = if (ctx.hold) gi.holdLon else gi.lon
    Row(Modifier.fillMaxWidth()) {
        val side = side(lat) ?: "LATERAL"
        GReadout(max(abs(lat), sweep), side, if (side == "LATERAL") p.label else p.amber, p.text, size, Alignment.Start, Modifier.weight(1f))
        val (word, color) = when {
            lon < -0.05 -> "BRAKING" to p.red
            lon > 0.05 -> "ACCEL" to p.green
            else -> "FORE / AFT" to p.label
        }
        GReadout(max(abs(lon), sweep), word, color, if (color == p.label) p.text else color, size, Alignment.End, Modifier.weight(1f))
    }
}

/** A G number with the direction spelled out underneath ("0.84" / "LEFT"). */
@Composable
private fun GReadout(value: Double, word: String, wordColor: Color, valueColor: Color, size: Float, align: Alignment.Horizontal, modifier: Modifier) {
    Column(modifier, horizontalAlignment = align) {
        Numeric(Fmt.g(value), size, color = valueColor)
        VSpace(6f)
        Label(word, color = wordColor, size = READOUT_WORD)
    }
}

/** What the G ball's shading and marks mean. */
@Composable
private fun GripKey() {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(18.u).height(12.u).clip(RoundedCornerShape(3.u)).background(p.accent.copy(alpha = 0.35f)))
        HSpace(8f)
        Label("YOUR GRIP SHAPE", size = 14f)
        HSpace(20f)
        Box(Modifier.width(16.u).height(3.u).background(p.accent))
        HSpace(8f)
        Label("MAX", size = 14f)
        Spacer(Modifier.weight(1f))
        Label("RINGS EVERY 0.25 G", size = 14f)
    }
}

/** The running lap, the live delta against your best and the best lap, when a track is loaded. */
@Composable
private fun LapWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val lap = ctx.state.lap
    val now by ctx.clock.collectAsStateWithLifecycle()
    Tile(
        modifier,
        label = lap?.let { if (it.lapStartMs == null) "OUT LAP" else "LAP ${it.lapNumber}" } ?: "LAP TIMER",
        labelRight = lap?.trackName ?: "NO TRACK",
        labelRightColor = p.textDim,
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            if (lap == null) {
                DText("Set a start/finish line on the TRACK tab and your laps are timed here.", 19f, color = p.textDim, weight = FontWeight.Medium, maxLines = 3)
            } else {
                val box = lineBox()
                val clockSize = box.capNumber(fitNumber("0:00.0", null, wU * 0.56f, hU - 26f), hU, 6f + box.bottomLine(18f))
                val deltaSize = fitNumber("+0.00", null, wU * 0.38f, hU * 0.7f)
                val delta = lap.deltaMs
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Numeric(lap.lapStartMs?.let { Fmt.lapClock(now - it) } ?: "—", clockSize)
                        VSpace(6f)
                        DText("BEST ${lap.bestLapMs?.let { Fmt.lapTime(it) } ?: "—"}", 18f, color = p.purple, weight = FontWeight.SemiBold, tracking = 0.04f)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Label("DELTA", size = 14f)
                        VSpace(4f)
                        Numeric(
                            delta?.let { Fmt.delta(it) } ?: "—", deltaSize,
                            color = when {
                                delta == null -> p.label
                                delta <= 0 -> p.green
                                else -> p.red
                            },
                        )
                    }
                }
            }
        }
    }
}

/** The shift-light strip: as many LEDs as the width suits, standing half the slot's height. */
@Composable
private fun LedWidget(ctx: WidgetContext, modifier: Modifier) {
    val level = ledLevel(ctx)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val d = LocalDims.current
        val wU = maxWidth.value / d.scale
        val hU = maxHeight.value / d.scale
        LedBar(level, Modifier.fillMaxWidth().height((hU * 0.3f).coerceIn(14f, 32f).u), segments = (wU / 34f).roundToInt().coerceIn(8, 32))
    }
}

/** How far along the LEDs are lit, by the LED bar setting: G load, speed, or off. */
internal fun ledLevel(ctx: WidgetContext): Float = when (ctx.ledMode) {
    LedMode.G_LOAD -> ctx.state.g.loadFraction(1.0)
    LedMode.SPEED -> (ctx.state.speedMps / ctx.ledMaxSpeedMps).toFloat()
    LedMode.OFF -> 0f
}
