package com.apexdash.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** DRIVE profile order, stepping and the settings that carry them. */
class ProfilesTest {

    private fun ids(order: List<String>) = DriveProfiles.all(order).map { it.id }

    @Test fun defaultOrderIsDriveGForceMetrics() {
        assertEquals(listOf("drive", "g-force", "metrics"), ids(DriveProfiles.defaultOrder))
    }

    @Test fun savedOrderIsKeptAndNothingIsLost() {
        // A custom order, an id that no longer exists, a duplicate, and one profile missing.
        assertEquals(listOf("metrics", "drive", "g-force"), ids(listOf("metrics", "gone", "drive", "metrics")))
        assertEquals(listOf("drive", "g-force", "metrics"), ids(emptyList()))
    }

    @Test fun steppingWrapsRoundBothWays() {
        val all = DriveProfiles.all(DriveProfiles.defaultOrder)
        assertEquals("g-force", DriveProfiles.step(all, "drive", 1))
        assertEquals("metrics", DriveProfiles.step(all, "g-force", 1))
        assertEquals("drive", DriveProfiles.step(all, "metrics", 1))
        assertEquals("metrics", DriveProfiles.step(all, "drive", -1))
        assertEquals("drive", DriveProfiles.step(all, "g-force", -1))
        // An unknown selection counts as the first profile.
        assertEquals("g-force", DriveProfiles.step(all, "nope", 1))
        assertEquals(0, DriveProfiles.indexOf(all, "nope"))
    }

    @Test fun settingsFromOlderVersionsStillLoad() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        // As saved by 1.3: no profile fields yet.
        val old = json.decodeFromString(AppSettings.serializer(), """{"units":"METRIC","skin":"RETRO","voice":"LAPS"}""")
        assertEquals(DriveProfiles.DRIVE, old.profile)
        assertEquals(DriveProfiles.defaultOrder, old.profileOrder)
        assertEquals(true, old.profileSwipe)
        assertEquals(SkinId.RETRO, old.skin)
        val round = json.decodeFromString(AppSettings.serializer(), json.encodeToString(AppSettings.serializer(), old.copy(profile = "metrics", profileSwipe = false)))
        assertEquals("metrics", round.profile)
        assertEquals(false, round.profileSwipe)
    }
}
