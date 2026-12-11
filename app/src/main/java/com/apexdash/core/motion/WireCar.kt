package com.apexdash.core.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tan

/**
 * The weight on each tyre from the G on the car, 1 = standing still: cornering moves it to the
 * outside tyres, braking to the front, accelerating to the back. An estimate from a typical
 * saloon's height, track and wheelbase; the four always add up to the whole car.
 */
object TyreLoads {
    const val FRONT_LEFT = 0
    const val FRONT_RIGHT = 1
    const val REAR_LEFT = 2
    const val REAR_RIGHT = 3

    /** Centre of gravity height over half the track, and over half the wheelbase. */
    private const val PER_LAT_G = 0.71f
    private const val PER_LON_G = 0.42f

    /** [lat] is positive in a right turn, [lon] when speeding up. */
    fun of(lat: Float, lon: Float, out: FloatArray) {
        for (i in 0 until 4) {
            val left = i == FRONT_LEFT || i == REAR_LEFT
            val front = i == FRONT_LEFT || i == FRONT_RIGHT
            out[i] = 1f + (if (left) lat else -lat) * PER_LAT_G + (if (front) -lon else lon) * PER_LON_G
        }
    }
}

/**
 * The wireframe car on the WEIGHT SHIFT gauge, seen from behind and above: a generic saloon with a
 * bonnet scoop and a wing. [pose] leans, dives and squats the body on its wheels and works out
 * where every line lands on screen, into arrays it keeps, so a moving car makes no garbage.
 *
 * The movement is for show, and much bigger than a real car's, so that everyday driving moves it:
 * it answers a gentle G most of all ([shown]) and is all the way over at [LEAN_FULL], [DIVE_FULL] and
 * [SQUAT_FULL]. The body leans to the outside of a turn, dips its nose and slides forwards on its
 * wheels under braking, and lifts its nose and sits back under power.
 */
class WireCar {
    /** Screen lines, four numbers each (x1, y1, x2, y2). */
    val body = FloatArray(BODY.size / 6 * 4)
    val wheels = FloatArray(4 * (2 * WHEEL_SIDES + 2) * 4)
    val brakeLights = FloatArray(LIGHTS.size / 6 * 4)

    /** The patch of ground under each tyre, sized by its load: [PATCH_POINTS] x, y pairs per tyre. */
    val patches = FloatArray(4 * PATCH_POINTS * 2)
    val loads = FloatArray(4)

    /**
     * How far each tyre's load is shown from even, -1 (all but lifted) to 1 (as heavy as it's shown),
     * with a gentle G already well on its way, for sizing and colouring the patches.
     */
    val shift = FloatArray(4)

    private var cosYaw = 1f
    private var sinYaw = 0f
    private var scale = 1f
    private var cx = 0f
    private var cy = 0f
    private var px = 0f
    private var py = 0f

    /** x right, y up, z forwards, in metres, to the screen ([px], [py]). */
    private fun project(x: Float, y: Float, z: Float) {
        val a = x * cosYaw + z * sinYaw
        val b = z * cosYaw - x * sinYaw
        val near = DISTANCE / (b * COS_TILT - y * SIN_TILT + DISTANCE)
        px = cx + a * scale * near
        py = cy - (y * COS_TILT + b * SIN_TILT - EYE_Y) * scale * near
    }

    /**
     * [lat] and [lon] are the G on the car, [wheel] how far its wheels have turned and [yaw] the
     * angle it's seen from (radians); [scale] is pixels per metre and ([cx], [cy]) the middle.
     */
    fun pose(lat: Float, lon: Float, wheel: Float, yaw: Float, scale: Float, cx: Float, cy: Float) {
        cosYaw = cos(yaw)
        sinYaw = sin(yaw)
        this.scale = scale
        this.cx = cx
        this.cy = cy
        TyreLoads.of(lat, lon, loads)
        for (i in 0 until 4) shift[i] = shown(loads[i] - 1f, LOAD_FULL)

        // The body rolls to the outside of a turn, dives under braking and squats under power, and
        // slides a little the way the weight goes.
        val lean = shown(lat, LEAN_FULL)
        val nose = if (lon < 0f) shown(lon, DIVE_FULL) else shown(lon, SQUAT_FULL)
        val roll = lean * ROLL_MAX
        val cr = cos(roll)
        val sr = sin(roll)
        val pitch = tan(nose * PITCH_MAX)
        val slideX = -lean * SLIDE_SIDEWAYS
        val slideZ = -nose * SLIDE_FORWARDS
        fun onBody(src: FloatArray, dst: FloatArray) {
            var o = 0
            var i = 0
            while (i < src.size) {
                val x = src[i]
                val y = src[i + 1] - ROLL_Y
                val z = src[i + 2]
                project(x * cr - y * sr + slideX, x * sr + y * cr + ROLL_Y + z * pitch, z + slideZ)
                dst[o++] = px
                dst[o++] = py
                i += 3
            }
        }
        onBody(BODY, body)
        onBody(LIGHTS, brakeLights)

        var w = 0
        var g = 0
        for (i in 0 until 4) {
            val side = if (i % 2 == 0) -1f else 1f
            val z = if (i < 2) FRONT_AXLE else REAR_AXLE
            val steer = if (i < 2) (lat * 0.32f).coerceIn(-0.4f, 0.4f) else 0f
            val cs = cos(steer)
            val ss = sin(steer)
            fun rim(r: Float, angle: Float) {
                val f = r * cos(angle)
                project(side * HALF_TRACK + f * ss, TYRE_R + r * sin(angle), z + f * cs)
            }
            fun line(r1: Float, a1: Float, r2: Float, a2: Float) {
                rim(r1, a1)
                wheels[w++] = px
                wheels[w++] = py
                rim(r2, a2)
                wheels[w++] = px
                wheels[w++] = py
            }
            for (k in 0 until WHEEL_SIDES) {
                val a1 = k * TAU / WHEEL_SIDES
                val a2 = (k + 1) * TAU / WHEEL_SIDES
                line(TYRE_R, a1, TYRE_R, a2)
                line(RIM_R, a1, RIM_R, a2)
            }
            line(RIM_R, -wheel, RIM_R, -wheel + PI.toFloat())
            line(RIM_R, -wheel + PI.toFloat() / 2, RIM_R, -wheel + PI.toFloat() * 1.5f)

            val r = PATCH_R * (1f + PATCH_GROWS * shift[i])
            for (k in 0 until PATCH_POINTS) {
                val a = k * TAU / PATCH_POINTS
                project(side * HALF_TRACK + r * cos(a), 0f, z + r * sin(a))
                patches[g++] = px
                patches[g++] = py
            }
        }
    }

    companion object {
        const val WHEEL_SIDES = 16
        const val PATCH_POINTS = 32

        /** The G that leans the body all the way over, dives its nose all the way and squats it all the way. */
        const val LEAN_FULL = 1f
        const val DIVE_FULL = 1f
        const val SQUAT_FULL = 0.6f

        /**
         * How far over [g] puts something that goes all the way at [full], from -1 to 1. Twice as far as
         * [g] alone would near zero, easing off towards [full], so a gentle G already shows clearly.
         */
        fun shown(g: Float, full: Float): Float {
            val left = 1f - (abs(g) / full).coerceAtMost(1f)
            return sign(g) * (1f - left * left)
        }

        /** How far anything drawn gets from the middle, in metres at [scale], whatever the G (checked by a test). */
        const val REACH_X = 2.7f
        const val REACH_UP = 1.1f
        const val REACH_DOWN = 1.9f

        private const val TAU = (2 * PI).toFloat()
        private const val DISTANCE = 11.5f
        private const val EYE_Y = 0.6f
        private val COS_TILT = cos(0.3f)
        private val SIN_TILT = sin(0.3f)
        private const val ROLL_Y = 0.35f
        private const val ROLL_MAX = 0.22f
        private const val PITCH_MAX = 0.15f
        private const val SLIDE_SIDEWAYS = 0.07f
        private const val SLIDE_FORWARDS = 0.08f

        /** A patch's radius with the car standing still, how much bigger (and smaller) it gets, and the load change that does it all. */
        private const val PATCH_R = 0.58f
        private const val PATCH_GROWS = 0.6f
        private const val LOAD_FULL = 0.6f
        private const val HALF_TRACK = 0.82f
        private const val FRONT_AXLE = 1.28f
        private const val REAR_AXLE = -1.25f
        private const val TYRE_R = 0.31f
        private const val RIM_R = 0.18f

        /** The car's outline seen from the side: z, y and half its width there. */
        private val PROFILE = arrayOf(
            floatArrayOf(-2.2f, 0.35f, 0.85f), floatArrayOf(-2.25f, 0.75f, 0.85f), floatArrayOf(-2.12f, 1f, 0.85f),
            floatArrayOf(-1.5f, 1.04f, 0.85f), floatArrayOf(-0.75f, 1.42f, 0.56f), floatArrayOf(0.2f, 1.42f, 0.56f),
            floatArrayOf(0.98f, 1f, 0.85f), floatArrayOf(2.02f, 0.82f, 0.85f), floatArrayOf(2.22f, 0.55f, 0.85f),
            floatArrayOf(2.15f, 0.3f, 0.85f),
        )

        /** Lines in metres, six numbers each (both ends' x, y, z). */
        private val BODY: FloatArray = buildList {
            fun line(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float) {
                addAll(listOf(x1, y1, z1, x2, y2, z2))
            }
            for (s in floatArrayOf(-1f, 1f)) {
                for (i in PROFILE.indices) {
                    val (z1, y1, w1) = PROFILE[i]
                    val (z2, y2, w2) = PROFILE[(i + 1) % PROFILE.size]
                    line(s * w1, y1, z1, s * w2, y2, z2)
                }
                line(s * 0.85f, 1.04f, -1.5f, s * 0.85f, 1f, 0.98f) // waistline
                line(s * 0.85f, 1.02f, -0.15f, s * 0.56f, 1.42f, -0.25f) // door pillar
                line(s * 0.6f, 1.02f, -2.08f, s * 0.6f, 1.32f, -2.08f) // wing posts
            }
            for ((z, y, w) in PROFILE) line(-w, y, z, w, y, z)
            line(-0.24f, 0.95f, 1.12f, -0.24f, 1.05f, 1.2f) // bonnet scoop
            line(-0.24f, 1.05f, 1.2f, 0.24f, 1.05f, 1.2f)
            line(0.24f, 1.05f, 1.2f, 0.24f, 0.95f, 1.12f)
            line(-0.8f, 1.32f, -2.22f, 0.8f, 1.32f, -2.22f) // wing
            line(0.8f, 1.32f, -2.22f, 0.8f, 1.34f, -1.94f)
            line(0.8f, 1.34f, -1.94f, -0.8f, 1.34f, -1.94f)
            line(-0.8f, 1.34f, -1.94f, -0.8f, 1.32f, -2.22f)
        }.toFloatArray()

        private val LIGHTS = floatArrayOf(
            -0.82f, 0.82f, -2.25f, -0.42f, 0.8f, -2.27f,
            0.42f, 0.8f, -2.27f, 0.82f, 0.82f, -2.25f,
        )
    }
}
