package com.apexdash.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.UnitSystem
import com.apexdash.core.tyres.DemoTyres
import com.apexdash.core.tyres.TyreAlert
import com.apexdash.core.tyres.TyreInfo
import com.apexdash.core.tyres.TyreMonitor
import com.apexdash.core.tyres.TyreScan
import com.apexdash.core.tyres.TyresState
import com.apexdash.core.tyres.Wheel
import com.apexdash.ui.components.ButtonStyle
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.DashButton
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.heat
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// The TYRES tab: Bluetooth valve-cap sensors, read as they broadcast (see TyreSensorSource).

/** A reading older than this is shown dimmed: the sensor has gone quiet (parked, or its battery has gone). */
private const val STALE_MS = 10 * 60_000L

/** TYRE TEMPS' colours: blue at this and below... */
private const val COOL_C = 10.0

/** ...through green, to red at this. Valve-cap sensors read the air at the valve, well below the tread's heat. */
private const val HOT_C = 60.0

/** PRESSURE GAIN's bars are full at this much gain (about 8 psi). */
private const val GAIN_FULL_KPA = 55.0

/** Front and rear (or left and right) closer than this (about 1/4 psi) are even. */
private const val EVEN_KPA = 1.7

/** What a tyre widget draws: the sensors, or in the widget picker a made-up car's if there are none yet. */
@Composable
private fun tyresOf(ctx: WidgetContext): TyresState =
    if (LocalWidgetSample.current && ctx.tyres.wheels.isEmpty()) SampleTyres else ctx.tyres

/** The demo car's tyres seven minutes in, for the widget picker. */
private val SampleTyres: TyresState by lazy {
    val demo = DemoTyres(0L)
    val m = TyreMonitor(demo.setup)
    var at = -1.0
    while (at < SAMPLE_S) {
        val next = at + 1
        m.onMotion(next > DemoTyres.START_S, (next * 1000).toLong())
        demo.feed(m, at, next, 0)
        at = next
    }
    m.state((SAMPLE_S * 1000).toLong(), (SAMPLE_S * 1000).toLong(), TyreScan.LISTENING, demo = true)
}
private const val SAMPLE_S = 420.0

internal fun alertColor(alert: TyreAlert?, p: Palette): Color = when (alert) {
    TyreAlert.FAST_LEAK, TyreAlert.LOW -> p.red
    TyreAlert.HIGH, TyreAlert.SLOW_LEAK -> p.amber
    null -> p.text
}

private fun tempColor(celsius: Double, p: Palette): Color =
    heat(p.blue, p.green, p.red, ((celsius - COOL_C) / (HOT_C - COOL_C)).toFloat().coerceIn(0f, 1f))

private fun pressureFit(units: UnitSystem) = if (units == UnitSystem.IMPERIAL) "88.8" else "8.88"

/** Whether Bluetooth is keeping the sensors from Apex (never in the demo). */
private fun problemOf(t: TyresState): TyreScan? = t.scan.takeIf { !t.demo && it != TyreScan.LISTENING && it != TyreScan.OFF }

/** Wheels whose sensor has gone quiet, checked once a second. */
@Composable
private fun quietWheels(ctx: WidgetContext, t: TyresState): Set<Wheel> {
    val clock = ctx.clock.collectAsStateWithLifecycle()
    val quiet by remember(t) {
        derivedStateOf { if (t.demo) emptySet<Wheel>() else t.wheels.values.filter { clock.value - it.heardAtMs > STALE_MS }.mapTo(HashSet()) { it.wheel } }
    }
    return quiet
}

/**
 * Every tyre widget starts here: with no sensors set up, or Bluetooth out of reach before any were heard, it
 * says so (and what to do) instead of drawing [content]. [content] is given the Bluetooth problem if there is
 * one, a [Titles] to fit its title row, and the modifier to draw its tile with.
 */
@Composable
private fun WithTyres(label: String, ctx: WidgetContext, t: TyresState, modifier: Modifier, content: @Composable (problem: TyreScan?, titles: Titles, tile: Modifier) -> Unit) {
    BoxWithConstraints(modifier) {
        val titles = Titles(label, maxWidth.value / LocalDims.current.scale)
        val problem = problemOf(t)
        if (t.assigned.isEmpty() || (problem != null && t.wheels.isEmpty())) {
            TyreHelp(label, ctx, problem, titles, Modifier.fillMaxSize())
        } else {
            content(problem, titles, Modifier.fillMaxSize())
        }
    }
}

/** A tile's title row [wU] wide: what goes on its right, if it fits beside [label] (titles are spaced-out capitals). */
private class Titles(private val label: String, private val wU: Float) {
    fun right(text: String?): String? = text?.takeIf { (label.length + it.length) * TITLE_CHAR_U + TITLE_ROOM_U <= wU }
}

/** About how wide a title's letter is, and the padding and gap round a title row, in design units. */
private const val TITLE_CHAR_U = 9.4f
private const val TITLE_ROOM_U = 44f

@Composable
private fun TyreHelp(label: String, ctx: WidgetContext, problem: TyreScan?, titles: Titles, modifier: Modifier) {
    val p = LocalPalette.current
    Tile(modifier, label = label, labelRight = titles.right(problem?.words ?: "NO SENSORS"), labelRightColor = if (problem != null) p.amber else p.label) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val text = when (problem) {
                TyreScan.NO_PERMISSION -> "Apex needs Bluetooth access to hear the tyre sensors."
                TyreScan.NO_BLUETOOTH -> "This head unit doesn't let apps listen over Bluetooth."
                TyreScan.BLUETOOTH_OFF -> "Bluetooth is off. Turn it on in Android's settings."
                TyreScan.FAILED -> "Android wouldn't let Apex listen. It tries again in a moment."
                else -> "No tyre sensors yet. Set them up in SETUP, under TYRE SENSORS."
            }
            val button = problem == TyreScan.NO_PERMISSION && hU >= 100f
            val size = min(21f, max(14f, hU * 0.17f))
            val lines = ((hU - if (button) 64f else 0f) / (size * 1.3f)).toInt().coerceIn(1, 4)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                DText(text, if (wU < 200f) min(size, 17f) else size, Modifier.fillMaxWidth(), p.textDim, FontWeight.Medium, maxLines = lines)
                if (button) {
                    VSpace(10f)
                    DashButton("ALLOW", ctx.actions.requestBluetooth, style = ButtonStyle.PRIMARY, height = 52f, size = 19f)
                }
            }
        }
    }
}

/**
 * Four cells laid out as the wheels are, nose up: front left top left, rear right bottom right, with
 * [middle] (the car) between the two sides if it's given.
 */
@Composable
private fun Corners(middle: (@Composable (Modifier) -> Unit)?, middleW: Float, cell: @Composable (Wheel, Alignment.Horizontal, Modifier) -> Unit) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.u)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.u)) {
            cell(Wheel.FL, Alignment.Start, Modifier.weight(1f).fillMaxWidth())
            cell(Wheel.RL, Alignment.Start, Modifier.weight(1f).fillMaxWidth())
        }
        if (middle != null) middle(Modifier.width(middleW.u).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.u)) {
            cell(Wheel.FR, Alignment.End, Modifier.weight(1f).fillMaxWidth())
            cell(Wheel.RR, Alignment.End, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/** The car from above, nose up, with each tyre in [colorOf]'s colour. */
@Composable
private fun TopCar(modifier: Modifier, colorOf: (Wheel) -> Color) {
    val p = LocalPalette.current
    Canvas(modifier) {
        val carH = min(size.height * 0.94f, size.width * 2.1f)
        val carW = carH * 0.47f
        val left = (size.width - carW) / 2
        val top = (size.height - carH) / 2
        val tyreW = carW * 0.2f
        val tyreH = carH * 0.19f
        val bodyL = left + tyreW * 0.55f
        val bodyW = carW - tyreW * 1.1f
        val line = max(1.5f, carW * 0.03f)
        // Tyres first, so the body sits over their inner edges.
        for (w in Wheel.entries) {
            val x = if (w.left) left else left + carW - tyreW
            val y = top + carH * (if (w.front) 0.15f else 0.67f)
            drawRoundRect(colorOf(w), Offset(x, y), Size(tyreW, tyreH), CornerRadius(tyreW * 0.3f))
        }
        drawRoundRect(p.tileHi, Offset(bodyL, top), Size(bodyW, carH), CornerRadius(bodyW * 0.32f))
        drawRoundRect(p.tileBorder, Offset(bodyL, top), Size(bodyW, carH), CornerRadius(bodyW * 0.32f), style = Stroke(line))
        // Windscreen, roof and rear window.
        drawRoundRect(p.faint, Offset(bodyL + bodyW * 0.14f, top + carH * 0.3f), Size(bodyW * 0.72f, carH * 0.13f), CornerRadius(bodyW * 0.1f))
        drawRoundRect(p.faint.copy(alpha = 0.5f), Offset(bodyL + bodyW * 0.16f, top + carH * 0.45f), Size(bodyW * 0.68f, carH * 0.24f), CornerRadius(bodyW * 0.08f))
        drawRoundRect(p.faint, Offset(bodyL + bodyW * 0.18f, top + carH * 0.71f), Size(bodyW * 0.64f, carH * 0.08f), CornerRadius(bodyW * 0.08f))
    }
}

/** A tyre's colour on the car: green, or its trouble's colour; faint if Apex hasn't heard it. */
private fun statusColor(t: TyresState, w: Wheel, p: Palette): Color {
    val info = t.wheels[w] ?: return p.faint
    return if (info.alert != null) alertColor(info.alert, p) else p.green
}

/** What a wheel with no reading says. */
private fun missing(t: TyresState, w: Wheel) = if (w in t.assigned) "WAITING" else "NO SENSOR"

// ------------------------------------------------------------------------------------------ TYRES

/**
 * Each tyre's pressure where it is on the car, with its temperature and how much it has gained since it was
 * cold under it, and a warning in place of the gain. Between them, the car with its tyres green, amber or red.
 */
@Composable
internal fun TyresWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val t = tyresOf(ctx)
    val units = ctx.units
    val quiet = quietWheels(ctx, t)
    WithTyres("TYRES", ctx, t, modifier) { problem, titles, tile ->
        val unit = Fmt.pressureUnit(units)
        Tile(
            tile, label = "TYRES",
            labelRight = titles.right(problem?.words) ?: if (t.demo) "DEMO · $unit" else unit,
            labelRightColor = if (titles.right(problem?.words) != null) p.amber else if (t.demo) p.blue else p.label,
        ) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val d = LocalDims.current
                val wU = maxWidth.value / d.scale
                val hU = maxHeight.value / d.scale
                val car = wU >= 330f && hU >= 140f
                val carW = if (car) min(wU * 0.2f, hU * 0.46f) else 0f
                val cellW = (wU - carW - 24f) / 2
                Corners(if (car) ({ m -> TopCar(m) { statusColor(t, it, p) } }) else null, carW) { w, align, m ->
                    val info = t.wheels[w]
                    if (info == null) {
                        MiniStat(w.short, "—", null, m, valueColor = p.faint, fitAs = pressureFit(units), sub = missing(t, w), align = align)
                    } else {
                        val temp = info.celsius?.let { Fmt.temperature(it, units) + Fmt.temperatureUnit(units) }
                        val gain = info.gainKpa?.let { Fmt.pressureDelta(it, units) + if (cellW >= 170f) " FROM COLD" else "" }
                        val warning = info.alert?.word ?: if (info.batteryLow) "SENSOR BATTERY" else null
                        MiniStat(
                            w.short, Fmt.pressure(info.kpa, units), null, m,
                            valueColor = if (w in quiet) p.textDim else alertColor(info.alert, p),
                            fitAs = pressureFit(units), sub = temp, note = warning ?: gain,
                            noteColor = if (info.alert != null) alertColor(info.alert, p) else if (warning != null) p.amber else p.label,
                            align = align,
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------- TYRE TEMPS

/**
 * Each tyre's temperature where it is on the car, coloured from blue (cold) through green to red, with how
 * much it has warmed since it was cold. Valve-cap sensors feel the air at the valve, so these run cooler
 * than the tread.
 */
@Composable
internal fun TyreTempsWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val t = tyresOf(ctx)
    val units = ctx.units
    WithTyres("TYRE TEMPS", ctx, t, modifier) { problem, titles, tile ->
        Tile(tile, label = "TYRE TEMPS", labelRight = titles.right(problem?.words ?: "AT VALVE"), labelRightColor = if (problem != null) p.amber else p.label) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val d = LocalDims.current
                val wU = maxWidth.value / d.scale
                val hU = maxHeight.value / d.scale
                val car = wU >= 330f && hU >= 140f
                val carW = if (car) min(wU * 0.2f, hU * 0.46f) else 0f
                val unit = Fmt.temperatureUnit(units)
                val colorOf = { w: Wheel -> t.wheels[w]?.celsius?.let { tempColor(it, p) } ?: p.faint }
                Corners(if (car) ({ m -> TopCar(m, colorOf) }) else null, carW) { w, align, m ->
                    val c = t.wheels[w]?.celsius
                    if (c == null) {
                        MiniStat(w.short, "—", unit, m, valueColor = p.faint, fitAs = "188", sub = if (w in t.wheels) "NO READING" else missing(t, w), align = align)
                    } else {
                        val rise = t.wheels[w]?.riseC
                        MiniStat(
                            w.short, Fmt.temperature(c, units), unit, m, valueColor = colorOf(w), fitAs = "188",
                            sub = rise?.let { Fmt.temperatureDelta(it, units) + "°" }, align = align,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------- PRESSURE GAIN

/**
 * How much each tyre's pressure has risen since it was cold, as a bar and a number. The notch on a bar is
 * where that tyre would reach the hot limit. Needs a cold start: the car standing for 45 minutes first.
 */
@Composable
internal fun TyreGainWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val t = tyresOf(ctx)
    val units = ctx.units
    WithTyres("PRESSURE GAIN", ctx, t, modifier) { problem, titles, tile ->
        Tile(tile, label = "PRESSURE GAIN", labelRight = titles.right(problem?.words ?: "FROM COLD"), labelRightColor = if (problem != null) p.amber else p.label) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val d = LocalDims.current
                val wU = maxWidth.value / d.scale
                val hU = maxHeight.value / d.scale
                if (t.wheels.isNotEmpty() && t.wheels.values.all { it.gainKpa == null }) {
                    val size = min(21f, max(14f, hU * 0.15f))
                    DText(
                        "Shows how much each tyre gains as it warms up, once Apex has seen them cold: after the car has stood for 45 minutes.",
                        size, Modifier.align(Alignment.CenterStart), p.textDim, FontWeight.Medium, maxLines = (hU / (size * 1.3f)).toInt().coerceIn(1, 4),
                    )
                } else {
                    GainRows(t, units, wU, hU)
                }
            }
        }
    }
}

@Composable
private fun GainRows(t: TyresState, units: UnitSystem, wU: Float, hU: Float) {
    val p = LocalPalette.current
    val rowH = hU / 4
    val numSize = fitNumber("+8.8", null, wU * 0.3f, rowH * 0.85f).coerceAtMost(rowH * 0.78f)
    val numW = numSize * 2.05f + 4f
    val nameSize = (numSize * 0.5f).coerceIn(13f, 22f)
    val barH = (rowH * 0.3f).coerceIn(6f, 22f)
    Column(Modifier.fillMaxSize()) {
        for (w in Wheel.entries) {
            val info = t.wheels[w]
            val gain = info?.gainKpa
            val alert = info?.alert
            val color = when {
                gain == null -> p.faint
                alert != null -> alertColor(alert, p)
                else -> p.green
            }
            // Where this tyre reaches the hot limit, if that's on the bar.
            val limit = info?.coldKpa?.let { (t.highKpa - it) / GAIN_FULL_KPA }?.takeIf { it in 0.0..1.0 }
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DText(w.short, nameSize, Modifier.width((nameSize * 1.7f).u), p.label, FontWeight.SemiBold, tracking = 0.06f)
                GainBar(((gain ?: 0.0) / GAIN_FULL_KPA).coerceIn(0.0, 1.0), limit, color, Modifier.weight(1f).height(barH.u))
                HSpace(10f)
                Box(Modifier.width(numW.u), contentAlignment = Alignment.CenterEnd) {
                    Numeric(gain?.let { Fmt.pressureDelta(it, units) } ?: "—", numSize, color = if (gain == null) p.faint else color)
                }
            }
        }
    }
}

@Composable
private fun GainBar(fraction: Double, limit: Double?, color: Color, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(p.ledOff, size = size, cornerRadius = r)
        val w = (size.width * fraction).toFloat()
        if (w > 0.5f) drawRoundRect(color, size = Size(max(w, size.height), size.height), cornerRadius = r)
        if (limit != null) {
            val x = (size.width * limit).toFloat()
            drawLine(p.text, Offset(x, -size.height * 0.25f), Offset(x, size.height * 1.25f), max(2f, size.height * 0.16f))
        }
    }
}

// ----------------------------------------------------------------------------------- LOWEST TYRE

/** The lowest pressure on the car and which tyre has it: the one to watch for a puncture. */
@Composable
internal fun LowestTyreWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val t = tyresOf(ctx)
    val units = ctx.units
    WithTyres("LOWEST TYRE", ctx, t, modifier) { problem, titles, tile ->
        val low = t.lowest()
        BoxWithConstraints(tile) {
            val d = LocalDims.current
            val tall = maxHeight.value / d.scale >= 170f
            val wide = maxWidth.value / d.scale >= 300f
            val where = low?.wheel?.let { if (wide) it.label else it.short }
            ValueTile(
                "LOWEST TYRE", low?.let { Fmt.pressure(it.kpa, units) } ?: "—", Fmt.pressureUnit(units), Modifier.fillMaxSize(),
                valueColor = if (low == null) p.faint else alertColor(low.alert, p),
                labelRight = titles.right(problem?.words) ?: where, labelRightColor = if (titles.right(problem?.words) != null) p.amber else p.accent,
                fitAs = pressureFit(units),
                sub = if (!tall) null else low?.alert?.word ?: "WARNS UNDER ${Fmt.pressure(t.lowKpa, units)}",
            )
        }
    }
}

// ---------------------------------------------------------------------------------- TYRE BALANCE

/**
 * The front tyres' pressure against the rears', and the left against the right, from each pair's average.
 * Hot, a front that has gained more than the rear pushes the car towards understeer.
 */
@Composable
internal fun TyreBalanceWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val t = tyresOf(ctx)
    val units = ctx.units
    WithTyres("TYRE BALANCE", ctx, t, modifier) { problem, titles, tile ->
        val b = t.balance()
        Tile(tile, label = "TYRE BALANCE", labelRight = titles.right(problem?.words ?: Fmt.pressureUnit(units)), labelRightColor = if (problem != null) p.amber else p.label) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val d = LocalDims.current
                val wide = maxWidth.value / d.scale >= maxHeight.value / d.scale * 1.1f
                val stat: @Composable (String, Double?, String, String, Modifier) -> Unit = { label, kpa, more, less, m ->
                    val words = when {
                        kpa == null -> "WAITING"
                        abs(kpa) < EVEN_KPA -> "EVEN"
                        kpa > 0 -> "$more HIGHER"
                        else -> "$less HIGHER"
                    }
                    MiniStat(
                        label, kpa?.let { Fmt.pressureDelta(it, units) } ?: "—", null, m,
                        valueColor = if (kpa == null) p.faint else p.text, fitAs = "+8.8", sub = words, top = wide,
                    )
                }
                if (wide) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.u)) {
                        stat("FRONT − REAR", b?.frontOverRearKpa, "FRONT", "REAR", Modifier.weight(1f).fillMaxHeight())
                        stat("LEFT − RIGHT", b?.leftOverRightKpa, "LEFT", "RIGHT", Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.u)) {
                        stat("FRONT − REAR", b?.frontOverRearKpa, "FRONT", "REAR", Modifier.weight(1f).fillMaxWidth())
                        stat("LEFT − RIGHT", b?.leftOverRightKpa, "LEFT", "RIGHT", Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ TYRE CHECK

/**
 * A line for each tyre: all right, or what's wrong (a slow leak says how much more it has lost than the
 * others), its sensor's battery, and how long since Apex last heard it.
 */
@Composable
internal fun TyreCheckWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val t = tyresOf(ctx)
    val units = ctx.units
    val clock = ctx.clock.collectAsStateWithLifecycle()
    val seconds by remember { derivedStateOf { clock.value / 1000 } }
    WithTyres("TYRE CHECK", ctx, t, modifier) { problem, titles, tile ->
        val worst = t.worst()
        val (right, rightColor) = when {
            problem != null -> problem.words to p.amber
            worst != null -> "${worst.wheel.short} ${worst.alert!!.word}" to alertColor(worst.alert, p)
            t.wheels.size == t.assigned.size -> "ALL GOOD" to p.green
            else -> null to p.label
        }
        // The demo's (and the picker's) sensors keep their own time.
        val now = if (t.demo) t.wheels.values.maxOfOrNull { it.heardAtMs } ?: 0L else seconds * 1000
        // Too narrow for the words: just which tyre, in its colour.
        val fitted = titles.right(right)
        val (shown, shownColor) = if (fitted != null || worst == null) fitted to rightColor else worst.wheel.short to alertColor(worst.alert, p)
        Tile(tile, label = "TYRE CHECK", labelRight = shown, labelRightColor = shownColor) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val d = LocalDims.current
                val wU = maxWidth.value / d.scale
                val hU = maxHeight.value / d.scale
                val size = min((hU / 4) * 0.46f, wU / 15f).coerceIn(13f, 30f)
                val names = wU >= 380f
                val nameW = size * (if (names) 6.4f else 1.9f)
                val battW = size * 3.2f
                val ageW = size * 3.4f
                Column(Modifier.fillMaxSize()) {
                    for (w in Wheel.entries) {
                        val info = t.wheels[w]
                        val (word, color) = checkWord(info, w in t.assigned, units, p)
                        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            DText(if (names) w.label else w.short, size * 0.8f, Modifier.width(nameW.u), p.label, FontWeight.SemiBold, tracking = 0.06f)
                            DText(word, size, Modifier.weight(1f), color, FontWeight.Bold)
                            if (info != null) {
                                DText(battery(info), size * 0.8f, Modifier.width(battW.u), if (info.batteryLow) p.red else p.textDim, FontWeight.SemiBold, align = TextAlign.End)
                                DText(ago(now - info.heardAtMs), size * 0.8f, Modifier.width(ageW.u), p.textDim, FontWeight.SemiBold, align = TextAlign.End)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun checkWord(info: TyreInfo?, assigned: Boolean, units: UnitSystem, p: Palette): Pair<String, Color> = when {
    info == null -> (if (assigned) "WAITING" else "NO SENSOR") to p.faint
    info.alert == TyreAlert.SLOW_LEAK && info.slowLeakKpa != null -> "SLOW LEAK ${Fmt.pressureDelta(-info.slowLeakKpa, units)}" to p.amber
    info.alert != null -> info.alert.word to alertColor(info.alert, p)
    else -> "OK" to p.green
}

/** "88%", or "2.9 V" from sensors that give volts. */
private fun battery(info: TyreInfo): String = when {
    info.batteryPct != null -> "${info.batteryPct}%"
    info.batteryVolts != null -> "%.1f V".format(java.util.Locale.US, info.batteryVolts)
    else -> ""
}

/** "4 S", "12 MIN", "3 H". */
private fun ago(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s S"
        s < 3600 -> "${s / 60} MIN"
        else -> "${s / 3600} H"
    }
}
