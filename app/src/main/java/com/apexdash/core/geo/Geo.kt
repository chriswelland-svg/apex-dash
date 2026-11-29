package com.apexdash.core.geo

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

const val EARTH_RADIUS_M = 6_371_008.8

data class Vec2(val x: Double, val y: Double) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Double) = Vec2(x * k, y * k)
    infix fun dot(o: Vec2) = x * o.x + y * o.y
    infix fun cross(o: Vec2) = x * o.y - y * o.x
    val length: Double get() = hypot(x, y)
    fun normalized(): Vec2 = length.let { if (it < 1e-12) ZERO else Vec2(x / it, y / it) }

    companion object {
        val ZERO = Vec2(0.0, 0.0)

        /** Unit vector for a compass bearing (0 = north, 90 = east) in the local east/north frame. */
        fun ofBearing(deg: Double): Vec2 {
            val r = Math.toRadians(deg)
            return Vec2(sin(r), cos(r))
        }
    }
}

fun Vec2.bearingDeg(): Double = normalizeDeg(Math.toDegrees(atan2(x, y)))

fun normalizeDeg(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0

/** Signed smallest difference b - a in degrees, in (-180, 180]. Positive = clockwise (right turn). */
fun angleDiffDeg(a: Double, b: Double): Double {
    var d = (b - a) % 360.0
    if (d > 180.0) d -= 360.0
    if (d <= -180.0) d += 360.0
    return d
}

fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dp = p2 - p1
    val dl = Math.toRadians(lon2 - lon1)
    val a = sin(dp / 2).let { it * it } + cos(p1) * cos(p2) * sin(dl / 2).let { it * it }
    return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dl = Math.toRadians(lon2 - lon1)
    val y = sin(dl) * cos(p2)
    val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
    return normalizeDeg(Math.toDegrees(atan2(y, x)))
}

/**
 * Flat local east/north projection around an origin. Over a race track or a city
 * (a few km) the error is far below GPS noise, and it makes all the geometry simple.
 */
class LocalProjection(val lat0: Double, val lon0: Double) {
    private val cosLat0 = cos(Math.toRadians(lat0))

    fun toLocal(lat: Double, lon: Double): Vec2 = Vec2(
        Math.toRadians(lon - lon0) * EARTH_RADIUS_M * cosLat0,
        Math.toRadians(lat - lat0) * EARTH_RADIUS_M,
    )

    fun toLatLon(p: Vec2): Pair<Double, Double> = Pair(
        lat0 + Math.toDegrees(p.y / EARTH_RADIUS_M),
        lon0 + Math.toDegrees(p.x / (EARTH_RADIUS_M * cosLat0)),
    )
}

/**
 * Intersection of the movement segment p→q with the gate segment a→b.
 * Returns the fraction along p→q (0..1) where the crossing happens, or null.
 */
fun segmentIntersection(p: Vec2, q: Vec2, a: Vec2, b: Vec2): Double? {
    val r = q - p
    val s = b - a
    val denom = r cross s
    if (kotlin.math.abs(denom) < 1e-12) return null // parallel
    val ap = a - p
    val t = (ap cross s) / denom
    val u = (ap cross r) / denom
    return if (t in 0.0..1.0 && u in 0.0..1.0) t else null
}

/** Projects point p onto segment a→b. Returns (fraction 0..1, distance from p to the projection). */
fun projectOnSegment(p: Vec2, a: Vec2, b: Vec2): Pair<Double, Double> {
    val ab = b - a
    val len2 = ab dot ab
    val t = if (len2 < 1e-12) 0.0 else (((p - a) dot ab) / len2).coerceIn(0.0, 1.0)
    val proj = a + ab * t
    return Pair(t, (p - proj).length)
}

const val DEG_TO_RAD = PI / 180.0
