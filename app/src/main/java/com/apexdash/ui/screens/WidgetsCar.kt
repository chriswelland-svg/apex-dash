package com.apexdash.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apexdash.core.Fmt
import com.apexdash.core.MPS_TO_KMH
import com.apexdash.core.MPS_TO_MPH
import com.apexdash.core.UnitSystem
import com.apexdash.core.gears.Gear
import com.apexdash.core.gears.Gearing
import com.apexdash.core.model.PerfKind
import com.apexdash.core.perf.PerfTimer
import com.apexdash.core.perf.StartLights
import com.apexdash.core.perf.TimeSlip
import com.apexdash.core.physics.CoolDown
import com.apexdash.core.trip.BreakTimer
import com.apexdash.ui.components.DText
import com.apexdash.ui.components.HSpace
import com.apexdash.ui.components.LedBar
import com.apexdash.ui.components.Numeric
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.controlShape
import com.apexdash.ui.components.dashStyle
import com.apexdash.ui.components.dimmed
import com.apexdash.ui.components.heat
import com.apexdash.ui.components.lightLevel
import com.apexdash.ui.components.tileShape
import com.apexdash.ui.theme.LedShape
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.u
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// --------------------------------------------------------------------------------- gear ladder

/**
 * What the engine would be turning at this speed in each gear, so you know before you change down.
 * The gear that would pull hardest is green, and any that would take it past the red line say TOO FAST.
 * It learns your gears from one Accessport log. The button steps through the usual red lines.
 */
@Composable
internal fun GearLadderWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val sample = LocalWidgetSample.current
    val gearing = if (s.demo) Gearing.DEMO else ctx.gearing ?: if (sample) Gearing.DEMO else null
    if (gearing == null) {
        Tile(modifier, label = "GEAR LADDER") {
            Spacer(Modifier.weight(1f))
            DText("Import one Accessport log", 22f, color = p.text, weight = FontWeight.Bold, maxLines = 2)
            VSpace(6f)
            DText("In LOG, open the drive it's from and tap ADD LOG. With RPM and speed in it, this learns your gears.", 18f, color = p.textDim, weight = FontWeight.Medium, maxLines = 5)
            Spacer(Modifier.weight(1f))
        }
        return
    }
    val redline = ctx.redlineRpm
    val target = if (sample && s.speedMps < 3) 23f else s.speedMps.toFloat()
    val gliding = animateFloatAsState(target, tween(if (s.gps.hz in 0.1..3.0) 900 else 120, easing = LinearEasing), label = "ladder")
    // In steps of half a mile an hour: the whole ladder is laid out afresh each time this changes.
    val speed by remember { derivedStateOf { (gliding.value * 5).roundToInt() / 5f } }
    val sweep = LocalIgnition.current.level
    val best = gearing.bestPull(speed.toDouble(), redline)
    Tile(modifier, label = "GEAR LADDER", labelRight = "RED $redline", labelRightColor = p.textDim, onLabelRight = ctx.actions.stepRedline) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val footH = (hU * 0.24f).coerceIn(36f, 96f)
            val rowH = (hU - footH) / gearing.gears.size
            val rpmSize = min(rowH * 0.64f, wU * 0.075f).coerceIn(13f, 34f)
            Column(Modifier.fillMaxSize()) {
                for (g in gearing.gears) GearRow(g, g.rpm(speed.toDouble()), redline, g === best, sweep, rowH, rpmSize)
                Row(Modifier.height(footH.u).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val box = lineBox()
                    val size = box.capNumber(fitNumber("188", Fmt.speedUnit(ctx.units), wU * 0.4f, footH), footH, 0f)
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                        Numeric(Fmt.speed(speed.toDouble(), ctx.units).toString(), size, color = p.text)
                        HSpace(4f)
                        DText(Fmt.speedUnit(ctx.units), max(13f, size * 0.28f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold, tracking = 0.06f)
                    }
                    val word = if (best == null) "NONE LEFT" else "BEST PULL: ${best.number}"
                    DText(word, min(footH * 0.42f, wU * 0.5f / (word.length * 0.62f)).coerceIn(13f, 30f), color = if (best == null) p.red else p.green, weight = FontWeight.Bold, tracking = 0.04f)
                }
            }
        }
    }
}

@Composable
private fun GearRow(g: Gear, rpm: Double, redline: Int, best: Boolean, sweep: Float, rowH: Float, rpmSize: Float) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    val over = rpm > redline
    val color = when {
        over -> p.red
        best -> p.green
        else -> lerp(p.slate, p.ledLow, 0.35f)
    }
    val top = redline * 1.12f
    val lit = max((rpm / top).toFloat(), sweep).coerceIn(0f, 1f)
    Row(Modifier.height(rowH.u).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        DText(g.number.toString(), min(rowH * 0.74f, 40f), Modifier.width((min(rowH * 0.74f, 40f) * 0.82f).u), if (best) p.text else p.label, FontWeight.Bold)
        Canvas(Modifier.weight(1f).height((rowH * 0.6f).u)) {
            val pitch = (size.height * 0.62f).coerceAtLeast(5f)
            val n = (size.width / pitch).roundToInt().coerceIn(8, 48)
            val skew = if (skin.ledShape == LedShape.SLANT) size.height * 0.35f else 0f
            val w = (size.width - skew) / n
            for (i in 0 until n) {
                val at = (i + 0.5f) / n
                val red = at > redline / top
                val c = if (at <= lit) color else if (red) lerp(p.ledOff, p.red, 0.34f) else p.ledOff
                val x = i * w
                if (skew > 0) {
                    drawPath(Path().apply {
                        moveTo(x + skew, 0f)
                        lineTo(x + skew + w * 0.74f, 0f)
                        lineTo(x + w * 0.74f, size.height)
                        lineTo(x, size.height)
                        close()
                    }, c)
                } else {
                    drawRoundRect(c, Offset(x, 0f), Size(w * 0.74f, size.height), CornerRadius(if (skin.ledShape == LedShape.ROUNDED) w * 0.2f else 0f))
                }
            }
        }
        // Room for "~6,500". TOO FAST has to be smaller to fit, so where that's too small to read it's just OVER.
        Box(Modifier.width((rpmSize * 3.15f).u), contentAlignment = Alignment.CenterEnd) {
            if (over) DText(if (rpmSize >= 22f) "TOO FAST" else "OVER", if (rpmSize >= 22f) rpmSize * 0.66f else rpmSize * 0.88f, color = p.red, weight = FontWeight.Bold)
            else DText((if (g.measured) "" else "~") + "%,d".format(Locale.US, (rpm / 10).roundToInt() * 10), rpmSize, color = if (best) p.text else p.textDim, weight = FontWeight.Bold)
        }
    }
}

// --------------------------------------------------------------------------------- turbo timer

/**
 * A turbo timer, as bolted to every tuned car of the 90s: how long to let the turbo cool before you switch off.
 * Like those, it goes by how hard you've been driving (see [CoolDown]); it isn't a temperature.
 */
@Composable
internal fun TurboTimerWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    val coolAt = ctx.state.cool.coolAtMs
    val clock = ctx.clock.collectAsStateWithLifecycle()
    // Only when the seconds change, not twenty times in each.
    val leftS by remember(coolAt) { derivedStateOf { if (coolAt == null) 0L else ((coolAt - clock.value).coerceAtLeast(0) + 999) / 1000 } }
    val sweep = LocalIgnition.current.level
    val share = (leftS / CoolDown.MOST_S).toFloat().coerceIn(0f, 1f)
    val color = if (leftS == 0L) p.green else heat(skin.neon(p), p.amber, p.red, share * 1.15f)
    BoxWithConstraints(modifier) {
        val d = LocalDims.current
        val roomy = maxWidth.value / d.scale >= 250f
        Tile(Modifier.fillMaxSize(), label = "TURBO TIMER", labelRight = if (roomy) "ESTIMATE" else null, labelRightColor = p.label) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wU = maxWidth.value / d.scale
                val hU = maxHeight.value / d.scale
                val word = if (leftS == 0L) "OK TO SWITCH OFF" else "COOL DOWN"
                val small = min((hU * 0.13f).coerceIn(14f, 30f), wU / ("OK TO SWITCH OFF".length * 0.62f)).coerceAtLeast(12f)
                val bar = (hU * 0.07f).coerceIn(8f, 18f)
                // Three digits and a colon of just over a third of one.
                val size = min(wU * 0.96f / (digitEm() * 3.36f), (hU - small * 1.3f - bar - 12f) / skin.sizeScale)
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Numeric(if (sweep > 0.5f) "8:88" else Fmt.countdown(leftS * 1000), size, color = color, segments = true)
                    }
                    VSpace(4f)
                    LedBar(share, Modifier.fillMaxWidth().height(bar.u), segments = (wU / 14f).roundToInt().coerceIn(10, 36))
                    VSpace(8f)
                    DText(word, small, color = color, weight = FontWeight.Bold, tracking = 0.05f)
                }
            }
        }
    }
}

/** How wide the skin's widest digit is, for a size of 1: what [Numeric] spaces its digits by. */
@Composable
private fun digitEm(): Float {
    val measurer = rememberTextMeasurer()
    val style = dashStyle(100f, Color.White, FontWeight.Bold)
    val px = with(LocalDensity.current) { 100.u.toPx() }
    return remember(style, px) { "0123456789".maxOf { measurer.measure(it.toString(), style).size.width } / px }
}

// ------------------------------------------------------------------------------------ timeslip

private val SLIP_DAY = SimpleDateFormat("MMM d", Locale.US)

/** One line of the slip: what it is, what it says, and whether that's still to come. */
private class SlipLine(val name: String, val value: String?, val red: Boolean = false)

/**
 * A drag strip on the dash. LIGHTS runs the starting lights (only from a standstill) and times how fast you
 * react to them; the slip then fills in as you pass each mark, like the one they hand you at the end of the strip.
 * Runs are timed without the lights too. Pulling away in traffic isn't a run, so it leaves the last slip up.
 */
@Composable
internal fun TimeslipWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val perf = s.perf
    val book = ctx.perf
    val running = perf.phase == PerfTimer.Phase.RUNNING
    val kept = book.slip
    // The kept one has its number; until a run is kept, it'll be the next.
    val slip = perf.slip?.takeIf { it.utcMs != kept?.utcMs } ?: kept
    val number = if (slip == null || slip === kept) kept?.number ?: 0 else book.slips + 1
    val green = perf.greenAtMs
    val still = s.speedMps < 0.5 && !running
    Tile(
        modifier, label = "TIMESLIP",
        labelRight = if (still && green == null) "LIGHTS" else null,
        onLabelRight = if (still && green == null) ctx.actions.runLights else null,
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 4.u)) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val sideW = (wU * 0.3f).coerceIn(66f, 170f)
            Row(Modifier.fillMaxSize(), Arrangement.spacedBy(12.u)) {
                Column(Modifier.width(sideW.u).fillMaxHeight()) {
                    val live = green != null || running
                    val now = if (live) ctx.clock.collectAsStateWithLifecycle().value else 0L
                    val lit = if (green != null) StartLights.lit(green, now) else -1
                    val foul = slip?.reactionMs != null && slip.reactionMs < 0 && running
                    Lights(lit, foul, Modifier.weight(1f).fillMaxWidth())
                    VSpace(8f)
                    val (time, word, color) = when {
                        running -> Triple(Fmt.seconds((now - (perf.runStartMs ?: now)).coerceAtLeast(0)), "RUNNING", p.green)
                        lit == 4 -> Triple("0.00", "GO", p.green)
                        green != null -> Triple("0.00", "STAGED", p.amber)
                        slip?.quarter != null -> Triple(Fmt.seconds(slip.quarter), "1/4 MILE", p.label)
                        slip?.eighth != null -> Triple(Fmt.seconds(slip.eighth), "1/8 MILE", p.label)
                        perf.phase == PerfTimer.Phase.ARMED -> Triple("0.00", "READY", p.green)
                        else -> Triple("0.00", "STOP TO ARM", p.label)
                    }
                    Numeric(time, min(fitNumber("88.88", null, sideW, hU * 0.22f), 74f), color = if (running) p.text else p.textDim)
                    VSpace(3f)
                    DText(word, min((hU * 0.06f).coerceIn(13f, 20f), sideW / (word.length * 0.62f)).coerceAtLeast(11f), color = color, weight = FontWeight.Bold, tracking = 0.04f)
                }
                Paper(ctx, slip, number, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

/** The lights: two small ones for staged, three ambers, green, and red for going early. [lit] as [StartLights.lit]; -1 is off. */
@Composable
private fun Lights(lit: Int, foul: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier) {
        val rows = 5.7f
        val pitch = size.height / rows
        val r = min(pitch * 0.4f, size.width * 0.3f)
        val x = r * 1.7f
        fun bulb(cx: Float, cy: Float, radius: Float, color: Color, on: Boolean) {
            if (on) {
                drawCircle(color, radius * 1.75f, Offset(cx, cy), alpha = 0.16f)
                drawCircle(color, radius * 1.35f, Offset(cx, cy), alpha = 0.24f)
            }
            drawCircle(if (on) color else lerp(p.ledOff, color, 0.16f), radius, Offset(cx, cy))
            if (on) drawCircle(Color.White, radius * 0.4f, Offset(cx - radius * 0.25f, cy - radius * 0.25f), alpha = 0.35f)
        }
        val small = r * 0.42f
        for (side in -1..1 step 2) bulb(x + side * r * 0.62f, pitch * 0.4f, small, p.amber, lit >= 0)
        for (i in 1..3) bulb(x, pitch * (0.35f + i), r, p.amber, lit == i)
        bulb(x, pitch * 4.35f, r, p.green, lit == 4 && !foul)
        bulb(x, pitch * 5.25f, r * 0.8f, p.red, foul)
    }
}

/** The slip itself: thermal paper with a torn edge, NEW BEST stamped across it when it is one. */
@Composable
private fun Paper(ctx: WidgetContext, slip: TimeSlip?, number: Int, modifier: Modifier) {
    val p = LocalPalette.current
    val light = p.lightLevel()
    val paper = Color(0xFFF3ECD9).dimmed(light)
    val ink = Color(0xFF2C2620)
    val faint = lerp(paper, ink, 0.3f)
    val units = ctx.units
    val reaction = slip?.reactionMs
    fun mph(v: Double?) = v?.let { "%.1f".format(Locale.US, if (units == UnitSystem.IMPERIAL) it * MPS_TO_MPH else it * MPS_TO_KMH) }
    val lines = listOf(
        // From GPS alone the start is only good to a tenth, so that's all it shows.
        SlipLine("R/T", reaction?.let { (if (it < 0) "-" else "") + (if (slip.sharp) "%.2f" else "%.1f").format(Locale.US, abs(it) / 1000.0) }, red = reaction != null && reaction < 0),
        SlipLine("60 FT", slip?.sixtyFt?.let { Fmt.seconds(it) }),
        SlipLine("330 FT", slip?.threeThirtyFt?.let { Fmt.seconds(it) }),
        SlipLine("1/8 MI", slip?.eighth?.let { Fmt.seconds(it) }),
        SlipLine(" ${Fmt.speedUnit(units)}", mph(slip?.eighthMps)),
        SlipLine("1000 FT", slip?.thousandFt?.let { Fmt.seconds(it) }),
        SlipLine("1/4 MI", slip?.quarter?.let { Fmt.seconds(it) }),
        SlipLine(" ${Fmt.speedUnit(units)}", mph(slip?.quarterMps)),
    )
    val best = slip != null && when {
        slip.quarter != null -> ctx.perf.best[PerfKind.QUARTER_MILE]?.timeMs == slip.quarter
        slip.eighth != null -> ctx.perf.best[PerfKind.EIGHTH_MILE]?.timeMs == slip.eighth
        else -> false
    }
    BoxWithConstraints(
        modifier.drawBehind {
            // Torn off along its bottom edge.
            val tooth = size.width / TEETH
            val deep = tooth * 0.5f
            drawPath(Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width, size.height - deep)
                for (i in 1..2 * TEETH) lineTo(size.width - i * tooth / 2, if (i % 2 == 1) size.height else size.height - deep)
                close()
            }, paper)
        }.padding(start = 12.u, end = 12.u, top = 8.u, bottom = 14.u),
    ) {
        val d = LocalDims.current
        val hU = maxHeight.value / d.scale
        val wU = maxWidth.value / d.scale
        val rowH = hU / (lines.size + 1.15f)
        val size = min(rowH * 0.74f, wU / 13.2f / MONO_EM).coerceIn(10f, 34f)
        @Composable
        fun type(text: String, color: Color, align: TextAlign = TextAlign.Start, m: Modifier = Modifier) = BasicText(
            text, m, TextStyle(color = color, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = d.sp(size), textAlign = align), maxLines = 1, softWrap = false,
        )
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.height((rowH * 1.15f).u).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                type(if (number > 0) "RUN $number" else "NO RUNS", ink, m = Modifier.weight(1f))
                type(if (slip != null && slip.utcMs > 0) SLIP_DAY.format(Date(slip.utcMs)).uppercase(Locale.US) else "", ink)
            }
            Box(Modifier.fillMaxWidth().height(1.5f.u).background(faint))
            for (l in lines) Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                type(l.name, if (l.value == null) faint else ink, m = Modifier.weight(1f))
                type(l.value ?: "-----", if (l.value == null) faint else if (l.red) STAMP.dimmed(light) else ink, TextAlign.End)
            }
        }
        if (best) {
            val stamp = STAMP.dimmed(light).copy(alpha = 0.82f)
            val word = (wU / 7.2f).coerceIn(15f, 40f)
            Box(Modifier.align(Alignment.Center).rotate(-9f).border((word * 0.1f).u, stamp).padding(horizontal = (word * 0.35f).u, vertical = (word * 0.12f).u)) {
                DText("NEW BEST", word, color = stamp, weight = FontWeight.ExtraBold, tracking = 0.05f)
            }
        }
    }
}

private val STAMP = Color(0xFFC42626)
private const val TEETH = 15

/** How wide a character of the slip's typeface is, for a size of 1. */
private const val MONO_EM = 0.6f

// --------------------------------------------------------------------------------- speed alarm

/**
 * Tells you when you go over a speed you've set, out loud (unless VOICE CALLOUTS is off) and by turning the
 * panel red. The alarm is on for as long as one of your pages has this widget.
 */
@Composable
internal fun SpeedAlarmWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val limit = ctx.speedAlarmMps
    val over = ctx.state.speedMps > limit
    Tile(modifier.then(if (over) Modifier.border(3.u, p.red, tileShape()) else Modifier), label = "SPEED ALARM", scene = if (over) ({ drawRect(p.red, alpha = 0.22f) }) else null) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val unit = Fmt.speedUnit(ctx.units)
            val number: @Composable (Float, Float, Modifier) -> Unit = { w, h, m ->
                val size = lineBox().capNumber(fitNumber("188", unit, w, h), h, 0f)
                Row(m, Arrangement.Center, Alignment.Bottom) {
                    Numeric(Fmt.speed(limit, ctx.units).toString(), size, color = if (over) p.red else p.text)
                    HSpace(max(4f, size * 0.05f))
                    DText(unit, max(13f, size * 0.24f), Modifier.padding(bottom = (size * 0.08f).u), p.label, FontWeight.SemiBold, tracking = 0.08f)
                }
            }
            if (wU >= hU * 1.9f) {
                // Side by side: down, the limit, up.
                val b = min(hU, wU * 0.22f).coerceIn(56f, 130f)
                Row(Modifier.fillMaxSize(), Arrangement.spacedBy(8.u), Alignment.CenterVertically) {
                    StepButton("−", b * 0.6f, Modifier.width(b.u).height(min(hU, b).u)) { ctx.actions.stepSpeedAlarm(false) }
                    number(wU - 2 * b - 16f, hU, Modifier.weight(1f))
                    StepButton("+", b * 0.6f, Modifier.width(b.u).height(min(hU, b).u)) { ctx.actions.stepSpeedAlarm(true) }
                }
            } else {
                val b = (hU * 0.34f).coerceIn(52f, 110f)
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { number(wU, hU - b - 8f, Modifier) }
                    VSpace(8f)
                    Row(Modifier.height(b.u).fillMaxWidth(), Arrangement.spacedBy(8.u)) {
                        StepButton("−", b * 0.6f, Modifier.weight(1f).fillMaxHeight()) { ctx.actions.stepSpeedAlarm(false) }
                        StepButton("+", b * 0.6f, Modifier.weight(1f).fillMaxHeight()) { ctx.actions.stepSpeedAlarm(true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepButton(sign: String, size: Float, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = controlShape()
    Box(modifier.clip(shape).background(p.tileHi).border(1.u, p.tileBorder, shape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        DText(sign, size, color = p.accent, weight = FontWeight.Bold)
    }
}

// ---------------------------------------------------------------------------------- break time

/**
 * How long you've been driving since you last stood still for ten minutes. At two hours it turns amber and says
 * so out loud (unless VOICE CALLOUTS is off), and again every half hour.
 */
@Composable
internal fun BreakTimeWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val since = ctx.state.drivingSinceMs
    val clock = ctx.clock.collectAsStateWithLifecycle()
    val minutes by remember(since) { derivedStateOf { if (since == null) 0L else (clock.value - since).coerceAtLeast(0) / 60_000 } }
    val due = minutes * 60_000 >= BreakTimer.DUE_MS
    BoxWithConstraints(modifier) {
        val tall = maxHeight.value / LocalDims.current.scale >= 170f
        ValueTile(
            "SINCE A BREAK", Fmt.hours(minutes * 60_000), "HRS", Modifier.fillMaxSize(), valueColor = if (due) p.amber else p.text, fitAs = "8:88",
            sub = if (!tall) null else if (due) "TIME FOR A BREAK" else "BREAK AT ${Fmt.hours(BreakTimer.DUE_MS)}",
            footer = if (!tall) null else ({ ShareBar((minutes * 60_000.0 / BreakTimer.DUE_MS).coerceIn(0.0, 1.0), Modifier.fillMaxWidth().height(8.u)) }),
        )
    }
}
