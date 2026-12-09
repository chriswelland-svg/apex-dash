package com.apexdash.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.apexdash.core.Fmt
import com.apexdash.core.gforce.CornerTrace
import com.apexdash.core.gforce.HeldG
import com.apexdash.core.model.GSource
import com.apexdash.core.motion.Glide
import com.apexdash.core.motion.Spring
import com.apexdash.core.physics.CupInfo
import com.apexdash.core.physics.WaterCup
import com.apexdash.ui.components.GlowPen
import com.apexdash.ui.components.Tile
import com.apexdash.ui.components.VSpace
import com.apexdash.ui.components.dashStyle
import com.apexdash.ui.components.dialFace
import com.apexdash.ui.components.eachFrame
import com.apexdash.ui.components.rememberMotion
import com.apexdash.ui.theme.LocalDims
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.TileStyle
import com.apexdash.ui.theme.u
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// -------------------------------------------------------------------------------------- held G

/**
 * The most G you've kept up, against how long you kept it up for: this drive (filled in), your best
 * ever from saved drives (dotted, in purple) and what you've held up to this moment (the thin line).
 * It leads with three seconds, about as long as a proper corner.
 */
@Composable
internal fun HeldGWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val s = ctx.state
    val held = s.held
    val ever = ctx.records?.held
    val sweep = LocalIgnition.current.level
    val today = held.best[HeldG.HEADLINE]
    val best = ever?.get(HeldG.HEADLINE) ?: 0f
    // The demo drive can't beat a real record.
    val beaten = best > 0.05f && today > best + 0.005f && (!s.demo || ctx.records?.demo == true)
    val measurer = rememberTextMeasurer()
    val style = dashStyle(15f, p.label, FontWeight.SemiBold)
    val lead = dashStyle(15f, p.text, FontWeight.Bold)
    val seconds = remember(style, lead) { listOf(1, 2, 3, 5, 10).map { it to measurer.measure(it.toString(), if (it == 3) lead else style) } }
    val pen = remember { GlowPen() }
    val unit = 1.u
    Tile(modifier, label = "HELD G", labelRight = if (best > 0.05f) "BEST ${Fmt.g(best.toDouble())}" else null, labelRightColor = p.purple) {
        PictureGauge(
            Fmt.g(max(today, sweep * 1.2f).toDouble()), "G", if (beaten) "NEW BEST" else "3 SECONDS", if (beaten) p.purple else p.accent, shape = 1.75f,
        ) {
            val u = unit.toPx()
            val numbers = size.width >= 170 * u && size.height >= 96 * u
            val left = if (numbers) 38 * u else 3 * u
            val right = size.width - 9 * u
            val top = 7 * u
            val bottom = size.height - (if (numbers) 24 * u else 4 * u)
            val most = max(held.best[0], ever?.get(0) ?: 0f)
            val full = floatArrayOf(0.6f, 1f, 1.4f).firstOrNull { most < it * 0.94f } ?: 1.8f
            val every = if (full < 0.7f) 0.2f else if (full < 1.1f) 0.25f else 0.5f
            fun x(sec: Float) = left + ln(sec) / ln(10f) * (right - left)
            fun y(g: Float) = bottom - (g / full).coerceIn(0f, 1f) * (bottom - top)

            var g = every
            while (g < full + 0.01f) {
                drawLine(p.faint, Offset(left, y(g)), Offset(right, y(g)), 1.2f * u)
                if (numbers) {
                    val m = measurer.measure(Fmt.g(g.toDouble()).removePrefix("0"), style)
                    drawText(m, topLeft = Offset(left - 7 * u - m.size.width, y(g) - m.size.height / 2f))
                }
                g += every
            }
            for ((sec, text) in seconds) {
                drawLine(p.faint, Offset(x(sec.toFloat()), top), Offset(x(sec.toFloat()), bottom), (if (sec == 3) 2f else 1.2f) * u)
                if (numbers) drawText(text, topLeft = Offset(min(x(sec.toFloat()) - text.size.width / 2f, size.width - text.size.width), bottom + 5 * u))
            }
            drawLine(p.label, Offset(left, bottom), Offset(right, bottom), 1.6f * u, alpha = 0.6f)

            val n = HeldG.SECONDS.size
            fun shown(i: Int) = max(held.best[i], sweep * full * (0.97f - 0.045f * i))
            if (shown(0) > 0.02f) {
                val area = Path().apply {
                    moveTo(left, bottom)
                    for (i in 0 until n) lineTo(x(HeldG.SECONDS[i]), y(shown(i)))
                    lineTo(right, bottom)
                    close()
                }
                drawPath(area, p.accent, alpha = 0.16f)
                pen.lines(this, joined(n) { x(HeldG.SECONDS[it]) to y(shown(it)) }, (n - 1) * 4, p.accent, 3 * u)
            }
            if (ever != null && ever[0] > 0.02f) {
                val line = Path().apply { for (i in 0 until n) if (i == 0) moveTo(x(HeldG.SECONDS[i]), y(ever[i])) else lineTo(x(HeldG.SECONDS[i]), y(ever[i])) }
                drawPath(line, p.purple, style = Stroke(3 * u, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f * u, 7 * u))))
            }
            if (held.now[0] > 0.05f) pen.lines(this, joined(n) { x(HeldG.SECONDS[it]) to y(held.now[it]) }, (n - 1) * 4, p.text, 1.6f * u, 0.75f, glow = false)
            val at = Offset(x(3f), y(shown(HeldG.HEADLINE)))
            drawCircle(p.tile, 8 * u, at)
            drawCircle(if (beaten) p.purple else p.accent, 6.4f * u, at)
            drawCircle(p.text, 2.6f * u, at)
        }
    }
}

/** A line through [n] points, as the separate pieces [GlowPen] takes. */
private fun joined(n: Int, point: (Int) -> Pair<Float, Float>): FloatArray {
    val out = FloatArray(max(0, n - 1) * 4)
    for (i in 0 until n - 1) {
        val (x1, y1) = point(i)
        val (x2, y2) = point(i + 1)
        out[i * 4] = x1
        out[i * 4 + 1] = y1
        out[i * 4 + 2] = x2
        out[i * 4 + 3] = y2
    }
    return out
}

// -------------------------------------------------------------------------------- corner shape

/**
 * The path the G took through this corner (or the last), drawn on the friction circle as the G ball would
 * trace it: red on the brakes, amber through the turn, green on the way out. A good one is a smooth curve.
 * Beside it: the most cornering G, the time spent coasting, and how much of the braking was done while turning in.
 */
@Composable
internal fun CornerShapeWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val c = ctx.state.corner
    val (word, color) = when {
        c == null -> null to p.label
        c.right == null -> "BRAKING" to p.red
        else -> (if (c.right) "RIGHT" else "LEFT") to p.amber
    }
    val smooth = ctx.state.gSource == GSource.GPS
    Tile(modifier, label = "CORNER SHAPE", labelRight = word, labelRightColor = color) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val d = LocalDims.current
            val wU = maxWidth.value / d.scale
            val hU = maxHeight.value / d.scale
            val dial: @Composable (Modifier) -> Unit = { m -> key(c?.number) { ShapeDial(c, smooth, m) } }
            // The numbers beside the dial or under it, whichever leaves it bigger.
            val rowH = (hU * 0.24f).coerceIn(50f, 120f)
            val side = min(hU, wU - max(92f, wU * 0.3f) - 10f)
            if (side >= min(wU, hU - rowH - 6f)) {
                Row(Modifier.fillMaxSize(), Arrangement.spacedBy(10.u), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        for (i in 0..2) ShapeStat(i, c, Modifier.weight(if (i == 0) 1.35f else 1f).fillMaxWidth())
                    }
                    dial(Modifier.size(side.u))
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    dial(Modifier.weight(1f).fillMaxWidth())
                    VSpace(6f)
                    Row(Modifier.fillMaxWidth().height(rowH.u), Arrangement.spacedBy(10.u)) {
                        for (i in 0..2) ShapeStat(i, c, Modifier.weight(1f).fillMaxHeight(), top = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShapeStat(i: Int, c: CornerTrace?, modifier: Modifier, top: Boolean = false) {
    val cornering = c?.takeIf { it.right != null }
    when (i) {
        0 -> MiniStat("PEAK", cornering?.let { Fmt.g(it.peakG.toDouble()) } ?: "—", "G", modifier, fitAs = "0.00", top = top)
        1 -> MiniStat("COASTING", cornering?.let { "%.1f".format(java.util.Locale.US, it.coastS) } ?: "—", "S", modifier, fitAs = "0.00", top = top)
        else -> MiniStat("TRAIL BRAKE", cornering?.trail?.let { (it * 100).roundToInt().toString() } ?: "—", "%", modifier, fitAs = "0.00", top = top)
    }
}

/** [smooth] rounds off the path where GPS alone gave a point a second. */
@Composable
private fun ShapeDial(c: CornerTrace?, smooth: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val skin = LocalSkin.current
    val measurer = rememberTextMeasurer()
    val axis = dashStyle(14f, p.textDim, FontWeight.Bold, tracking = 0.12f)
    val ring = dashStyle(13f, p.label, FontWeight.SemiBold)
    val ign = LocalIgnition.current
    val path = remember { Path() }
    val unit = 1.u
    // The path grows along its way between readings instead of jumping.
    val grown by animateFloatAsState(c?.count?.toFloat() ?: 0f, tween(if (smooth) 900 else 70, easing = LinearEasing), label = "shape")
    val lat = remember(c, smooth) { c?.let { eased(it.lat, it.count, if (smooth) 6 else 1) } }
    val lon = remember(c, smooth) { c?.let { eased(it.lon, it.count, if (smooth) 6 else 1) } }
    Canvas(modifier) {
        val u = unit.toPx()
        val r = size.minDimension / 2f - 3 * u
        val mid = center
        val most = if ((c?.peakG ?: 0f) > 1.0f) 1.5f else 1.15f
        val k = r / most
        if (skin.tileStyle == TileStyle.BEVEL) {
            drawCircle(Brush.radialGradient(listOf(p.tileHi, p.tile), mid, r), r, mid)
            drawCircle(Brush.verticalGradient(listOf(p.bevelHi, p.bevelLo), mid.y - r, mid.y + r), r + u, mid, style = Stroke(3 * u))
        } else {
            dialFace(mid, r, p, skin.sunray)
        }
        for (g in floatArrayOf(0.5f, 1f)) drawCircle(p.faint, k * g, mid, style = Stroke(1.5f * u))
        drawLine(p.faint, Offset(mid.x - r, mid.y), Offset(mid.x + r, mid.y), u)
        drawLine(p.faint, Offset(mid.x, mid.y - r), Offset(mid.x, mid.y + r), u)
        if (r > 66 * u) {
            val brake = measurer.measure("BRAKE", axis)
            drawText(brake, topLeft = Offset(mid.x - brake.size.width / 2f, mid.y - r + 5 * u))
            val accel = measurer.measure("ACCEL", axis)
            drawText(accel, topLeft = Offset(mid.x - accel.size.width / 2f, mid.y + r - 5 * u - accel.size.height))
        }
        if (r > 96 * u) for (g in floatArrayOf(0.5f, 1f)) {
            val m = measurer.measure(if (g == 1f) "1.0" else "0.5", ring)
            drawText(m, topLeft = Offset(mid.x + k * g * 0.71f + 3 * u, mid.y - k * g * 0.71f - m.size.height))
        }
        if (ign.active) {
            // The start-up sweep sends the dot once round the dial, like the G ball's.
            val a = ign.phase * TURN
            val dot = mid + Offset(sin(a), -cos(a)) * (ign.level * r * 0.8f)
            drawCircle(p.accent, 0.22f * r * 0.5f, dot, alpha = 0.3f)
            drawCircle(p.accent, 0.075f * r, dot)
            return@Canvas
        }
        if (lat == null || lon == null) return@Canvas
        val n = grown.roundToInt().coerceIn(0, lat.size)
        if (n == 0) return@Canvas
        // As the G ball moves: the way you feel it, so braking is up and a left turn goes right.
        fun at(i: Int) = Offset(mid.x - k * lat[i].coerceIn(-most, most), mid.y + k * lon[i].coerceIn(-most, most))
        val width = (r * 0.035f).coerceIn(2.4f * u, 7 * u)
        fun color(g: Float) = if (g < 0) lerp(p.amber, p.red, (-g / 0.3f).coerceAtMost(1f)) else lerp(p.amber, p.green, (g / 0.2f).coerceAtMost(1f))
        fun piece(from: Int, to: Int): Path {
            path.rewind()
            at(from).let { path.moveTo(it.x, it.y) }
            for (j in from + 1..to) at(j).let { path.lineTo(it.x, it.y) }
            return path
        }
        // A few long pieces for the glow, so it runs on smoothly round a tight turn, and many short ones for the
        // line itself, so its colour blends.
        for ((pieces, glow) in listOf(7 to true, 40 to false)) {
            val run = max(2, n / pieces)
            var i = 0
            while (i < n - 1) {
                val end = min(n - 1, i + run)
                val c = color(lon[(i + end) / 2])
                if (glow) {
                    piece(i, end)
                    drawPath(path, c, 0.1f, Stroke(width * 5f, join = StrokeJoin.Round))
                    drawPath(path, c, 0.22f, Stroke(width * 2.4f, join = StrokeJoin.Round))
                } else {
                    drawPath(piece(i, end), c, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                i = end
            }
        }
        val dot = at(n - 1)
        val size = (r * 0.075f).coerceIn(5 * u, 13 * u)
        drawCircle(Color.Black.copy(alpha = 0.5f), size + 2 * u, dot)
        drawCircle(if (c!!.live) p.accent else p.label, size, dot)
        drawCircle(p.text, size * 0.4f, dot)
    }
}

/** Each value averaged with the [by] either side of it. */
private fun eased(v: FloatArray, n: Int, by: Int): FloatArray = FloatArray(n) { i ->
    val r = min(by, min(i, n - 1 - i))
    var sum = 0f
    for (j in i - r..i + r) sum += v[j]
    sum / (2 * r + 1)
}

// ----------------------------------------------------------------------------------- water cup

/**
 * A cup of water on the dash, the old test of a smooth driver. It leans with the G and swings past when the G
 * comes on suddenly, and that's what slops it over the rim (see [WaterCup]). REFILL starts again.
 */
@Composable
internal fun WaterCupWidget(ctx: WidgetContext, modifier: Modifier) {
    val p = LocalPalette.current
    val ride = rideOf(ctx.state)
    val cup = ctx.state.cup
    val scene = remember { CupScene(ride, cup) }
    val frame = rememberMotion { dt -> scene.step(ride, cup, dt) }
    val (word, color) = when {
        cup.spilling -> "SPILLING" to p.red
        cup.level <= 0f -> "EMPTY" to p.red
        cup.spills == 0 -> "NOT A DROP" to p.green
        else -> "${cup.spills} ${if (cup.spills == 1) "SPILL" else "SPILLS"}" to p.label
    }
    val full = cup.spills == 0 && cup.level >= 1f
    val unit = 1.u
    BoxWithConstraints(modifier) {
        // Beside the button there's only room for the whole name on a wider panel.
        val narrow = maxWidth.value / LocalDims.current.scale < 225f
        Tile(
            Modifier.fillMaxSize(), label = if (narrow && !full) "CUP" else "WATER CUP",
            labelRight = if (full) null else "REFILL", onLabelRight = if (full) null else ctx.actions.refillCup,
        ) {
            PictureGauge((cup.level * 100).roundToInt().toString(), "%", word, color, shape = 0.98f) {
                eachFrame(frame) { scene.draw(this, p, unit.toPx()) }
            }
        }
    }
}

private class CupScene(start: Ride, cup: CupInfo) {
    private val lat = Glide(start.lat)
    private val lon = Glide(start.lon)
    private val speed = Glide(start.speed)
    private val level = Glide(cup.level)
    private val side = Spring(WaterCup.STIFF.toFloat(), WaterCup.DAMP.toFloat()).apply { settle(start.lat) }
    private val fore = Spring(WaterCup.STIFF.toFloat(), WaterCup.DAMP.toFloat()).apply { settle(start.lon) }
    private var t = 1f

    /** Drops in the air: place and speed, in cup heights, and size. Size 0 is a free slot. */
    private val drops = FloatArray(DROPS * 5)
    private var nextDrop = 0
    private var owed = 0f
    private val random = Random(3)
    private val glass = Path()
    private val water = Path()
    private val pen = GlowPen()
    private val edge = FloatArray(COLUMNS * 4)
    private var falling = false

    init {
        step(start, cup, 0f)
    }

    /** How far it leans, as a share of what it takes to reach the rim: the same sums [WaterCup] does. */
    private fun lean(x: Float, g: Float) =
        (x - (1 - WaterCup.STEADY.toFloat()) * g) / (WaterCup.ROOM_G + WaterCup.MORE_ROOM_G * (1 - level.value)).toFloat()

    fun step(r: Ride, cup: CupInfo, dt: Float): Boolean {
        lat.step(r.lat, dt, r.gSpan)
        lon.step(r.lon, dt, r.gSpan)
        val v = speed.step(r.speed, dt, r.speedSpan)
        level.step(cup.level, dt, if (cup.level > level.value) 0.6f else r.gSpan)
        side.step(lat.value + r.sweep * 0.7f * sin(r.sweepPhase * 2 * TURN), dt)
        fore.step(lon.value, dt)
        if (cup.spilling && level.value > 0.02f) {
            owed += dt * 34f
            while (owed >= 1f) {
                owed -= 1f
                val left = side.x > 0 // a right turn throws it left
                val o = nextDrop * 5
                nextDrop = (nextDrop + 1) % DROPS
                val out = if (left) -1 else 1
                drops[o] = out * RIM * (1.02f + 0.05f * random.nextFloat())
                drops[o + 1] = 0f
                drops[o + 2] = out * (0.25f + 0.55f * random.nextFloat())
                drops[o + 3] = -0.35f - 0.45f * random.nextFloat()
                drops[o + 4] = 0.010f + 0.016f * random.nextFloat()
            }
        }
        falling = false
        for (i in 0 until DROPS) {
            val o = i * 5
            if (drops[o + 4] <= 0f) continue
            drops[o] += drops[o + 2] * dt
            drops[o + 1] += drops[o + 3] * dt
            drops[o + 3] += 3.2f * dt
            if (drops[o + 1] > 1.05f) drops[o + 4] = 0f else falling = true
        }
        val moving = v > 0f || r.sweep > 0f || falling || abs(side.v) > 0.004f || abs(fore.v) > 0.004f || !lat.settled || !lon.settled || !level.settled
        if (moving) t += dt
        return moving
    }

    fun draw(scope: DrawScope, p: Palette, u: Float) = with(scope) {
        val h = min(size.height * 0.87f, size.width * 0.96f / (2 * RIM) * 0.86f)
        val top = (size.height - h) * 0.72f
        val mid = size.width / 2
        val floor = top + h
        val line = (h * 0.018f).coerceIn(1.6f * u, 4.2f * u)
        fun wall(y: Float) = h * (RIM + (BASE - RIM) * ((y - top) / h)) // how far the side is from the middle at this height

        val still = floor - h * FILL * level.value
        val reach = still - top
        val ripple = h * (0.004f * min(1f, speed.value / 4f) + min(0.03f, (abs(side.v) + abs(fore.v)) * 0.008f))
        val slope = lean(side.x, lat.value).coerceIn(-1.25f, 1.25f) * reach / (h * RIM)
        val lift = lean(fore.x, lon.value).coerceIn(-1f, 1f) * reach * 0.42f
        fun surface(x: Float) = (still + lift + slope * x + ripple * (sin(x / h * 14f + t * 6f) + 0.5f * sin(x / h * 25f - t * 4.3f))).coerceIn(top - h * 0.02f, floor)

        glass.rewind()
        glass.moveTo(mid - h * RIM, top)
        glass.lineTo(mid - h * BASE, floor)
        glass.lineTo(mid + h * BASE, floor)
        glass.lineTo(mid + h * RIM, top)
        glass.close()
        drawPath(glass, p.text, alpha = 0.05f)
        if (level.value > 0.004f) clipPath(glass) {
            water.rewind()
            water.moveTo(mid - h * RIM, floor)
            for (i in 0..COLUMNS) {
                val x = h * RIM * (2f * i / COLUMNS - 1f)
                water.lineTo(mid + x, surface(x))
            }
            water.lineTo(mid + h * RIM, floor)
            water.close()
            drawPath(water, Brush.verticalGradient(listOf(lerp(p.blue, p.text, 0.12f), lerp(p.blue, p.tile, 0.55f)), still - h * 0.1f, floor))
            for (i in 0 until COLUMNS) {
                val x1 = h * RIM * (2f * i / COLUMNS - 1f)
                val x2 = h * RIM * (2f * (i + 1) / COLUMNS - 1f)
                edge[i * 4] = mid + x1
                edge[i * 4 + 1] = surface(x1)
                edge[i * 4 + 2] = mid + x2
                edge[i * 4 + 3] = surface(x2)
            }
            pen.lines(this, edge, edge.size, lerp(p.blue, p.text, 0.6f), line)
        }
        // The glass over it: its sides and base, and where it catches the light.
        glass.rewind()
        glass.moveTo(mid - h * RIM, top)
        glass.lineTo(mid - h * BASE, floor)
        glass.lineTo(mid + h * BASE, floor)
        glass.lineTo(mid + h * RIM, top)
        drawPath(glass, p.label, 0.18f, Stroke(line * 4, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(glass, lerp(p.text, p.tile, 0.2f), style = Stroke(line * 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val y1 = top + h * 0.1f
        val y2 = top + h * 0.82f
        drawLine(p.text, Offset(mid - wall(y1) + h * 0.07f, y1), Offset(mid - wall(y2) + h * 0.07f, y2), h * 0.03f, StrokeCap.Round, alpha = 0.16f)
        if (falling) for (i in 0 until DROPS) {
            val o = i * 5
            if (drops[o + 4] > 0f) drawCircle(lerp(p.blue, p.text, 0.4f), drops[o + 4] * h, Offset(mid + drops[o] * h, top + drops[o + 1] * h))
        }
    }

    private companion object {
        const val COLUMNS = 30
        const val DROPS = 40

        /** Half the cup's width at its rim and its base, and how full it starts, in cup heights. */
        const val RIM = 0.40f
        const val BASE = 0.28f
        const val FILL = 0.80f
    }
}
