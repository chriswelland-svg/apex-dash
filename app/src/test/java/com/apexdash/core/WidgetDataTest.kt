package com.apexdash.core

import com.apexdash.core.gforce.GStats
import com.apexdash.core.model.Fix
import com.apexdash.core.model.GVec
import com.apexdash.core.physics.ClimbTracker
import com.apexdash.core.sun.Sun
import com.apexdash.core.weather.OutsideAir
import com.apexdash.core.weather.OutsideAirPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The numbers behind the widgets: climb and gradient, sunrise and sunset, corner stats, outside temperature. */
class WidgetDataTest {

    /** A straight drive north at [speed] m/s, one fix a second, with altitude from [alt] (metres along, seconds). */
    private fun drive(seconds: Int, speed: Double, alt: (Double, Int) -> Double?): ClimbTracker {
        val c = ClimbTracker()
        val metresPerDegLat = 111_195.0
        for (i in 0..seconds) {
            val along = speed * i
            c.onFix(Fix(i * 1000L, 0L, 40.0 + along / metresPerDegLat, -105.0, alt(along, i), speed))
        }
        return c
    }

    @Test fun steadyHillGivesItsGradientAndClimbRate() {
        val c = drive(20, 20.0) { along, _ -> 1500.0 + along * 0.06 }
        assertEquals(6.0, c.gradePct!!, 0.2)
        assertEquals(1.2, c.climbMps!!, 0.05)
    }

    @Test fun downhillIsNegative() {
        val c = drive(20, 25.0) { along, _ -> 900.0 - along * 0.04 }
        assertEquals(-4.0, c.gradePct!!, 0.2)
        assertTrue(c.climbMps!! < 0)
    }

    @Test fun altitudeNoiseAveragesOut() {
        // A level road with the altitude jumping 3 m up and down every fix.
        val c = drive(30, 25.0) { _, i -> 200.0 + if (i % 2 == 0) 3.0 else -3.0 }
        assertTrue("gradient ${c.gradePct}", abs(c.gradePct!!) < 1.0)
    }

    @Test fun needsEnoughDrivingBeforeItSaysAnything() {
        assertNull("too few fixes", drive(2, 20.0) { along, _ -> along * 0.05 }.gradePct)
        // Crawling: climb rate is fine, but 12 s at 1 m/s is too short a run for a gradient.
        val slow = drive(20, 1.0) { along, _ -> along * 0.05 }
        assertNotNull(slow.climbMps)
        assertNull(slow.gradePct)
        assertNull("no altitude from the GPS", drive(20, 20.0) { _, _ -> null }.gradePct)
        val c = drive(20, 20.0) { along, _ -> along * 0.06 }
        c.reset()
        assertNull(c.gradePct)
        assertNull(c.climbMps)
    }

    @Test fun sunsetAndSunriseInUtahAtMidsummer() {
        // 2026-06-21 19:00 UTC is around solar noon in Utah: sunset comes about 7.8 hours later.
        val noon = 1_782_068_400_000L
        val set = Sun.nextEvent(noon, 38.5, -110.5)!!
        assertTrue(set.sunset)
        val hours = (set.utcMs - noon) / 3_600_000.0
        assertTrue("sunset after $hours h", hours in 7.3..8.3)
        // At that moment the sun's top edge is on the horizon (allowing for refraction).
        assertEquals(-0.833, Sun.elevationDeg(set.utcMs, 38.5, -110.5), 0.05)
        // Then a short summer night until sunrise.
        val rise = Sun.nextEvent(set.utcMs + 60_000, 38.5, -110.5)!!
        assertFalse(rise.sunset)
        val night = (rise.utcMs - set.utcMs) / 3_600_000.0
        assertTrue("night of $night h", night in 8.7..9.7)
    }

    @Test fun noSunsetInPolarSummer() {
        assertNull(Sun.nextEvent(1_782_068_400_000L, 80.0, 15.0))
    }

    @Test fun cornerStatsCountAverageAndBest() {
        val s = GStats()
        listOf(0.4, 0.6, 0.5, -0.4, -0.7, -0.5, 0.0).forEachIndexed { i, lat -> s.onG(i * 1000L, GVec(0.0, lat), 20.0) }
        val g = s.snapshot()
        assertEquals(2, g.corners)
        assertEquals(0.65, g.avgCornerG!!, 1e-9)
        assertEquals(0.7, g.bestCornerG, 1e-9)
        s.reset()
        val cleared = s.snapshot()
        assertEquals(0, cleared.corners)
        assertNull(cleared.avgCornerG)
        assertEquals(0.0, cleared.bestCornerG, 0.0)
    }

    @Test fun outsideTemperatureFromTheWeatherService() {
        // Open-Meteo's answer for current=temperature_2m (trimmed).
        val body = """{"latitude":40.71,"longitude":-74.0,"elevation":32.0,
            "current_units":{"time":"iso8601","interval":"seconds","temperature_2m":"°C"},
            "current":{"time":"2026-12-07T15:00","interval":900,"temperature_2m":-3.4}}"""
        assertEquals(-3.4, OutsideAir.parse(body)!!, 1e-9)
        assertNull(OutsideAir.parse("""{"error":true,"reason":"Latitude must be in range of -90 to 90°."}"""))
        assertNull(OutsideAir.parse("""{"current":{"temperature_2m":null}}"""))
        assertNull(OutsideAir.parse("<html>captive portal</html>"))

        // The position goes out rounded to about a kilometre, with a dot whatever the locale.
        assertEquals(
            "https://api.open-meteo.com/v1/forecast?latitude=40.71&longitude=-74.01&current=temperature_2m",
            OutsideAir.url(40.712776, -74.005974),
        )

        assertEquals("72", Fmt.temperature(22.2, UnitSystem.IMPERIAL))
        assertEquals("−3", Fmt.temperature(-3.4, UnitSystem.METRIC))
        assertEquals("26", Fmt.temperature(-3.4, UnitSystem.IMPERIAL))
        assertEquals("°F", Fmt.temperatureUnit(UnitSystem.IMPERIAL))
        assertTrue(OutsideAir.icy(3.0))
        assertFalse(OutsideAir.icy(3.1))
    }

    @Test fun outsideTemperatureIsFetchedEveryQuarterHourOrAfterAMove() {
        val plan = OutsideAirPlan()
        val min = 60_000L
        val lat = 40.0
        val lon = -105.0
        assertTrue("the first time", plan.due(0, lat, lon))
        plan.started(0, lat, lon)
        plan.finished(ok = true)
        assertFalse(plan.due(14 * min, lat, lon))
        assertTrue(plan.due(15 * min, lat, lon))
        // 5 km away isn't far enough to ask again early; 12 km is.
        assertFalse(plan.due(5 * min, lat + 0.045, lon))
        assertTrue(plan.due(5 * min, lat + 0.11, lon))

        // No internet: try again two minutes later, not every second.
        plan.started(20 * min, lat, lon)
        plan.finished(ok = false)
        assertFalse(plan.due(21 * min, lat, lon))
        assertTrue(plan.due(22 * min, lat, lon))
    }
}
