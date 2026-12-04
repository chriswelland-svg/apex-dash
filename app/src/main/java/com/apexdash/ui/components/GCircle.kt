package com.apexdash.ui.components

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.apexdash.core.gforce.GCloud
import com.apexdash.core.gforce.GInfo
import com.apexdash.core.gforce.GStats
import com.apexdash.core.model.GVec
import com.apexdash.ui.theme.LocalIgnition
import com.apexdash.ui.theme.LocalPalette
import com.apexdash.ui.theme.LocalSkin
import com.apexdash.ui.theme.TileStyle
import com.apexdash.ui.theme.u
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Friction circle. The dot shows the force you feel, like a ball in a bowl: braking pushes it
 * up, accelerating down, a left turn pushes it right. The shaded outline is this drive's grip
 * shape (the most G reached in each direction); ticks mark the maxima on each axis and the tail
 * shows the last couple of seconds. [detailed] adds quarter-G rings, the cloud of every point
 * driven and axis labels (the G screen).
 */
@Composable
fun GCircle(
    g: GVec,
    trail: List<GVec>,
    info: GInfo,
    modifier: Modifier = Modifier,
    smoothMs: Int = 300,
    detailed: Boolean = false,
) {
    val p = LocalPalette.current
    val bevel = LocalSkin.current.tileStyle == TileStyle.BEVEL
    val sunray = LocalSkin.current.sunray
    val ign = LocalIgnition.current
    val measurer = rememberTextMeasurer()
    val ringStyle = dashStyle(if (detailed) 15f else 13f, p.label, FontWeight.SemiBold)
    val axisStyle = dashStyle(16f, p.textDim, FontWeight.Bold, tracking = 0.16f)
    val maxG = if (info.peak.combined > 1.15) 1.5f else 1.25f
    val ax by animateFloatAsState((-g.lat).toFloat(), tween(smoothMs, easing = LinearOutSlowInEasing), label = "gx")
    val ay by animateFloatAsState(g.lon.toFloat(), tween(smoothMs, easing = LinearOutSlowInEasing), label = "gy")
    val cloud = info.cloud
    val cloudPts = remember(cloud.lat, cloud.count, detailed) { if (detailed) cloudOffsets(cloud) else emptyList() }
    val swDp = 1.5f.u
    val dotDp = (if (detailed) 15f else 11f).u
    val cloudDotDp = 4f.u
    Canvas(modifier.aspectRatio(1f)) {
        val sw = swDp.toPx()
        val r = size.minDimension / 2f * (if (bevel) 0.90f else 0.94f)
        val c = center
        val k = r / maxG
        fun pt(lat: Float, lon: Float) = Offset(c.x - k * lat.coerceIn(-maxG, maxG), c.y + k * lon.coerceIn(-maxG, maxG))

        // Face.
        if (bevel) {
            drawCircle(Brush.radialGradient(listOf(p.tileHi, p.tile), c, r), r, c)
            drawCircle(
                Brush.verticalGradient(listOf(p.bevelHi, p.bevelLo), c.y - r, c.y + r),
                r + sw * 1.6f, c, style = Stroke(sw * 2.2f),
            )
            // Instrument ticks around the rim, longer every 30 degrees.
            for (deg in 0 until 360 step 10) {
                val a = Math.toRadians(deg.toDouble())
                val long = deg % 30 == 0
                val inner = r - (if (long) 9f else 5f) * sw
                val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
                drawLine(
                    if (long) p.textDim.copy(alpha = 0.8f) else p.label.copy(alpha = 0.5f),
                    c + dir * inner, c + dir * (r - sw), if (long) sw * 1.2f else sw * 0.8f,
                )
            }
        } else {
            dialFace(c, r, p, sunray)
        }

        // Rings and crosshair.
        val rings = if (detailed) floatArrayOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f) else floatArrayOf(0.5f, 1.0f)
        for (ring in rings) {
            if (ring > maxG - 0.01f) continue
            val major = ring == 0.5f || ring == 1.0f
            drawCircle(p.faint, k * ring, c, style = Stroke(if (major) sw else sw * 0.6f))
        }
        drawLine(p.faint, Offset(c.x - r, c.y), Offset(c.x + r, c.y), sw * 0.7f)
        drawLine(p.faint, Offset(c.x, c.y - r), Offset(c.x, c.y + r), sw * 0.7f)
        for (ring in floatArrayOf(0.5f, 1.0f)) {
            val m = measurer.measure(if (ring == 1.0f) "1.0" else "0.5", ringStyle)
            drawText(m, topLeft = Offset(c.x + k * ring * 0.71f + 4f, c.y - k * ring * 0.71f - m.size.height - 2f))
        }

        // Every point driven (G screen only), clipped to the dial.
        if (cloudPts.isNotEmpty()) {
            val dial = Path().apply { addOval(Rect(c, r)) }
            clipPath(dial) {
                withTransform({
                    translate(c.x, c.y)
                    scale(k, k, Offset.Zero)
                }) {
                    drawPoints(cloudPts, PointMode.Points, p.accent.copy(alpha = 0.16f), strokeWidth = cloudDotDp.toPx() / k, cap = StrokeCap.Round)
                }
            }
        }

        // Grip shape: the outline around the most G reached in every direction.
        val hull = gripOutline(info.envelope, maxG)
        if (hull.size >= 3) {
            val path = smoothClosed(hull.map { pt(it.x, it.y) })
            drawPath(path, p.accent.copy(alpha = if (detailed) 0.10f else 0.08f))
            drawPath(path, p.accent.copy(alpha = if (detailed) 0.8f else 0.55f), style = Stroke(sw * (if (detailed) 1.6f else 1.2f), join = StrokeJoin.Round))
        }

        // Maxima on each axis.
        val peak = info.peak
        val tick = 9f * sw
        fun peakTick(x: Float, y: Float, horizontal: Boolean) {
            if (horizontal) drawLine(p.accent, Offset(x - tick, y), Offset(x + tick, y), sw * 1.8f, StrokeCap.Round)
            else drawLine(p.accent, Offset(x, y - tick), Offset(x, y + tick), sw * 1.8f, StrokeCap.Round)
        }
        if (peak.brake > 0.05) peakTick(c.x, c.y - k * peak.brake.toFloat().coerceAtMost(maxG), true)
        if (peak.accel > 0.05) peakTick(c.x, c.y + k * peak.accel.toFloat().coerceAtMost(maxG), true)
        if (peak.left > 0.05) peakTick(c.x + k * peak.left.toFloat().coerceAtMost(maxG), c.y, false)
        if (peak.right > 0.05) peakTick(c.x - k * peak.right.toFloat().coerceAtMost(maxG), c.y, false)

        if (detailed) {
            val brake = measurer.measure("BRAKE", axisStyle)
            drawText(brake, topLeft = Offset(c.x + 10f, c.y - r + r * 0.07f))
            val accel = measurer.measure("ACCEL", axisStyle)
            drawText(accel, topLeft = Offset(c.x + 10f, c.y + r - r * 0.07f - accel.size.height))
        }

        // Tail.
        if (trail.size > 1) {
            for (i in 1 until trail.size) {
                val a = trail[i - 1]
                val b = trail[i]
                val alpha = (i.toFloat() / trail.size) * 0.55f
                drawLine(
                    p.accent.copy(alpha = alpha),
                    pt(a.lat.toFloat(), a.lon.toFloat()),
                    pt(b.lat.toFloat(), b.lon.toFloat()),
                    sw * 2.2f,
                    StrokeCap.Round,
                )
            }
        }

        // The dot (during the start-up sweep it runs once round the dial).
        var dot = Offset(c.x + ax.coerceIn(-maxG, maxG) * k, c.y + ay.coerceIn(-maxG, maxG) * k)
        if (ign.active) {
            val a = (ign.phase * 2 * PI).toFloat()
            val orbit = c + Offset(sin(a), -cos(a)) * (ign.level * maxG * 0.92f * k)
            dot = dot + (orbit - dot) * ign.level
        }
        val dr = dotDp.toPx()
        if (bevel) drawCircle(p.accent.copy(alpha = 0.22f), dr * 2f, dot)
        drawCircle(Color.Black.copy(alpha = 0.5f), dr + sw * 2, dot)
        drawCircle(p.accent, dr, dot)
        drawCircle(p.text, dr * 0.35f, dot)
    }
}

/** Cloud points in G units, already in screen orientation (x = felt sideways force, y = felt fore/aft). */
private fun cloudOffsets(cl: GCloud): List<Offset> {
    val n = cl.count
    if (n == 0) return emptyList()
    val stride = max(1, n / 2500)
    val out = ArrayList<Offset>(n / stride + 1)
    var i = 0
    while (i < n) {
        out += Offset(-cl.lat[i], cl.lon[i])
        i += stride
    }
    return out
}

/**
 * The grip shape as a convex outline (x = lat, y = lon, in g) around the most G reached in each
 * direction and the centre. Tyres grip in a roughly convex "friction ellipse", so the outline
 * reads as the envelope you've proven, without spikes from directions you've barely used.
 * Empty until at least six directions have been driven.
 */
internal fun gripOutline(env: FloatArray, maxG: Float): List<Offset> {
    if (env.count { it > 0f } < 6) return emptyList()
    val pts = ArrayList<Offset>(env.size + 1)
    pts += Offset.Zero
    for (i in env.indices) {
        if (env[i] <= 0f) continue
        val a = GStats.binAngle(i)
        val r = env[i].coerceAtMost(maxG)
        pts += Offset((r * cos(a)).toFloat(), (r * sin(a)).toFloat())
    }
    return convexHull(pts)
}

/** Andrew's monotone chain; counter-clockwise, no repeated end point. */
private fun convexHull(points: List<Offset>): List<Offset> {
    if (points.size < 3) return points
    val sorted = points.sortedWith(compareBy<Offset>({ it.x }, { it.y }))
    fun cross(o: Offset, a: Offset, b: Offset) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
    val lower = ArrayList<Offset>()
    for (p in sorted) {
        while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) lower.removeAt(lower.size - 1)
        lower += p
    }
    val upper = ArrayList<Offset>()
    for (p in sorted.asReversed()) {
        while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) upper.removeAt(upper.size - 1)
        upper += p
    }
    lower.removeAt(lower.size - 1)
    upper.removeAt(upper.size - 1)
    return lower + upper
}

/** A smooth closed curve through every point of [pts] (Catmull-Rom, slightly relaxed). */
internal fun smoothClosed(pts: List<Offset>, tension: Float = 0.85f): Path {
    val n = pts.size
    val path = Path()
    path.moveTo(pts[0].x, pts[0].y)
    for (i in 0 until n) {
        val p0 = pts[(i - 1 + n) % n]
        val p1 = pts[i]
        val p2 = pts[(i + 1) % n]
        val p3 = pts[(i + 2) % n]
        val c1 = p1 + (p2 - p0) * (tension / 6f)
        val c2 = p2 - (p3 - p1) * (tension / 6f)
        path.cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
    }
    path.close()
    return path
}
