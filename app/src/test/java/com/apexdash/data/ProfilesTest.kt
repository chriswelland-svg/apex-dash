package com.apexdash.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DRIVE profile order and stepping, the custom-profile grid, and the settings that carry them. */
class ProfilesTest {

    private fun ids(order: List<String>) = DriveProfiles.all(order).map { it.id }
    private val five = listOf("drive", "g-force", "metrics", "custom-1", "custom-2")

    @Test fun defaultOrderIsDriveGForceMetricsThenTrackDayAndCruise() {
        assertEquals(five, ids(DriveProfiles.defaultOrder))
        assertEquals(listOf("DRIVE", "G-FORCE", "METRICS", "TRACK DAY", "CRUISE"), DriveProfiles.all(DriveProfiles.defaultOrder).map { it.name })
    }

    @Test fun savedOrderIsKeptAndNothingIsLost() {
        // A custom order, an id that no longer exists, a duplicate, and profiles missing.
        assertEquals(listOf("metrics", "drive", "g-force", "custom-1", "custom-2"), ids(listOf("metrics", "gone", "drive", "metrics")))
        assertEquals(five, ids(emptyList()))
        // An order saved by 1.4 (before custom profiles) gains them at the end.
        assertEquals(five, ids(listOf("drive", "g-force", "metrics")))
    }

    @Test fun pagesUseTheirOwnNames() {
        val renamed = CustomLayouts.defaults().map { if (it.id == CustomLayouts.TRACK || it.id == CustomLayouts.DRIVE) it.copy(name = "CANYON") else it }
        val all = DriveProfiles.all(DriveProfiles.defaultOrder, renamed)
        assertEquals("CANYON", all[0].name)
        assertEquals("CANYON", all[3].name)
    }

    /** 2.0: DRIVE, G-FORCE and METRICS are laid out like any other page, and say what's on them until they're changed. */
    @Test fun everyPageCanBeEditedAndSaysWhatsOnIt() {
        val all = DriveProfiles.all(DriveProfiles.defaultOrder)
        assertEquals(
            listOf("Speed, G ball, heading, altitude", "Grip shape, peaks, last corner", "Pedal meters, steering dial", "Your own layout", "Your own layout"),
            all.map { it.summary },
        )
        val drive = CustomLayouts.drive()
        // Renaming it or taking its LED strip away doesn't change what's on it; taking a widget off does.
        assertEquals("Speed, G ball, heading, altitude", CustomLayouts.summary(drive.copy(name = "DAILY", leds = false)))
        val edited = drive.copy(widgets = WidgetGrid.remove(drive.widgets, 9))
        assertEquals("Your own layout", CustomLayouts.summary(edited))
        // The three that were fixed screens keep their thin LED strip; the others never had one.
        assertEquals(listOf(true, true, true, false, false), CustomLayouts.defaults().map { it.leds })
    }

    /** As saved by 1.9: only TRACK DAY (edited) and CRUISE. The rest come back as they start, the edits stay. */
    @Test fun aSaveFromBefore2Point0GainsTheFormerScreens() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val saved = """{"profile":"metrics","profileOrder":["metrics","drive","g-force","custom-1","custom-2"],"customProfiles":[
            {"id":"custom-1","name":"CANYON","widgets":[{"id":1,"type":"SPEED","col":0,"row":0,"w":12,"h":6}]},
            {"id":"custom-2","name":"CRUISE","widgets":[]}]}"""
        val s = json.decodeFromString(AppSettings.serializer(), saved)
        val pages = CustomLayouts.withDefaults(s.customProfiles)
        assertEquals(five, pages.map { it.id })
        assertEquals(listOf(CustomLayouts.drive(), CustomLayouts.gForce(), CustomLayouts.metrics()), pages.take(3))
        assertEquals("CANYON", pages[3].name)
        assertEquals(false, pages[3].leds)
        assertTrue(pages[4].widgets.isEmpty())
        val order = DriveProfiles.all(s.profileOrder, pages)
        assertEquals(listOf("metrics", "drive", "g-force", "custom-1", "custom-2"), order.map { it.id })
        assertEquals(0, DriveProfiles.indexOf(order, s.profile))
        // An LED strip switched on or off is saved with the page.
        val round = json.decodeFromString(AppSettings.serializer(), json.encodeToString(AppSettings.serializer(), s.copy(customProfiles = pages.map { it.copy(leds = !it.leds) })))
        assertEquals(listOf(false, false, false, true, true), round.customProfiles.map { it.leds })
    }

    @Test fun steppingWrapsRoundBothWays() {
        val all = DriveProfiles.all(DriveProfiles.defaultOrder)
        assertEquals("g-force", DriveProfiles.step(all, "drive", 1))
        assertEquals("custom-1", DriveProfiles.step(all, "metrics", 1))
        assertEquals("drive", DriveProfiles.step(all, "custom-2", 1))
        assertEquals("custom-2", DriveProfiles.step(all, "drive", -1))
        // An unknown selection counts as the first profile.
        assertEquals("g-force", DriveProfiles.step(all, "nope", 1))
        assertEquals(0, DriveProfiles.indexOf(all, "nope"))
    }

    @Test fun readyMadeLayoutsAreValidAndFillTheirPages() {
        for (p in CustomLayouts.defaults()) {
            assertTrue(p.name, WidgetGrid.isValid(p.widgets))
            assertEquals(p.name, WidgetGrid.COLS * WidgetGrid.ROWS, p.widgets.sumOf { it.w * it.h })
        }
    }

    private fun w(id: Int, type: WidgetType, c: Int, r: Int, ww: Int, hh: Int) = PlacedWidget(id, type, c, r, ww, hh)

    @Test fun movingIntoSpaceSnapsAndStaysOnTheGrid() {
        val layout = listOf(w(1, WidgetType.TRIP, 0, 0, 2, 2), w(2, WidgetType.PEAK_G, 6, 0, 2, 2))
        assertEquals(WidgetGrid.Drop.Move(w(1, WidgetType.TRIP, 3, 2, 2, 2)), WidgetGrid.planMove(layout, 1, 3, 2))
        // Dragged past the edge: it sticks to the edge.
        assertEquals(WidgetGrid.Drop.Move(w(1, WidgetType.TRIP, 10, 4, 2, 2)), WidgetGrid.planMove(layout, 1, 15, 9))
    }

    @Test fun droppingOnAnotherWidgetSwapsThemWhenBothFit() {
        val layout = listOf(w(1, WidgetType.TRIP, 0, 0, 2, 2), w(2, WidgetType.PEAK_G, 6, 0, 2, 2))
        val drop = WidgetGrid.planMove(layout, 1, 5, 1)
        assertEquals(WidgetGrid.Drop.Swap(w(1, WidgetType.TRIP, 6, 0, 2, 2), w(2, WidgetType.PEAK_G, 0, 0, 2, 2)), drop)
        assertTrue(WidgetGrid.isValid(WidgetGrid.apply(layout, drop)))
        // A big widget can't swap into a small one's corner if it would cover a third widget.
        val tight = listOf(w(1, WidgetType.SPEED, 0, 0, 4, 3), w(2, WidgetType.TRIP, 8, 0, 2, 2), w(3, WidgetType.PEAK_G, 10, 0, 2, 2))
        assertEquals(WidgetGrid.Drop.Blocked, WidgetGrid.planMove(tight, 1, 8, 0))
    }

    @Test fun resizingRespectsMinimumsEdgesAndNeighbours() {
        val layout = listOf(w(1, WidgetType.SPEED, 0, 0, 4, 3), w(2, WidgetType.TRIP, 6, 0, 2, 2))
        assertEquals(w(1, WidgetType.SPEED, 0, 0, 6, 3), WidgetGrid.planResize(layout, 1, 6, 3))
        // Into the neighbour: stops at the nearest size that fits.
        assertEquals(w(1, WidgetType.SPEED, 0, 0, 6, 4), WidgetGrid.planResize(layout, 1, 8, 4))
        // Below its minimum (2 x 2 for speed): held at the minimum.
        assertEquals(w(1, WidgetType.SPEED, 0, 0, 2, 2), WidgetGrid.planResize(layout, 1, 1, 1))
        // No change: nothing to do.
        assertNull(WidgetGrid.planResize(layout, 1, 4, 3))
    }

    @Test fun addingFindsTheFirstSpaceAndShrinksToFit() {
        val track = CustomLayouts.track().widgets
        assertNull("TRACK DAY starts full", WidgetGrid.planAdd(track, WidgetType.TRIP))
        val roomy = WidgetGrid.remove(track, 5) // the last-corner widget, 3 x 3 at column 9, row 3
        assertNull("a G graph needs at least 4 x 2", WidgetGrid.planAdd(roomy, WidgetType.G_GRAPH))
        val trip = WidgetGrid.planAdd(roomy, WidgetType.TRIP)!!
        assertEquals(listOf(9, 3, 2, 2), listOf(trip.col, trip.row, trip.w, trip.h))
        assertEquals(5, trip.id)
        assertTrue(WidgetGrid.isValid(roomy + trip))
    }

    @Test fun damagedSavesAreRepairedAndMissingProfilesRestored() {
        val broken = CustomProfile("custom-1", "  my page with a very long name ", listOf(
            w(1, WidgetType.SPEED, 0, 0, 4, 3),
            w(2, WidgetType.TRIP, 2, 1, 2, 2),   // overlaps speed: dropped
            w(3, WidgetType.PEAK_G, 11, 5, 2, 2), // off the grid: dropped
            w(4, WidgetType.G_BALL, 4, 0, 2, 2),  // under its minimum: dropped
        ))
        val fixed = CustomLayouts.withDefaults(listOf(broken)).associateBy { it.id }
        assertEquals(five.toSet(), fixed.keys)
        assertEquals(listOf(1), fixed.getValue("custom-1").widgets.map { it.id })
        assertEquals("MY PAGE WITH A", fixed.getValue("custom-1").name)
        assertEquals(CustomLayouts.cruise(), fixed["custom-2"])
        assertEquals(CustomLayouts.drive(), fixed["drive"])
    }

    @Test fun everyWidgetHasSaneSizesAndOneTab() {
        for (t in WidgetType.entries) {
            assertTrue(t.name, t.minW in 1..t.defW && t.defW <= WidgetGrid.COLS)
            assertTrue(t.name, t.minH in 1..t.defH && t.defH <= WidgetGrid.ROWS)
        }
        val tabs = WidgetCategory.entries.flatMap { WidgetType.offered(it) }
        assertEquals(WidgetType.entries.toList(), tabs.sortedBy { it.ordinal })
        assertEquals(63, tabs.size)
        assertEquals("titles are unique", tabs.size, tabs.map { it.title }.toSet().size)
    }

    /** Music was out of Apex from 1.6 to 2.0. A page saved with it before then, and not changed since, has it back. */
    @Test fun musicFromOlderVersionsIsBackInItsPlace() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        // As saved by 1.5: the music switch, and CRUISE with its NOW PLAYING widget.
        val saved = """{"musicTile":true,"customProfiles":[{"id":"custom-2","name":"CRUISE","widgets":[
            {"id":1,"type":"SPEED","col":0,"row":0,"w":7,"h":6},
            {"id":2,"type":"G_BALL","col":7,"row":0,"w":5,"h":3},
            {"id":3,"type":"MUSIC","col":7,"row":3,"w":3,"h":3}]}]}"""
        val s = json.decodeFromString(AppSettings.serializer(), saved)
        val cruise = CustomLayouts.withDefaults(s.customProfiles).first { it.id == CustomLayouts.CRUISE }
        assertEquals(w(3, WidgetType.MUSIC, 7, 3, 3, 3), cruise.widgets.last())
        assertTrue(WidgetGrid.isValid(cruise.widgets))
        // The starting layouts don't have it: it's there to add from the picker.
        for (page in CustomLayouts.defaults()) assertTrue(page.name, page.widgets.none { it.type == WidgetType.MUSIC })
    }

    /** On DRIVE it fits where ALTITUDE is, as it did from 1.3 to 1.5. */
    @Test fun musicFitsInAltitudesPlaceOnDrive() {
        val drive = CustomLayouts.drive().widgets
        val altitude = drive.first { it.type == WidgetType.ALTITUDE }
        val added = WidgetGrid.planAdd(WidgetGrid.remove(drive, altitude.id), WidgetType.MUSIC)!!
        assertEquals(listOf(altitude.col, altitude.row, altitude.w, altitude.h), listOf(added.col, added.row, added.w, added.h))
    }

    /** The likely apps come first in the list, by whatever name the head unit's maker gave theirs. */
    @Test fun findsTheHeadUnitsAndroidAuto() {
        fun app(pkg: String, name: String) = InstalledApp("$pkg/.Main", name)
        val apps = listOf(
            app("com.android.settings", "Settings"), app("com.zjinnova.zlink", "ZLINK5"), app("com.apexdash", "Apex"), app("com.spotify.music", "Spotify"),
            app("com.maker.projection", "Phone"), app("com.google.android.apps.maps", "Maps"), app("com.maker.x", "CarPlay & Android Auto"), app("com.android.settings", "Settings"),
        )
        assertEquals(listOf("CarPlay & Android Auto", "Phone", "ZLINK5", "Maps", "Settings", "Spotify"), AutoApps.order(apps, self = "com.apexdash").map { it.name })
        assertEquals(listOf(true, true, true, false, false, false), AutoApps.order(apps, self = "com.apexdash").map { AutoApps.isLikely(it) })
    }

    /** Nothing's picked until you pick it. Saves from 2.0, and from the test versions that were Android Auto themselves, still load. */
    @Test fun androidAutoStartsWithNothingPicked() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        for (saved in listOf("""{"profile":"custom-2"}""", """{"profile":"custom-2","auto":{"page":true,"phone":"x","id":"a","network":"b","password":"c","blockedAtStart":4}}""")) {
            val s = json.decodeFromString(AppSettings.serializer(), saved)
            assertEquals(AutoApp(), s.autoApp)
            assertNull(s.autoApp.component)
            assertEquals("custom-2", s.profile)
            assertEquals("CRUISE", DriveProfiles.all(s.profileOrder, CustomLayouts.withDefaults(s.customProfiles)).last().name)
        }
        val picked = AppSettings(autoApp = AutoApp("com.maker.x/.Main", "Android Auto", StripSize.LARGE, asked = true, x = 0.9f, y = 1f))
        assertEquals(picked, json.decodeFromString(AppSettings.serializer(), json.encodeToString(AppSettings.serializer(), picked)))
    }

    @Test fun everySkinChoiceSavesAndLoads() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        for (skin in SkinId.entries) {
            val saved = json.encodeToString(AppSettings.serializer(), AppSettings(skin = skin))
            assertEquals(skin, json.decodeFromString(AppSettings.serializer(), saved).skin)
        }
    }

    @Test fun settingsFromOlderVersionsStillLoad() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        // As saved by 1.3: no profile fields yet.
        val old = json.decodeFromString(AppSettings.serializer(), """{"units":"METRIC","skin":"RETRO","voice":"LAPS"}""")
        assertEquals(DriveProfiles.DRIVE, old.profile)
        assertEquals(DriveProfiles.defaultOrder, old.profileOrder)
        assertEquals(true, old.profileSwipe)
        assertEquals(CustomLayouts.defaults(), old.customProfiles)
        assertEquals(SkinId.RETRO, old.skin)
        // The 1.6 greeting starts on.
        assertEquals(true, old.greeting)
        assertEquals("Chris", old.greetName)
        val edited = old.copy(profile = "custom-2", customProfiles = listOf(CustomLayouts.track().copy(name = "CANYON"), CustomLayouts.cruise()))
        val round = json.decodeFromString(AppSettings.serializer(), json.encodeToString(AppSettings.serializer(), edited))
        assertEquals(edited, round)
    }

    /** 1.9's widgets are in the picker, and nowhere until you put them there. */
    @Test fun newWidgetsStayOutOfTheStartingLayouts() {
        val new = setOf(
            WidgetType.HELD_G, WidgetType.CORNER_SHAPE, WidgetType.WATER_CUP, WidgetType.CO_DRIVER, WidgetType.TILT,
            WidgetType.GEAR_LADDER, WidgetType.TURBO_TIMER, WidgetType.TIMESLIP, WidgetType.SPEED_ALARM, WidgetType.BREAK_TIME,
        )
        for (page in CustomLayouts.defaults()) assertTrue(page.name, page.widgets.none { it.type in new })
        val offered = WidgetCategory.entries.flatMap { WidgetType.offered(it) }
        assertTrue(offered.containsAll(new))
        for (w in new) {
            assertTrue("${w.title} fits the grid", w.minW <= w.defW && w.minH <= w.defH && w.defW <= WidgetGrid.COLS && w.defH <= WidgetGrid.ROWS)
            assertTrue("${w.title}'s line fits its card", w.summary.length <= 40)
        }
    }
}
