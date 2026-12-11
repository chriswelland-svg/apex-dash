package com.apexdash.data

/**
 * A page of the DRIVE tab, as the menu and the rail list it. Every page is laid out by the user (see
 * [CustomLayouts]); DRIVE, G-FORCE, METRICS, TRACK DAY and CRUISE are how they start. Pages are referred
 * to by stable string ids, so the saved order and selection keep working as pages are renamed.
 */
data class DriveProfile(val id: String, val name: String, val summary: String)

object DriveProfiles {
    const val DRIVE = "drive"
    const val G_FORCE = "g-force"
    const val METRICS = "metrics"

    val defaultOrder: List<String> = CustomLayouts.defaults().map { it.id }

    /**
     * The pages in the user's order. Ids that no longer exist are skipped, and any page missing from
     * the saved order is added at the end, so a page can never be lost (an order saved before custom
     * profiles existed gains them at the end).
     */
    fun all(order: List<String>, pages: List<CustomProfile> = CustomLayouts.defaults()): List<DriveProfile> {
        val everything = pages.map { DriveProfile(it.id, it.name, CustomLayouts.summary(it)) }
        val known = everything.associateBy { it.id }
        val ordered = order.distinct().mapNotNull { known[it] }
        return ordered + everything.filter { p -> ordered.none { it.id == p.id } }
    }

    /** The selected profile's position, or 0 (the first profile) if it isn't in the list. */
    fun indexOf(profiles: List<DriveProfile>, id: String): Int = profiles.indexOfFirst { it.id == id }.coerceAtLeast(0)

    /** The profile [step] places along from [id], wrapping round at either end. */
    fun step(profiles: List<DriveProfile>, id: String, step: Int): String {
        if (profiles.isEmpty()) return DRIVE
        val n = profiles.size
        return profiles[((indexOf(profiles, id) + step) % n + n) % n].id
    }
}
