package com.apexdash.data

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Everything that can go on a custom profile. Sizes are in grid cells (12 x 6 across the dash):
 * a widget can't be made smaller than [minW] x [minH], and is added at [defW] x [defH].
 */
@Serializable
enum class WidgetType(
    val title: String,
    val summary: String,
    val minW: Int,
    val minH: Int,
    val defW: Int,
    val defH: Int,
) {
    SPEED("SPEED", "Your speed, as big as you like", 2, 2, 4, 3),
    G_BALL("G BALL", "Friction circle with your grip shape", 3, 3, 4, 4),
    LATERAL_G("LATERAL G", "Cornering G and which way", 2, 2, 3, 2),
    LONG_G("BRAKE / ACCEL", "Braking or acceleration G", 2, 2, 3, 2),
    TOTAL_G("TOTAL G", "Combined G and share of your best", 3, 2, 3, 2),
    MAX_G("MAX G", "Hardest brake, accel, left, right", 3, 2, 3, 2),
    LAST_CORNER("LAST CORNER", "Peak G and slowest speed", 2, 2, 3, 2),
    LAST_BRAKE("LAST BRAKING", "Peak G and speeds in and out", 2, 2, 3, 2),
    G_GRAPH("G GRAPH", "The last 30 seconds of G", 4, 2, 6, 2),
    ACCEL_METER("ACCEL METER", "Acceleration as an LED stack", 2, 4, 2, 5),
    BRAKE_METER("BRAKE METER", "Braking as an LED stack", 2, 4, 2, 5),
    STEERING("STEERING", "Turn rate and corner radius", 4, 4, 4, 5),
    LATERAL_BAR("LATERAL BAR", "Centre-zero cornering bar", 3, 2, 4, 2),
    HEADING("HEADING", "Compass heading and tape", 3, 2, 3, 3),
    LAP("LAP TIMER", "Running lap, live delta, best", 4, 2, 6, 2),
    MUSIC("NOW PLAYING", "Song with play and skip", 3, 3, 3, 3),
    TRIP("TRIP", "Distance this drive", 2, 1, 2, 2),
    DRIVE_TIME("DRIVE TIME", "Time since you set off", 2, 1, 3, 2),
    AVG_SPEED("AVERAGE", "Average moving speed", 2, 1, 2, 2),
    MAX_SPEED("TOP SPEED", "Fastest this drive", 2, 1, 2, 2),
    PEAK_G("PEAK G", "Hardest G this drive", 2, 1, 2, 2),
    ALTITUDE("ALTITUDE", "Height above sea level", 2, 1, 2, 2),
    LED_BAR("LED BAR", "The shift-light strip", 3, 1, 12, 1),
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

/** A profile the user lays out. */
@Serializable
data class CustomProfile(val id: String, val name: String, val widgets: List<PlacedWidget>)

/** The two custom profiles and the layouts they start with. */
object CustomLayouts {
    const val TRACK = "custom-1"
    const val CRUISE = "custom-2"
    const val MAX_NAME = 14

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

    /** A calm page for cruising: giant speed, the G ball and what's playing. */
    fun cruise() = CustomProfile(
        CRUISE, "CRUISE",
        listOf(
            PlacedWidget(1, WidgetType.SPEED, 0, 0, 7, 6),
            PlacedWidget(2, WidgetType.G_BALL, 7, 0, 5, 3),
            PlacedWidget(3, WidgetType.MUSIC, 7, 3, 5, 3),
        ),
    )

    fun defaults(): List<CustomProfile> = listOf(track(), cruise())

    fun default(id: String): CustomProfile? = defaults().firstOrNull { it.id == id }

    /** The saved profiles, with any missing one restored to its starting layout. */
    fun withDefaults(saved: List<CustomProfile>): List<CustomProfile> =
        defaults().map { d -> saved.firstOrNull { it.id == d.id }?.let { sanitize(it) } ?: d }

    /** Drops widgets a damaged save left overlapping or off the grid, so a page always draws. */
    fun sanitize(p: CustomProfile): CustomProfile {
        val kept = ArrayList<PlacedWidget>()
        for (w in p.widgets) {
            if (WidgetGrid.inBounds(w) && w.w >= w.type.minW && w.h >= w.type.minH && kept.none { it.overlaps(w) } && kept.none { it.id == w.id }) kept += w
        }
        val name = p.name.trim().uppercase().take(MAX_NAME).ifEmpty { default(p.id)?.name ?: "CUSTOM" }
        return if (kept.size == p.widgets.size && name == p.name) p else p.copy(name = name, widgets = kept)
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
