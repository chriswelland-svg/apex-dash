package com.apexdash.data

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The widget picker's tabs, in the order they're shown. */
enum class WidgetCategory(val title: String) {
    G_FORCE("G-FORCE"),
    GAUGES("GAUGES"),
    TRACK("TRACK DAYS"),
    TIMERS("TIMERS"),
    EVERYDAY("EVERYDAY"),
    TYRES("TYRES"),
}

/**
 * Everything that can go on a page. Sizes are in grid cells (12 x 6 across the dash):
 * a widget can't be made smaller than [minW] x [minH], and is added at [defW] x [defH].
 * Never rename or remove an entry: saved pages refer to them by name.
 */
@Serializable
enum class WidgetType(
    val title: String,
    val summary: String,
    val category: WidgetCategory,
    val minW: Int,
    val minH: Int,
    val defW: Int,
    val defH: Int,
) {
    SPEED("SPEED", "Your speed, as big as you like", WidgetCategory.GAUGES, 2, 2, 4, 3),
    G_BALL("G BALL", "Friction circle with your grip shape", WidgetCategory.G_FORCE, 3, 3, 4, 4),
    LATERAL_G("LATERAL G", "Cornering G and which way", WidgetCategory.G_FORCE, 2, 2, 3, 2),
    LONG_G("BRAKE / ACCEL", "Braking or acceleration G", WidgetCategory.G_FORCE, 2, 2, 3, 2),
    TOTAL_G("TOTAL G", "Combined G and share of your best", WidgetCategory.G_FORCE, 3, 2, 3, 2),
    MAX_G("MAX G", "Hardest brake, accel, left, right", WidgetCategory.G_FORCE, 3, 2, 3, 2),
    LAST_CORNER("LAST CORNER", "Peak G and slowest speed", WidgetCategory.G_FORCE, 2, 2, 3, 2),
    LAST_BRAKE("LAST BRAKING", "Peak G and speeds in and out", WidgetCategory.G_FORCE, 2, 2, 3, 2),
    G_GRAPH("G GRAPH", "The last 30 seconds of G", WidgetCategory.G_FORCE, 4, 2, 6, 2),
    ACCEL_METER("ACCEL METER", "Acceleration as an LED stack", WidgetCategory.G_FORCE, 2, 4, 2, 5),
    BRAKE_METER("BRAKE METER", "Braking as an LED stack", WidgetCategory.G_FORCE, 2, 4, 2, 5),
    STEERING("STEERING", "Turn rate and corner radius", WidgetCategory.G_FORCE, 4, 4, 4, 5),
    LATERAL_BAR("LATERAL BAR", "Centre-zero cornering bar", WidgetCategory.G_FORCE, 3, 2, 4, 2),
    HEADING("HEADING", "Compass heading and tape", WidgetCategory.GAUGES, 3, 2, 3, 3),
    LAP("LAP TIMER", "Running lap, live delta, best", WidgetCategory.TRACK, 4, 2, 6, 2),

    /**
     * Retired in 1.6, when music came out of Apex. Kept so pages saved by 1.5 still load:
     * [CustomLayouts.sanitize] swaps it for a trip computer, and the picker never offers it.
     */
    MUSIC("NOW PLAYING", "Retired", WidgetCategory.EVERYDAY, 3, 3, 3, 3),
    TRIP("TRIP", "Distance this drive", WidgetCategory.EVERYDAY, 2, 1, 2, 2),
    DRIVE_TIME("DRIVE TIME", "Time since you set off", WidgetCategory.EVERYDAY, 2, 1, 3, 2),
    AVG_SPEED("AVERAGE", "Average moving speed", WidgetCategory.EVERYDAY, 2, 1, 2, 2),
    MAX_SPEED("TOP SPEED", "Fastest this drive", WidgetCategory.EVERYDAY, 2, 1, 2, 2),
    PEAK_G("PEAK G", "Hardest G this drive", WidgetCategory.G_FORCE, 2, 1, 2, 2),
    ALTITUDE("ALTITUDE", "Height above sea level", WidgetCategory.EVERYDAY, 2, 1, 2, 2),
    LED_BAR("LED BAR", "The shift-light strip", WidgetCategory.GAUGES, 3, 1, 12, 1),

    // 1.6: G-force
    GRIP_USED("GRIP USED", "How much of your best grip you're using", WidgetCategory.G_FORCE, 2, 2, 3, 3),
    G_NEEDLE("G NEEDLE", "Cornering G on a needle, with peak marks", WidgetCategory.G_FORCE, 3, 2, 4, 3),
    DRIVING_STATE("DRIVING STATE", "Braking, throttle, cornering or coasting", WidgetCategory.G_FORCE, 2, 1, 3, 2),
    G_RECORDS("G RECORDS", "Best-ever cornering and braking G", WidgetCategory.G_FORCE, 3, 2, 4, 2),
    CORNER_STATS("CORNER STATS", "Corners this drive, average and best G", WidgetCategory.G_FORCE, 3, 2, 4, 2),

    // 1.6: track days
    TRACK_MAP("TRACK MAP", "Live map with your line and the car", WidgetCategory.TRACK, 3, 3, 4, 4),
    DELTA_BAR("DELTA BAR", "Gap to your best lap, as an LED bar", WidgetCategory.TRACK, 4, 1, 6, 2),
    SECTORS("SECTORS", "S1, S2, S3 in timing colours", WidgetCategory.TRACK, 4, 1, 6, 2),
    LAST_BEST("LAST & BEST", "Last lap and its gap, best, predicted", WidgetCategory.TRACK, 3, 2, 4, 3),
    IDEAL_LAP("IDEAL LAP", "Your best sectors added together", WidgetCategory.TRACK, 2, 2, 3, 2),
    LAP_LIST("LAP LIST", "Every lap this session, with gaps", WidgetCategory.TRACK, 3, 3, 4, 4),

    // 1.6: timers
    DRAG_TIMER("DRAG TIMER", "Armed, the running clock, the result", WidgetCategory.TIMERS, 3, 2, 4, 3),
    PERSONAL_BESTS("PERSONAL BESTS", "Best 0–60, 1/4 mile and 60–0", WidgetCategory.TIMERS, 3, 2, 4, 3),
    ROLLING_TIMES("ROLLING TIMES", "30–70, 50–70 and 60–100 pulls", WidgetCategory.TIMERS, 3, 2, 4, 3),

    // 1.6: gauges
    ANALOG_SPEEDO("ANALOG SPEEDO", "Round dial with a sweeping needle", WidgetCategory.GAUGES, 3, 3, 4, 4),
    SPEED_ARC("SPEED ARC", "LED arc that fills around your speed", WidgetCategory.GAUGES, 3, 2, 4, 3),
    COMPASS_ROSE("COMPASS ROSE", "Round compass card that turns", WidgetCategory.GAUGES, 2, 2, 3, 3),

    // 1.6: everyday
    CLOCK("CLOCK", "The time and date", WidgetCategory.EVERYDAY, 2, 1, 3, 2),
    SUNSET("SUNSET", "Countdown to sunset or sunrise", WidgetCategory.EVERYDAY, 2, 1, 3, 2),
    TRIP_COMPUTER("TRIP COMPUTER", "Trip, drive time, average, top speed", WidgetCategory.EVERYDAY, 3, 2, 4, 3),
    CLIMB("CLIMB", "Road gradient and climb rate (approx.)", WidgetCategory.EVERYDAY, 2, 2, 3, 2),
    GPS_SIGNAL("GPS SIGNAL", "Satellites, accuracy and update rate", WidgetCategory.EVERYDAY, 2, 2, 3, 2),
    ODOMETER("ODOMETER", "Distance over all your saved drives", WidgetCategory.EVERYDAY, 2, 1, 3, 2),

    // 1.7: everyday
    DEVICE_TEMP("TEMPERATURE", "Cabin or head unit, from its own sensor", WidgetCategory.EVERYDAY, 2, 1, 3, 2),

    // 1.8: gauges that move
    WEIGHT_SHIFT("WEIGHT SHIFT", "A car that leans onto its tyres", WidgetCategory.GAUGES, 3, 2, 4, 3),
    LIQUID_G("LIQUID G", "Glowing liquid that climbs to your G", WidgetCategory.GAUGES, 2, 2, 3, 3),
    NEON_ROAD("NEON ROAD", "Bends as you turn, under the real sun", WidgetCategory.GAUGES, 3, 2, 5, 3),
    WARP("WARP", "Streaks of light flying past your speed", WidgetCategory.GAUGES, 3, 2, 4, 3),
    SPOOL("SPOOL", "Turbo wheel driven by acceleration", WidgetCategory.GAUGES, 2, 2, 3, 3),
    BRAKE_GLOW("BRAKE GLOW", "Brake disc that heats up (estimated)", WidgetCategory.GAUGES, 2, 2, 3, 3),

    // 1.9: what other dashes could tell you that this one couldn't
    HELD_G("HELD G", "The most G you've kept up, by seconds", WidgetCategory.G_FORCE, 3, 2, 4, 3),
    CORNER_SHAPE("CORNER SHAPE", "How you braked, turned and got out", WidgetCategory.G_FORCE, 3, 2, 4, 3),
    WATER_CUP("WATER CUP", "How smooth you are: don't spill it", WidgetCategory.G_FORCE, 2, 2, 3, 3),
    CO_DRIVER("CO-DRIVER", "The next bend, on roads you've driven", WidgetCategory.GAUGES, 3, 2, 4, 3),
    TILT("TILT", "Nose up or down, leaning left or right", WidgetCategory.GAUGES, 3, 2, 4, 3),
    GEAR_LADDER("GEAR LADDER", "Your RPM in every gear at this speed", WidgetCategory.GAUGES, 3, 2, 4, 3),
    TURBO_TIMER("TURBO TIMER", "Cool-down time before you switch off", WidgetCategory.GAUGES, 2, 2, 3, 2),
    TIMESLIP("TIMESLIP", "Start lights, reaction and every split", WidgetCategory.TIMERS, 3, 3, 4, 3),
    SPEED_ALARM("SPEED ALARM", "Speaks up when you go over a set speed", WidgetCategory.EVERYDAY, 2, 2, 3, 2),
    BREAK_TIME("BREAK TIME", "How long since you last had a break", WidgetCategory.EVERYDAY, 2, 1, 3, 2),

    // 2.1: tyre sensors
    TYRES("TYRES", "Pressure and temperature, every corner", WidgetCategory.TYRES, 3, 2, 4, 3),
    TYRE_TEMPS("TYRE TEMPS", "Each tyre's heat, cold blue to hot red", WidgetCategory.TYRES, 2, 2, 3, 3),
    TYRE_GAIN("PRESSURE GAIN", "How much each tyre gains as it warms", WidgetCategory.TYRES, 3, 2, 4, 3),
    LOWEST_TYRE("LOWEST TYRE", "The lowest pressure, and which tyre", WidgetCategory.TYRES, 2, 1, 3, 2),
    TYRE_BALANCE("TYRE BALANCE", "Front against rear, left against right", WidgetCategory.TYRES, 2, 2, 3, 2),
    TYRE_CHECK("TYRE CHECK", "Leaks, sensor batteries, last heard", WidgetCategory.TYRES, 3, 2, 4, 3),
    ;

    /** False for retired widgets, which the picker leaves out. */
    val offered: Boolean get() = this != MUSIC

    /** Came with this version: the picker says so, since new ones go at the end of their tab. */
    val isNew: Boolean get() = ordinal >= TYRES.ordinal

    companion object {
        /** What the picker shows under [category], in order. */
        fun offered(category: WidgetCategory): List<WidgetType> = entries.filter { it.offered && it.category == category }
    }
}

/** A widget on the grid: its top-left cell and size, in cells. */
@Serializable
data class PlacedWidget(val id: Int, val type: WidgetType, val col: Int, val row: Int, val w: Int, val h: Int) {
    val right: Int get() = col + w
    val bottom: Int get() = row + h

    fun overlaps(o: PlacedWidget): Boolean = col < o.right && o.col < right && row < o.bottom && o.row < bottom

    fun overlapArea(o: PlacedWidget): Int =
        max(0, min(right, o.right) - max(col, o.col)) * max(0, min(bottom, o.bottom) - max(row, o.row))
}

/**
 * A page of the DRIVE tab, laid out by the user. With [leds], a thin LED strip runs across the top
 * of the page, above the grid, as it did on the fixed screens before 2.0.
 */
@Serializable
data class CustomProfile(val id: String, val name: String, val widgets: List<PlacedWidget>, val leds: Boolean = false)

/**
 * The DRIVE tab's pages and the layouts they start with. Until 2.0, DRIVE, G-FORCE and METRICS were
 * fixed screens; now they're laid out like the rest, from the widgets those screens were made of.
 * They keep their ids, so a saved order and selection still find them, and a save from before 2.0
 * gains them as they start.
 */
object CustomLayouts {
    const val DRIVE = DriveProfiles.DRIVE
    const val G_FORCE = DriveProfiles.G_FORCE
    const val METRICS = DriveProfiles.METRICS
    const val TRACK = "custom-1"
    const val CRUISE = "custom-2"
    const val MAX_NAME = 14

    /** Speed in the middle, the G ball and its readouts, heading and altitude, and the trip along the bottom. */
    fun drive() = CustomProfile(
        DRIVE, "DRIVE",
        listOf(
            PlacedWidget(1, WidgetType.G_BALL, 0, 0, 4, 5),
            PlacedWidget(2, WidgetType.SPEED, 4, 0, 5, 5),
            PlacedWidget(3, WidgetType.HEADING, 9, 0, 3, 3),
            PlacedWidget(4, WidgetType.ALTITUDE, 9, 3, 3, 2),
            PlacedWidget(5, WidgetType.TRIP, 0, 5, 3, 1),
            PlacedWidget(6, WidgetType.DRIVE_TIME, 3, 5, 3, 1),
            PlacedWidget(7, WidgetType.AVG_SPEED, 6, 5, 2, 1),
            PlacedWidget(8, WidgetType.MAX_SPEED, 8, 5, 2, 1),
            PlacedWidget(9, WidgetType.PEAK_G, 10, 5, 2, 1),
        ),
        leds = true,
    )

    /** A big G ball with your grip shape, the G each way, the drive's peaks, and the last corner and braking. */
    fun gForce() = CustomProfile(
        G_FORCE, "G-FORCE",
        listOf(
            PlacedWidget(1, WidgetType.G_BALL, 0, 0, 6, 6),
            PlacedWidget(2, WidgetType.LATERAL_G, 6, 0, 3, 2),
            PlacedWidget(3, WidgetType.LONG_G, 9, 0, 3, 2),
            PlacedWidget(4, WidgetType.TOTAL_G, 6, 2, 3, 2),
            PlacedWidget(5, WidgetType.MAX_G, 9, 2, 3, 2),
            PlacedWidget(6, WidgetType.LAST_CORNER, 6, 4, 3, 2),
            PlacedWidget(7, WidgetType.LAST_BRAKE, 9, 4, 3, 2),
        ),
        leds = true,
    )

    /** Accelerator and brake meters, the steering dial, speed and the lateral bar, after the GT-R's display. */
    fun metrics() = CustomProfile(
        METRICS, "METRICS",
        listOf(
            PlacedWidget(1, WidgetType.ACCEL_METER, 0, 0, 2, 6),
            PlacedWidget(2, WidgetType.BRAKE_METER, 2, 0, 2, 6),
            PlacedWidget(3, WidgetType.STEERING, 4, 0, 5, 6),
            PlacedWidget(4, WidgetType.SPEED, 9, 0, 3, 3),
            PlacedWidget(5, WidgetType.LATERAL_BAR, 9, 3, 3, 3),
        ),
        leds = true,
    )

    /** A track page: big G ball, the running lap and delta, speed and the last corner. */
    fun track() = CustomProfile(
        TRACK, "TRACK DAY",
        listOf(
            PlacedWidget(1, WidgetType.LED_BAR, 0, 0, 12, 1),
            PlacedWidget(2, WidgetType.G_BALL, 0, 1, 5, 5),
            PlacedWidget(3, WidgetType.LAP, 5, 1, 7, 2),
            PlacedWidget(4, WidgetType.SPEED, 5, 3, 4, 3),
            PlacedWidget(5, WidgetType.LAST_CORNER, 9, 3, 3, 3),
        ),
    )

    /** A calm page for cruising: giant speed, the G ball and the trip so far. */
    fun cruise() = CustomProfile(
        CRUISE, "CRUISE",
        listOf(
            PlacedWidget(1, WidgetType.SPEED, 0, 0, 7, 6),
            PlacedWidget(2, WidgetType.G_BALL, 7, 0, 5, 3),
            PlacedWidget(3, WidgetType.TRIP_COMPUTER, 7, 3, 5, 3),
        ),
    )

    fun defaults(): List<CustomProfile> = listOf(drive(), gForce(), metrics(), track(), cruise())

    fun default(id: String): CustomProfile? = defaults().firstOrNull { it.id == id }

    /**
     * What the DRIVE menu says under a page's name: what's on it, for a page that came with Apex and
     * still has the widgets it started with, or "Your own layout".
     */
    fun summary(p: CustomProfile): String {
        val start = when (p.id) {
            DRIVE -> "Speed, G ball, heading, altitude"
            G_FORCE -> "Grip shape, peaks, last corner"
            METRICS -> "Pedal meters, steering dial"
            else -> null
        }
        return if (start != null && p.widgets == default(p.id)?.widgets) start else "Your own layout"
    }

    /** The saved profiles, with any missing one restored to its starting layout. */
    fun withDefaults(saved: List<CustomProfile>): List<CustomProfile> =
        defaults().map { d -> saved.firstOrNull { it.id == d.id }?.let { sanitize(it) } ?: d }

    /**
     * Drops widgets a damaged save left overlapping or off the grid, so a page always draws, and
     * swaps retired widgets for their replacement in the same spot (music became a trip computer).
     */
    fun sanitize(p: CustomProfile): CustomProfile {
        val kept = ArrayList<PlacedWidget>()
        for (saved in p.widgets) {
            val w = if (saved.type == WidgetType.MUSIC) saved.copy(type = WidgetType.TRIP_COMPUTER) else saved
            if (WidgetGrid.inBounds(w) && w.w >= w.type.minW && w.h >= w.type.minH && kept.none { it.overlaps(w) } && kept.none { it.id == w.id }) kept += w
        }
        val name = p.name.trim().uppercase().take(MAX_NAME).ifEmpty { default(p.id)?.name ?: "CUSTOM" }
        return if (kept == p.widgets && name == p.name) p else p.copy(name = name, widgets = kept)
    }
}

/**
 * The 12 x 6 grid custom profiles are laid out on. Pure functions, so every edit can be checked
 * before it happens and undone afterwards: nothing ever overlaps or hangs off the edge.
 */
object WidgetGrid {
    const val COLS = 12
    const val ROWS = 6

    fun inBounds(w: PlacedWidget): Boolean = w.w >= 1 && w.h >= 1 && w.col >= 0 && w.row >= 0 && w.right <= COLS && w.bottom <= ROWS

    /** True if no widget overlaps another, hangs off the grid or is under its minimum size. */
    fun isValid(layout: List<PlacedWidget>): Boolean =
        layout.all { inBounds(it) && it.w >= it.type.minW && it.h >= it.type.minH } &&
            layout.indices.all { i -> (i + 1 until layout.size).none { j -> layout[i].overlaps(layout[j]) } } &&
            layout.map { it.id }.toSet().size == layout.size

    /** What dropping a dragged widget would do. */
    sealed interface Drop {
        /** It goes to an empty spot. */
        data class Move(val moved: PlacedWidget) : Drop
        /** It lands on [other]: the two trade places. */
        data class Swap(val moved: PlacedWidget, val other: PlacedWidget) : Drop
        /** No room there; it goes back. */
        data object Blocked : Drop
    }

    /**
     * Dragging widget [id] so its top-left lands on ([col], [row]). A drop past the edge sticks to
     * the edge. Landing on another widget swaps the two (the moved one takes the other's top-left
     * and the other takes the moved one's old spot) when both then fit without touching anything.
     */
    fun planMove(layout: List<PlacedWidget>, id: Int, col: Int, row: Int): Drop {
        val a = layout.firstOrNull { it.id == id } ?: return Drop.Blocked
        val cand = a.copy(col = col.coerceIn(0, COLS - a.w), row = row.coerceIn(0, ROWS - a.h))
        val others = layout.filter { it.id != id }
        val hit = others.filter { it.overlaps(cand) }
        if (hit.isEmpty()) return Drop.Move(cand)
        val b = hit.maxBy { it.overlapArea(cand) }
        val a2 = a.copy(col = b.col, row = b.row)
        val b2 = b.copy(col = a.col, row = a.row)
        val rest = others.filter { it.id != b.id }
        val fits = inBounds(a2) && inBounds(b2) && !a2.overlaps(b2) && rest.none { it.overlaps(a2) || it.overlaps(b2) }
        return if (fits) Drop.Swap(a2, b2) else Drop.Blocked
    }

    fun apply(layout: List<PlacedWidget>, drop: Drop): List<PlacedWidget> = when (drop) {
        is Drop.Move -> layout.map { if (it.id == drop.moved.id) drop.moved else it }
        is Drop.Swap -> layout.map {
            when (it.id) {
                drop.moved.id -> drop.moved
                drop.other.id -> drop.other
                else -> it
            }
        }
        Drop.Blocked -> layout
    }

    /**
     * Resizing widget [id] towards [w] x [h] cells from its top-left corner. Never below the
     * widget's minimum, never off the grid, never over a neighbour: if the full size doesn't fit,
     * the nearest size that does is used. Null if nothing changes.
     */
    fun planResize(layout: List<PlacedWidget>, id: Int, w: Int, h: Int): PlacedWidget? {
        val a = layout.firstOrNull { it.id == id } ?: return null
        val others = layout.filter { it.id != id }
        val wantW = w.coerceIn(a.type.minW, COLS - a.col)
        val wantH = h.coerceIn(a.type.minH, ROWS - a.row)
        var best: PlacedWidget? = null
        var bestScore = Int.MAX_VALUE
        for (ww in a.type.minW..COLS - a.col) for (hh in a.type.minH..ROWS - a.row) {
            val c = a.copy(w = ww, h = hh)
            if (others.any { it.overlaps(c) }) continue
            val score = abs(ww - wantW) + abs(hh - wantH)
            if (score < bestScore) {
                bestScore = score
                best = c
            }
        }
        return best?.takeIf { it != a }
    }

    /**
     * Where a new widget of [type] would go: the first free spot (top row first, then left to
     * right) at its usual size, or the biggest smaller size that fits. Null if the page is full.
     */
    fun planAdd(layout: List<PlacedWidget>, type: WidgetType): PlacedWidget? {
        val id = (layout.maxOfOrNull { it.id } ?: 0) + 1
        val sizes = ArrayList<Pair<Int, Int>>()
        for (ww in type.defW downTo type.minW) for (hh in type.defH downTo type.minH) sizes += ww to hh
        sizes.sortByDescending { it.first * it.second }
        for ((ww, hh) in sizes) for (r in 0..ROWS - hh) for (c in 0..COLS - ww) {
            val cand = PlacedWidget(id, type, c, r, ww, hh)
            if (layout.none { it.overlaps(cand) }) return cand
        }
        return null
    }

    fun remove(layout: List<PlacedWidget>, id: Int): List<PlacedWidget> = layout.filter { it.id != id }
}
