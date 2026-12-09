package com.apexdash.core.road

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

enum class BendShape { EVEN, TIGHTENS, OPENS }

/** A bend in a remembered road. [startM] and [endM] are distances along it. */
data class Bend(
    val startM: Double,
    val endM: Double,
    val right: Boolean,
    /** How tight, as in rally pace notes: 1 is a hairpin or a square turn, 6 is barely a bend. */
    val grade: Int,
    /** How far it turns you, in degrees. */
    val angleDeg: Double,
    /** The radius it drives like: its tightest part, less what you gain by using your lane's width. */
    val radiusM: Double,
    val shape: BendShape = BendShape.EVEN,
) {
    /** A tight one that all but turns you round. */
    val hairpin: Boolean get() = grade == 1 && angleDeg >= HAIRPIN_DEG

    /** A tight one that doesn't: a junction, or a right-angle corner. */
    val square: Boolean get() = grade == 1 && !hairpin

    val long: Boolean get() = endM - startM >= LONG_M

    private companion object {
        const val HAIRPIN_DEG = 130.0
        const val LONG_M = 150.0
    }
}

/**
 * Finds and grades the bends in a stretch of road, given its heading every [STEP_M] metres. The
 * grades are set by how fast each bend can comfortably be taken (about a third of a G), so going
 * down a number means much the same thing wherever you are on the scale: a 2 is a 20 to 25 mph
 * bend, a 4 about 40 and a 6 about 70.
 */
object BendFinder {
    const val STEP_M = 5.0

    /** A bend is graded by the first of these (metres) its radius is under. */
    private val GRADES = doubleArrayOf(20.0, 40.0, 70.0, 115.0, 190.0, 350.0)

    /** Curving more than this (1 / radius) starts a bend, and less than this ends it. */
    private const val ON = 1.0 / 450
    private const val OFF = 1.0 / 900

    /** Two bends the same way with less straight than this between them are one. */
    private const val JOIN_M = 20.0
    private const val MIN_ANGLE_DEG = 10.0

    /** A bend shorter than this is over before it could tighten. */
    private const val MIN_SHAPED_M = 45.0

    /** How much of a lane's width there is to straighten a bend with. */
    private const val ROOM_M = 1.5

    fun gradeOf(radiusM: Double): Int? = GRADES.indexOfFirst { radiusM < it }.takeIf { it >= 0 }?.plus(1)

    /** [heading] in radians, running on past a full turn; its first value is [fromM] along the road. */
    fun find(fromM: Double, heading: FloatArray): List<Bend> {
        val n = heading.size
        if (n < 4) return emptyList()
        // How sharply the road curves at each step, right positive.
        val k = DoubleArray(n) { i ->
            val a = max(0, i - 1)
            val b = min(n - 1, i + 1)
            (heading[b] - heading[a]) / ((b - a) * STEP_M)
        }
        class Run(var from: Int, var to: Int, val right: Boolean)
        val runs = ArrayList<Run>()
        var i = 0
        while (i < n) {
            if (abs(k[i]) < OFF) {
                i++
                continue
            }
            val right = k[i] > 0
            val from = i
            var sharpest = 0.0
            while (i < n && abs(k[i]) >= OFF && k[i] > 0 == right) sharpest = max(sharpest, abs(k[i++]))
            if (sharpest < ON) continue
            val before = runs.lastOrNull()
            if (before != null && before.right == right && (from - before.to) * STEP_M < JOIN_M) before.to = i - 1
            else runs += Run(from, i - 1, right)
        }
        return runs.mapNotNull { r -> bend(fromM, k, r.from, r.to, r.right) }
    }

    private fun bend(fromM: Double, k: DoubleArray, from: Int, to: Int, right: Boolean): Bend? {
        var angle = 0.0
        for (i in from..to) angle += abs(k[i]) * STEP_M
        if (Math.toDegrees(angle) < MIN_ANGLE_DEG) return null
        val tightest = sharpest(k, from, to)
        val radius = drivesLike(tightest, angle)
        val grade = gradeOf(radius) ?: return null
        // It starts where you'd turn in, not at the first hint of a curve.
        val turnIn = max(OFF, 0.25 * tightest)
        var a = from
        var b = to
        while (a < b && abs(k[a]) < turnIn) a++
        while (b > a && abs(k[b]) < turnIn) b--
        var shape = BendShape.EVEN
        if ((b - a) * STEP_M >= MIN_SHAPED_M) {
            val third = (b - a) / 3
            val entry = sharpest(k, a, a + third)
            val exit = sharpest(k, b - third, b)
            val entryGrade = gradeOf(drivesLike(entry, angle)) ?: 7
            val exitGrade = gradeOf(drivesLike(exit, angle)) ?: 7
            if (exit > entry * 1.3 && exitGrade < entryGrade) shape = BendShape.TIGHTENS
            if (entry > exit * 1.3 && entryGrade < exitGrade) shape = BendShape.OPENS
        }
        return Bend(fromM + a * STEP_M, fromM + b * STEP_M, right, grade, Math.toDegrees(angle), radius, shape)
    }

    /** The sharpest 15 m between two steps. */
    private fun sharpest(k: DoubleArray, from: Int, to: Int): Double {
        var most = 0.0
        for (i in from..to) {
            val a = max(from, i - 1)
            val b = min(to, i + 1)
            var sum = 0.0
            for (j in a..b) sum += abs(k[j])
            most = max(most, sum / (b - a + 1))
        }
        return most
    }

    /** A slight bend can be straightened out within your lane; a hairpin can't. */
    private fun drivesLike(curve: Double, angle: Double): Double {
        val c = cos(min(angle, PI) / 2)
        return 1 / max(curve, 1e-6) + ROOM_M * c / max(1 - c, 1e-6)
    }
}
