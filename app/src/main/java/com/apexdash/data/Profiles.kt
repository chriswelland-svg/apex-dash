package com.apexdash.data

/**
 * A page of the DRIVE tab. The DRIVE, G-FORCE and METRICS screens are built-in profiles; the
 * profile editor (a later version) adds custom ones to the same list. Profiles are referred to
 * by stable string ids, so the saved order and selection keep working as new kinds arrive.
 */
data class DriveProfile(val id: String, val name: String, val summary: String)

object DriveProfiles {
    const val DRIVE = "drive"
    const val G_FORCE = "g-force"
    const val METRICS = "metrics"

    val builtIn: List<DriveProfile> = listOf(
        DriveProfile(DRIVE, "DRIVE", "Speed, G ball, heading, music"),
        DriveProfile(G_FORCE, "G-FORCE", "Grip shape, peaks, last corner"),
        DriveProfile(METRICS, "METRICS", "Pedal meters, steering dial"),
    )

    val defaultOrder: List<String> = builtIn.map { it.id }

    /**
     * The profiles in the user's order. Ids that no longer exist are skipped, and any profile
     * missing from the saved order is added at the end, so a profile can never be lost.
     */
    fun all(order: List<String>): List<DriveProfile> {
        val known = builtIn.associateBy { it.id }
        val ordered = order.distinct().mapNotNull { known[it] }
        return ordered + builtIn.filter { p -> ordered.none { it.id == p.id } }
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
