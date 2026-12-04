package com.apexdash.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.apexdash.core.Fmt
import com.apexdash.core.engine.MapModel
import com.apexdash.core.engine.PathView
import com.apexdash.core.engine.SectorCell
import com.apexdash.core.engine.SectorStatus
import com.apexdash.core.geo.Vec2
import com.apexdash.core.model.Zone
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.Palette
import com.apexdash.ui.theme.u
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** World (metres east/north) <-> screen transform, optionally rotated so the track fills a wide screen. */
class MapFit(
    private val scale: Float,
    private val cosT: Float,
    private val sinT: Float,
    private val cx: Float,
    private val cy: Float,
    private val mx: Float,
    private val my: Float,
) {
    val metersPerPx: Float get() = 1f / scale

    fun toScreen(x: Float, y: Float): Offset {
        val dx = x - mx
        val dy = y - my
        return Offset(cx + (dx * cosT - dy * sinT) * scale, cy - (dx * sinT + dy * cosT) * scale)
    }

    fun toWorld(o: Offset): Vec2 {
        val rx = (o.x - cx) / scale
        val ry = -(o.y - cy) / scale
        return Vec2((rx * cosT + ry * sinT + mx).toDouble(), (-rx * sinT + ry * cosT + my).toDouble())
    }

    /** Screen-space direction of a compass heading. */
    fun direction(headingDeg: Double): Offset {
        val r = Math.toRadians(headingDeg)
        val dx = sin(r).toFloat()
        val dy = cos(r).toFloat()
        return Offset(dx * cosT - dy * sinT, -(dx * sinT + dy * cosT))
    }

    companion object {
        fun compute(
            views: List<PathView>, w: Float, h: Float, pad: Float, rotate: Boolean, minSpanM: Float = 150f,
            alongLongSide: Boolean = false,
        ): MapFit? {
            var n = 0
            var sx = 0.0
            var sy = 0.0
            for (v in views) for (i in 0 until v.count) { sx += v.xs[i]; sy += v.ys[i]; n++ }
            if (n == 0) return null
            val mx = (sx / n).toFloat()
            val my = (sy / n).toFloat()
            var theta = 0f
            if (rotate && n > 10) {
                var cxx = 0.0
                var cyy = 0.0
                var cxy = 0.0
                for (v in views) for (i in 0 until v.count) {
                    val dx = v.xs[i] - mx
                    val dy = v.ys[i] - my
                    cxx += dx * dx; cyy += dy * dy; cxy += dx * dy
                }
                theta = -(0.5 * atan2(2 * cxy, cxx - cyy)).toFloat()
                // That lays the long axis across; in a tall box, stand it up instead.
                if (alongLongSide && h > w) theta += (PI / 2).toFloat()
            }
            val c = cos(theta)
            val s = sin(theta)
            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (v in views) for (i in 0 until v.count) {
                val dx = v.xs[i] - mx
                val dy = v.ys[i] - my
                val rx = dx * c - dy * s
                val ry = dx * s + dy * c
                if (rx < minX) minX = rx
                if (rx > maxX) maxX = rx
                if (ry < minY) minY = ry
                if (ry > maxY) maxY = ry
            }
            val spanX = max(maxX - minX, minSpanM)
            val spanY = max(maxY - minY, minSpanM)
            val scale = minOf((w - 2 * pad) / spanX, (h - 2 * pad) / spanY)
            val midX = (minX + maxX) / 2
            val midY = (minY + maxY) / 2
            return MapFit(scale, c, s, w / 2 - midX * scale, h / 2 + midY * scale, mx, my)
        }
    }
}

private class FitHolder { var fit: MapFit? = null }

/** A labelled point on the map, e.g. a corner's number and its G at the apex. */
class MapMarker(val pos: Vec2, val title: String, val value: String?, val color: Color, val selected: Boolean = false)

/**
 * Live or replay track map: faint history, the reference (best) lap, the current line coloured by
 * braking / throttle / cornering, timing lines and the car. Tap to place a start/finish line.
 * For lap compare, [secondary] draws a second lap as a plain purple line and [ghost] its car;
 * [markers] label corners.
 */
@Composable
fun TrackMap(
    model: MapModel,
    modifier: Modifier = Modifier,
    rotateToFit: Boolean = model.reference != null,
    /** When rotating to fit, run the track's long axis along the box's long side (upright in a tall box). */
    alongLongSide: Boolean = false,
    highlight: IntRange? = null,
    cursor: Vec2? = null,
    onTap: ((Vec2, Double) -> Unit)? = null,
    secondary: IntRange? = null,
    ghost: Vec2? = null,
    markers: List<MapMarker> = emptyList(),
) {
    val p = LocalPalette.current
    val holder = remember { FitHolder() }
    val lineW = 6.u
    val thinW = 2.u
    val carR = 10.u
    val measurer = rememberTextMeasurer()
    val titleStyle = dashStyle(16f, p.text, FontWeight.Bold, tracking = 0.04f)
    val valueStyle = dashStyle(15f, p.text, FontWeight.SemiBold)
    val badgePad = 6.u
    val badgeOut = 26.u
    val tapModifier = if (onTap != null) {
        Modifier.pointerInput(onTap) {
            detectTapGestures { pos -> holder.fit?.let { f -> onTap(f.toWorld(pos), (f.metersPerPx * 48).toDouble()) } }
        }
    } else Modifier
    Canvas(modifier.then(tapModifier)) {
        val views = listOfNotNull(model.reference, model.history, model.path).filter { it.count > 0 }
        val fit = MapFit.compute(
            if (model.reference != null) listOfNotNull(model.reference, model.path) else views,
            size.width, size.height, pad = 28f * (lineW.toPx() / 5f), rotate = rotateToFit, alongLongSide = alongLongSide,
        ) ?: return@Canvas
        holder.fit = fit
        val lw = lineW.toPx()
        val tw = thinW.toPx()

        model.history?.let { drawMono(it, fit, tw, p.faint) }
        model.reference?.let { drawMono(it, fit, tw * 1.4f, p.textDim.copy(alpha = 0.28f)) }
        if (highlight != null) {
            drawMono(model.path, fit, tw, p.faint)
            if (secondary != null) drawMono(model.path, fit, lw * 1.6f, p.purple.copy(alpha = 0.45f), secondary)
            drawZones(model.path, fit, lw, p, highlight)
        } else {
            drawZones(model.path, fit, lw, p, null)
        }

        // Timing lines at a fixed on-screen size so they stay visible however far the map is zoomed out.
        model.gates.forEachIndexed { i, (a, b) ->
            val sa = fit.toScreen(a.x.toFloat(), a.y.toFloat())
            val sb = fit.toScreen(b.x.toFloat(), b.y.toFloat())
            val mid = (sa + sb) / 2f
            val dir = (sb - sa).let { d -> d / d.getDistance().coerceAtLeast(1e-3f) }
            val half = (if (i == 0) 13f else 9f) * tw
            val s0 = mid - dir * half
            val s1 = mid + dir * half
            drawLine(Color.Black.copy(alpha = 0.6f), s0, s1, (if (i == 0) 3.4f else 2.6f) * tw, StrokeCap.Round)
            drawLine(if (i == 0) p.text else p.purple, s0, s1, (if (i == 0) 2.2f else 1.6f) * tw, StrokeCap.Round)
        }

        // Corner labels, pushed out from the middle of the map so they sit beside the line.
        if (markers.isNotEmpty()) {
            val mid = Offset(size.width / 2f, size.height / 2f)
            val pad = badgePad.toPx()
            val dots = markers.map { fit.toScreen(it.pos.x.toFloat(), it.pos.y.toFloat()) }
            // Every corner's dot is an obstacle, so no label sits on top of another corner.
            val placed = ArrayList<Rect>(dots.map { Rect(it, tw * 4f) })
            val badges = markers.mapIndexed { i, m ->
                val s = dots[i]
                val out = (s - mid).let { d -> if (d.getDistance() < 1f) Offset(0f, -1f) else d / d.getDistance() }
                val title = measurer.measure(m.title, titleStyle.copy(color = m.color))
                val value = m.value?.let { measurer.measure(it, valueStyle) }
                val w = title.size.width + (value?.let { it.size.width + pad } ?: 0f) + 2 * pad
                val h = maxOf(title.size.height, value?.size?.height ?: 0) + pad
                // Outside the line first; further out, or inside, if that would cover another label.
                fun at(side: Float, reach: Float): Rect {
                    val centre = s + out * side * (badgeOut.toPx() * reach + w / 2.6f)
                    val l = (centre.x - w / 2f).coerceIn(0f, size.width - w)
                    val t = (centre.y - h / 2f).coerceIn(0f, size.height - h)
                    return Rect(l, t, l + w, t + h)
                }
                val tries = listOf(1f to 1f, 1f to 2.2f, -1f to 1f, 1f to 3.4f, -1f to 2.2f, 1f to 4.6f)
                val box = tries.map { (side, reach) -> at(side, reach) }.firstOrNull { r -> placed.none { it.overlaps(r) } } ?: at(1f, 1f)
                placed += box
                Triple(box, title, value)
            }
            // Lines and dots first, labels on top.
            markers.forEachIndexed { i, m ->
                drawLine(m.color.copy(alpha = 0.7f), dots[i], badges[i].first.center, tw)
                drawCircle(Color.Black.copy(alpha = 0.6f), tw * 3.4f, dots[i])
                drawCircle(m.color, tw * 2.4f, dots[i])
            }
            val corner = androidx.compose.ui.geometry.CornerRadius(pad * 0.7f)
            markers.forEachIndexed { i, m ->
                val (box, title, value) = badges[i]
                drawRoundRect(p.tile.copy(alpha = 0.92f), box.topLeft, box.size, corner)
                drawRoundRect(
                    m.color.copy(alpha = if (m.selected) 1f else 0.6f), box.topLeft, box.size, corner,
                    style = Stroke(if (m.selected) tw * 1.2f else tw * 0.6f),
                )
                drawText(title, topLeft = Offset(box.left + pad, box.top + (box.height - title.size.height) / 2f))
                if (value != null) drawText(value, topLeft = Offset(box.left + pad + title.size.width + pad, box.top + (box.height - value.size.height) / 2f))
            }
        }

        ghost?.let { gp ->
            val c = fit.toScreen(gp.x.toFloat(), gp.y.toFloat())
            val r = carR.toPx() * 0.85f
            drawCircle(Color.Black.copy(alpha = 0.55f), r * 1.35f, c)
            drawCircle(p.purple, r, c)
            drawCircle(p.text, r * 0.4f, c)
        }

        val carPos = cursor ?: model.car
        if (carPos != null) {
            val c = fit.toScreen(carPos.x.toFloat(), carPos.y.toFloat())
            val r = carR.toPx()
            model.carHeadingDeg?.takeIf { cursor == null }?.let { hdg ->
                val d = fit.direction(hdg)
                val perp = Offset(-d.y, d.x)
                val tip = c + d * (r * 2.3f)
                val tri = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(c.x + perp.x * r * 0.9f, c.y + perp.y * r * 0.9f)
                    lineTo(c.x - perp.x * r * 0.9f, c.y - perp.y * r * 0.9f)
                    close()
                }
                drawPath(tri, p.accent.copy(alpha = 0.85f))
            }
            drawCircle(Color.Black.copy(alpha = 0.55f), r * 1.35f, c)
            drawCircle(p.accent, r, c)
            drawCircle(p.text, r * 0.4f, c)
        }
    }
}

private fun DrawScope.drawMono(v: PathView, fit: MapFit, width: Float, color: Color, range: IntRange? = null) {
    val first = (range?.first ?: 0).coerceAtLeast(0)
    val end = (range?.last ?: (v.count - 1)).coerceAtMost(v.count - 1) + 1
    if (end - first < 2) return
    val step = max(1, (end - first) / 2500)
    val path = Path()
    var started = false
    var i = first
    while (i < end) {
        val o = fit.toScreen(v.xs[i], v.ys[i])
        if (!started) { path.moveTo(o.x, o.y); started = true } else path.lineTo(o.x, o.y)
        i = if (i + step >= end && i != end - 1) end - 1 else i + step
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Smoothed (midpoint quadratic) line, split into runs of the same zone colour. */
private fun DrawScope.drawZones(v: PathView, fit: MapFit, width: Float, p: Palette, range: IntRange?) {
    val first = (range?.first ?: 0).coerceAtLeast(0)
    val last = (range?.last ?: (v.count - 1)).coerceAtMost(v.count - 1)
    if (last - first < 1) return
    val step = max(1, (last - first) / 3000)
    val idx = ArrayList<Int>()
    var i = first
    while (i < last) { idx += i; i += step }
    idx += last
    val pts = idx.map { fit.toScreen(v.xs[it], v.ys[it]) }
    val zones = idx.map { Zone.of(v.zones[it].toInt()) }
    val stroke = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

    var path = Path()
    var zone = zones[0]
    path.moveTo(pts[0].x, pts[0].y)
    var cursor = (pts[0] + pts[1]) / 2f
    path.lineTo(cursor.x, cursor.y)
    for (k in 1 until pts.size - 1) {
        val z = zones[k]
        if (z != zone) {
            drawPath(path, p.zone(zone), style = stroke)
            path = Path().apply { moveTo(cursor.x, cursor.y) }
            zone = z
        }
        val mid = (pts[k] + pts[k + 1]) / 2f
        path.quadraticTo(pts[k].x, pts[k].y, mid.x, mid.y)
        cursor = mid
    }
    path.lineTo(pts.last().x, pts.last().y)
    drawPath(path, p.zone(zone), style = stroke)
}

/** S1 / S2 / S3 boxes, coloured like a timing screen: purple = best ever, green = session best, amber = slower. */
@Composable
fun SectorStrip(cells: List<SectorCell>, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(5.u)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.u)) {
        cells.forEachIndexed { i, c ->
            val base = when (c.status) {
                SectorStatus.ALL_TIME_BEST -> p.purple
                SectorStatus.SESSION_BEST -> p.green
                SectorStatus.SLOWER -> p.amber
                SectorStatus.NONE -> p.tileHi
            }
            val solid = c.status != SectorStatus.NONE && !c.fromLastLap
            val bg = if (c.fromLastLap && c.status != SectorStatus.NONE) base.copy(alpha = 0.22f) else base
            val fg = if (solid) Color(0xFF0B0D10) else p.text
            val labelFg = if (solid) Color(0xFF0B0D10).copy(alpha = 0.7f) else p.label
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(bg)
                    .border(if (c.live) 2.u else 1.u, if (c.live) p.accent else p.tileBorder, shape)
                    .padding(horizontal = 12.u, vertical = 8.u),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.Start,
            ) {
                DText("S${i + 1}", 16f, color = labelFg, weight = FontWeight.SemiBold, tracking = 0.12f)
                Numeric(c.timeMs?.let { Fmt.lapTime(it) } ?: if (c.live) "•••" else "—", 34f, color = fg)
            }
        }
    }
}
