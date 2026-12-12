package com.apexdash.core

import com.apexdash.core.tyres.ColdMark
import com.apexdash.core.tyres.DemoTyres
import com.apexdash.core.tyres.KPA_PER_PSI
import com.apexdash.core.tyres.TpmsDecoder
import com.apexdash.core.tyres.TpmsFormat
import com.apexdash.core.tyres.TpmsReading
import com.apexdash.core.tyres.TyreAlert
import com.apexdash.core.tyres.TyreEvent
import com.apexdash.core.tyres.TyreMonitor
import com.apexdash.core.tyres.TyrePhysics
import com.apexdash.core.tyres.TyreSetup
import com.apexdash.core.tyres.Wheel
import com.apexdash.core.voice.Callouts
import com.apexdash.data.AppSettings
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading tyre sensors' Bluetooth adverts, and what Apex makes of them. */
class TyresTest {

    private fun bytes(hex: String): ByteArray = hex.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    // ------------------------------------------------------------------ decoding

    /**
     * A TPMSII sensor's 16 bytes, laid out as bkbilly/tpms_ble and julianjc84/TPMS document them: its
     * address, 233 376 Pa, 24.67 °C, 88 % battery, no alarm.
     */
    private val tpmsii = bytes("80EACA10BFD2 A08F0300 A3090000 58 00")

    @Test fun tpmsiiSensorGivesPressureTemperatureAndBattery() {
        val r = TpmsDecoder.decode("80:ea:ca:10:bf:d2", "TPMS1_10BFD2", emptySet(), mapOf(0x0100 to tpmsii))!!
        assertEquals(TpmsFormat.TPMSII, r.format)
        assertEquals("80:EA:CA:10:BF:D2", r.id)
        assertEquals("10BFD2", r.tag)
        assertEquals(233.376, r.kpa, 1e-9)
        assertEquals(33.8, r.kpa / KPA_PER_PSI, 0.05)
        assertEquals(24.67, r.celsius!!, 1e-9)
        assertEquals(88, r.batteryPct)
        assertFalse(r.alarm)
        assertFalse(r.batteryLow)
        assertEquals(1, r.number)
    }

    @Test fun tpmsiiBelowFreezingAndItsLeakFlag() {
        // −5.50 °C is −550 hundredths: DA FD FF FF. The last byte is the sensor's own fast-leak flag.
        val r = TpmsDecoder.tpmsii("A", null, bytes("80EACA10BFD2 A08F0300 DAFDFFFF 0F 01"))!!
        assertEquals(-5.5, r.celsius!!, 1e-9)
        assertTrue(r.alarm)
        assertTrue(r.batteryLow)
        assertNull(r.number)
    }

    @Test fun tpmsiiOffItsValveReadsNothing() {
        val r = TpmsDecoder.tpmsii("A", "TPMS3_202020", bytes("80EACA10BFD2 00000000 C4090000 64 00"))!!
        assertEquals(0.0, r.kpa, 0.0)
        assertEquals(3, r.number)
    }

    @Test fun nonsenseIsIgnored() {
        assertNull(TpmsDecoder.tpmsii("A", null, tpmsii.copyOf(15)))
        // 2 000 000 Pa (290 psi) isn't a car tyre.
        assertNull(TpmsDecoder.tpmsii("A", null, bytes("80EACA10BFD2 80841E00 A3090000 58 00")))
        // 300 °C
        assertNull(TpmsDecoder.tpmsii("A", null, bytes("80EACA10BFD2 A08F0300 30750000 58 00")))
        // Someone else's advert under another company number, with no tyre service.
        assertNull(TpmsDecoder.decode("A", "Phone", emptySet(), mapOf(0x004C to tpmsii)))
    }

    /**
     * A PECHAM "BR" sensor's advert, captured by andi38/TPMS: on the air its manufacturer data is
     * 28 1D 13 01 05 A3 76. Android takes 28 1D as the company number (0x1D28), leaving five bytes.
     */
    @Test fun sytpmsSensorFromARealCapture() {
        val r = TpmsDecoder.decode("c4:1d:2e:00:11:22", "BR", setOf(TpmsDecoder.SYTPMS_SERVICE), mapOf(0x1D28 to bytes("13 01 05 A3 76")))!!
        assertEquals(TpmsFormat.SYTPMS, r.format)
        assertEquals(2.9, r.batteryVolts!!, 1e-9)
        assertEquals(19.0, r.celsius!!, 0.0)
        // 26.1 psi absolute, less the 14.5 psi of air outside.
        assertEquals(11.6, r.kpa / KPA_PER_PSI, 1e-9)
        assertNull(r.batteryPct)
        assertFalse(r.batteryLow)
        // Found by its name alone, if the service list didn't come through.
        assertNotNull(TpmsDecoder.decode("c4:1d:2e:00:11:22", "BR", emptySet(), mapOf(0x1D28 to bytes("13 01 05 A3 76"))))
        assertNull(TpmsDecoder.decode("c4:1d:2e:00:11:22", null, emptySet(), mapOf(0x1D28 to bytes("13 01 05 A3 76"))))
    }

    @Test fun pressuresReadAsTyreGaugesDo() {
        assertEquals("33.8", Fmt.pressure(233.376, UnitSystem.IMPERIAL))
        assertEquals("2.33", Fmt.pressure(233.376, UnitSystem.METRIC))
        assertEquals("0.0", Fmt.pressure(-2.0, UnitSystem.IMPERIAL))
        assertEquals("PSI", Fmt.pressureUnit(UnitSystem.IMPERIAL))
        assertEquals("BAR", Fmt.pressureUnit(UnitSystem.METRIC))
        assertEquals("+4.2", Fmt.pressureDelta(4.2 * KPA_PER_PSI, UnitSystem.IMPERIAL))
        assertEquals("−0.3", Fmt.pressureDelta(-0.3 * KPA_PER_PSI, UnitSystem.IMPERIAL))
        assertEquals("+0.0", Fmt.pressureDelta(-0.01, UnitSystem.IMPERIAL))
        assertEquals("+0.29", Fmt.pressureDelta(29.0, UnitSystem.METRIC))
        assertEquals("+18", Fmt.temperatureDelta(10.0, UnitSystem.IMPERIAL))
        assertEquals("−3", Fmt.temperatureDelta(-3.2, UnitSystem.METRIC))
    }

    // ------------------------------------------------------------------ finding each sensor's wheel

    private fun reading(id: String, psi: Double, c: Double = 18.0, alarm: Boolean = false) =
        TpmsReading(id, TpmsFormat.TPMSII, psi * KPA_PER_PSI, c, batteryPct = 90, alarm = alarm)

    private val ids = listOf("AA:00:00:00:00:01", "AA:00:00:00:00:02", "AA:00:00:00:00:03", "AA:00:00:00:00:04")

    /** All four sensors heard at about 33 psi, none on a wheel yet. */
    private fun hearing(): TyreMonitor = TyreMonitor().apply { ids.forEachIndexed { i, id -> onReading(reading(id, 33.0 + i * 0.1), 1_000L + i, 0) } }

    @Test fun unscrewingASensorTellsSetupWhichWheelItsOn() {
        val m = hearing()
        assertEquals(4, m.state(2_000, 0).others.size)
        m.find(Wheel.FL, 10_000)
        assertEquals(Wheel.FL, m.state(10_000, 0).finding)
        m.onReading(reading(ids[2], 33.2), 12_000, 0) // another sensor waking: nothing
        m.onReading(reading(ids[1], 0.0), 14_000, 0) // off its valve
        assertEquals(mapOf(Wheel.FL to ids[1]), m.setup.sensors)
        assertEquals(listOf(TyreEvent.Found(Wheel.FL, "000002")), m.drainEvents())
        assertNull(m.state(15_000, 0).finding)
        assertEquals(3, m.state(15_000, 0).others.size)
        assertEquals(m.setup, m.takeChange())
        assertNull(m.takeChange())
    }

    @Test fun lettingAirOutWorksToo() {
        val m = hearing()
        m.find(Wheel.RR, 10_000)
        m.onReading(reading(ids[3], 33.0), 11_000, 0) // half a psi down: not yet
        assertTrue(m.setup.sensors.isEmpty())
        m.onReading(reading(ids[3], 31.9), 12_000, 0)
        assertEquals(mapOf(Wheel.RR to ids[3]), m.setup.sensors)
    }

    @Test fun aSensorHeardForTheFirstTimeOnlyCountsIfItsLoose() {
        val m = TyreMonitor()
        m.find(Wheel.RL, 0)
        m.onReading(reading(ids[0], 32.0), 1_000, 0) // just woke up: could be any wheel's
        assertTrue(m.setup.sensors.isEmpty())
        m.onReading(reading(ids[1], 0.2), 2_000, 0) // unscrewed
        assertEquals(mapOf(Wheel.RL to ids[1]), m.setup.sensors)
    }

    @Test fun findingGivesUpAfterTwoMinutesAndLeavesOtherWheelsAlone() {
        val m = hearing()
        m.find(Wheel.FL, 0)
        m.onReading(reading(ids[0], 0.0), 1_000, 0)
        m.drainEvents()
        // FL's sensor moving again while looking for FR's doesn't take it off FL.
        m.find(Wheel.FR, 2_000)
        m.onReading(reading(ids[0], 33.0), 3_000, 0)
        assertEquals(mapOf(Wheel.FL to ids[0]), m.setup.sensors)
        m.tick(2_000 + TyreMonitor.FIND_TIMEOUT_MS + 1)
        assertEquals(listOf(TyreEvent.NotFound(Wheel.FR)), m.drainEvents())
        assertNull(m.state(200_000, 0).finding)
    }

    @Test fun movingASensorToAnotherWheelForgetsWhatWasKnown() {
        val s = TyreSetup(
            sensors = mapOf(Wheel.FL to "a", Wheel.FR to "b"),
            cold = mapOf(Wheel.FL to ColdMark(220.0), Wheel.FR to ColdMark(221.0)),
            filled = mapOf(Wheel.FL to ColdMark(225.0)),
        )
        val moved = s.assign(Wheel.RR, "a")
        assertEquals(mapOf(Wheel.FR to "b", Wheel.RR to "a"), moved.sensors)
        assertEquals(setOf(Wheel.FR), moved.cold.keys)
        assertTrue(moved.filled.isEmpty())
        assertEquals(mapOf(Wheel.FR to "b"), s.assign(Wheel.FL, null).sensors)
        assertTrue(s.forgetSensors().sensors.isEmpty())
    }

    // ------------------------------------------------------------------ cold pressure and warming up

    private val hour = 3_600_000L
    private val minute = 60_000L

    /** Four tyres on their wheels; the car last moved two hours before the wall clock's zero. */
    private fun fitted(setup: TyreSetup = TyreSetup()): TyreMonitor =
        TyreMonitor(setup.copy(sensors = Wheel.entries.associateWith { ids[it.ordinal] }, movedUtc = -2 * hour))

    @Test fun pressureGainedSinceColdShowsHowTheTyresWarmed() {
        val m = fitted()
        m.onMotion(false, 0)
        m.onReading(reading(ids[0], 33.0, 15.0), 0, 0) // parked: cold
        m.onMotion(true, minute)
        m.onReading(reading(ids[0], 33.1, 15.5), minute * 2, minute * 2) // first one moving: still cold
        m.onReading(reading(ids[0], 36.4, 31.0), minute * 9, minute * 9) // warmed up
        val fl = m.state(minute * 9, minute * 9).wheels.getValue(Wheel.FL)
        assertEquals(33.1 * KPA_PER_PSI, fl.coldKpa!!, 1e-9)
        assertEquals(3.3, fl.gainKpa!! / KPA_PER_PSI, 1e-9)
        assertEquals(15.5, fl.riseC!!, 1e-9)
        assertEquals(33.1 * KPA_PER_PSI, m.takeChange()!!.cold.getValue(Wheel.FL).kpa, 1e-9)
    }

    @Test fun aShortStopDoesntCoolTheTyres() {
        val m = fitted()
        m.onMotion(true, 0)
        m.onReading(reading(ids[1], 32.0), 0, 0)
        m.onReading(reading(ids[1], 35.0), 20 * minute, 20 * minute)
        m.onMotion(false, 25 * minute)
        m.onReading(reading(ids[1], 34.2), 35 * minute, 35 * minute) // ten minutes at the pumps
        assertEquals(32.0 * KPA_PER_PSI, m.setup.cold.getValue(Wheel.FR).kpa, 1e-9)
        // A drive that started without a long rest keeps the last cold pressure.
        m.onMotion(true, 36 * minute)
        m.onReading(reading(ids[1], 34.4), 37 * minute, 37 * minute)
        assertEquals(32.0 * KPA_PER_PSI, m.setup.cold.getValue(Wheel.FR).kpa, 1e-9)
        // After an hour parked, it's cold again.
        m.onMotion(false, 40 * minute)
        m.onReading(reading(ids[1], 32.3), 100 * minute, 100 * minute)
        assertEquals(32.3 * KPA_PER_PSI, m.setup.cold.getValue(Wheel.FR).kpa, 1e-9)
    }

    @Test fun whenTheCarMovedIsSavedSoARestartKnows() {
        val m = fitted()
        m.onMotion(true, 0)
        assertEquals(0L, m.takeChange()!!.movedUtc)
        m.onMotion(true, minute)
        assertNull(m.takeChange())
        m.onMotion(true, 3 * minute)
        assertEquals(3 * minute, m.takeChange()!!.movedUtc)
        m.onMotion(false, 3 * minute + 30_000)
        assertEquals(3 * minute + 30_000, m.takeChange()!!.movedUtc)
        // Apex starting again ten minutes later: the tyres are still warm.
        val again = TyreMonitor(m.setup)
        again.onReading(reading(ids[2], 35.0), 0, 13 * minute)
        assertNull(again.setup.cold[Wheel.RL])
    }

    @Test fun anUnchangedReadingWhileParkedIsntSavedEveryTime() {
        val m = fitted()
        m.onReading(reading(ids[3], 32.0, 12.0), 0, 0)
        assertNotNull(m.takeChange())
        m.onReading(reading(ids[3], 32.0, 12.0), minute, minute) // the sensor saying the same again
        assertNull(m.takeChange())
        m.onReading(reading(ids[3], 31.8, 12.0), 2 * minute, 2 * minute) // cooled a little: worth keeping
        assertEquals(31.8 * KPA_PER_PSI, m.takeChange()!!.cold.getValue(Wheel.RR).kpa, 1e-9)
        m.onReading(reading(ids[3], 31.8, 12.0), 13 * minute, 13 * minute) // the same, but a while later
        assertEquals(13 * minute, m.takeChange()!!.cold.getValue(Wheel.RR).utcMs)
    }

    @Test fun temperatureCorrectionMatchesTheGasLaw() {
        assertEquals(230.0, TyrePhysics.at20(230.0, 20.0), 1e-9)
        assertEquals(230.0, TyrePhysics.at20(230.0, null), 0.0)
        // 33 psi at 40 °C is about 30 psi at 20 °C: roughly a psi for every 10 °F.
        assertEquals(30.0, TyrePhysics.at20(33.0 * KPA_PER_PSI, 40.0) / KPA_PER_PSI, 0.1)
    }

    // ------------------------------------------------------------------ warnings

    @Test fun losingAirFastIsSaidOnce() {
        val m = fitted()
        m.onMotion(true, 0)
        m.onReading(reading(ids[0], 34.0), 0, 0)
        m.onReading(reading(ids[0], 32.5), minute, minute)
        assertTrue(m.drainEvents().isEmpty())
        m.onReading(reading(ids[0], 31.0), 2 * minute, 2 * minute)
        assertEquals(listOf(TyreEvent.Alert(Wheel.FL, TyreAlert.FAST_LEAK, 31.0 * KPA_PER_PSI)), m.drainEvents())
        m.onReading(reading(ids[0], 30.0), 2 * minute + 4_000, 2 * minute + 4_000)
        assertTrue(m.drainEvents().isEmpty())
        assertEquals(TyreAlert.FAST_LEAK, m.state(2 * minute + 4_000, 0).worst()!!.alert)
    }

    @Test fun theSensorsOwnLeakFlagCounts() {
        val m = fitted()
        m.onMotion(true, 0)
        m.onReading(reading(ids[3], 33.0, alarm = true), 0, 0)
        assertEquals(TyreAlert.FAST_LEAK, (m.drainEvents().single() as TyreEvent.Alert).alert)
    }

    @Test fun lowIsSaidOnceYouDriveOffAndAgainOnlyAfterItsBeenPumpedUp() {
        val m = fitted()
        m.onReading(reading(ids[2], 25.0), 0, 0)
        assertTrue("parked: maybe it's being pumped up", m.drainEvents().isEmpty())
        assertEquals(TyreAlert.LOW, m.state(0, 0).wheels.getValue(Wheel.RL).alert)
        m.onMotion(true, minute)
        m.onReading(reading(ids[2], 25.2), minute, minute)
        assertEquals(TyreAlert.LOW, (m.drainEvents().single() as TyreEvent.Alert).alert)
        m.onReading(reading(ids[2], 28.2), 2 * minute, 2 * minute) // just over: not clear yet
        m.onReading(reading(ids[2], 27.9), 3 * minute, 3 * minute)
        assertTrue(m.drainEvents().isEmpty())
        m.onReading(reading(ids[2], 31.0), 4 * minute, 4 * minute)
        m.onReading(reading(ids[2], 27.0), 30 * minute, 30 * minute)
        assertEquals(TyreAlert.LOW, (m.drainEvents().single() as TyreEvent.Alert).alert)
    }

    @Test fun overTheHotLimit() {
        val m = fitted()
        m.onMotion(true, 0)
        m.onReading(reading(ids[0], 40.5, 45.0), 0, 0)
        assertEquals(TyreAlert.HIGH, (m.drainEvents().single() as TyreEvent.Alert).alert)
    }

    @Test fun aTyreThatLosesMoreThanTheOthersHasASlowLeak() {
        // Pumped up to 33 psi a week ago; this morning RL is 1.8 psi down and the others 0.2.
        val week = 7 * 24 * hour
        val filled = Wheel.entries.associateWith { ColdMark(33.0 * KPA_PER_PSI, 20.0, -week) }
        val cold = Wheel.entries.associateWith { ColdMark((if (it == Wheel.RL) 31.2 else 32.8) * KPA_PER_PSI, 20.0, -hour) }
        val m = fitted(TyreSetup(filled = filled, cold = cold))
        m.onReading(reading(ids[2], 31.2, 20.0), 0, 0)
        val rl = m.state(0, 0).wheels.getValue(Wheel.RL)
        assertEquals(TyreAlert.SLOW_LEAK, rl.alert)
        assertEquals(1.6, rl.slowLeakKpa!! / KPA_PER_PSI, 1e-6)
        // Said even parked: there's no hurry, and it's not a sensor off its valve.
        assertEquals(TyreAlert.SLOW_LEAK, (m.drainEvents().single() as TyreEvent.Alert).alert)
        m.onReading(reading(ids[0], 32.8, 20.0), 1_000, 1_000)
        assertNull(m.state(1_000, 1_000).wheels.getValue(Wheel.FL).alert)
    }

    @Test fun pumpingATyreUpStartsItsLeakCountAgain() {
        val filled = mapOf(Wheel.RL to ColdMark(33.0 * KPA_PER_PSI, 20.0, 0))
        val m = fitted(TyreSetup(filled = filled))
        m.onReading(reading(ids[2], 31.0, 20.0), 0, 0)
        assertEquals(33.0 * KPA_PER_PSI, m.setup.filled.getValue(Wheel.RL).kpa, 1e-9)
        m.onReading(reading(ids[2], 34.5, 20.0), 1_000, 1_000)
        assertEquals(34.5 * KPA_PER_PSI, m.setup.filled.getValue(Wheel.RL).kpa, 1e-9)
    }

    @Test fun lowestWorstAndBalance() {
        val m = fitted()
        m.onMotion(true, 0)
        listOf(35.0, 34.0, 32.0, 27.0).forEachIndexed { i, psi -> m.onReading(reading(ids[i], psi), 0, 0) }
        val s = m.state(0, 0)
        assertEquals(Wheel.RR, s.lowest()!!.wheel)
        assertEquals(Wheel.RR, s.worst()!!.wheel)
        val b = s.balance()!!
        assertEquals(5.0, b.frontOverRearKpa!! / KPA_PER_PSI, 1e-9)
        assertEquals(3.0, b.leftOverRightKpa!! / KPA_PER_PSI, 1e-9)
    }

    @Test fun warningLevelsStepInWholePsiOrTenthsOfABar() {
        val s = TyreSetup()
        assertEquals(29.0, TyreSetup.step(s, high = false, up = true, UnitSystem.IMPERIAL).lowKpa / KPA_PER_PSI, 1e-9)
        assertEquals(39.0, TyreSetup.step(s, high = true, up = false, UnitSystem.IMPERIAL).highKpa / KPA_PER_PSI, 1e-9)
        // 28 psi is 1.93 bar: a step up goes to 2.0.
        assertEquals(200.0, TyreSetup.step(s, high = false, up = true, UnitSystem.METRIC).lowKpa, 1e-9)
        // The low level can't come within 2 psi of the hot limit.
        var t = s
        repeat(20) { t = TyreSetup.step(t, high = false, up = true, UnitSystem.IMPERIAL) }
        assertEquals(38.0, t.lowKpa / KPA_PER_PSI, 1e-9)
    }

    @Test fun tyreSetupSavesWithTheSettings() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val s = AppSettings(tyres = TyreSetup(sensors = mapOf(Wheel.RR to "AA:BB"), cold = mapOf(Wheel.RR to ColdMark(220.0, 12.5, 99)), movedUtc = 5))
        assertEquals(s, json.decodeFromString(AppSettings.serializer(), json.encodeToString(AppSettings.serializer(), s)))
        // Settings saved before tyres came along still load.
        assertEquals(TyreSetup(), json.decodeFromString(AppSettings.serializer(), """{"units":"METRIC"}""").tyres)
    }

    @Test fun warningsAreSaidPlainly() {
        assertEquals("Front left tyre losing air.", Callouts.tyre(Wheel.FL, TyreAlert.FAST_LEAK, 150.0, UnitSystem.IMPERIAL))
        assertEquals("Rear right tyre low, 24 psi.", Callouts.tyre(Wheel.RR, TyreAlert.LOW, 24.2 * KPA_PER_PSI, UnitSystem.IMPERIAL))
        assertEquals("Front right tyre high, 2.8 bar.", Callouts.tyre(Wheel.FR, TyreAlert.HIGH, 281.0, UnitSystem.METRIC))
        assertEquals("Rear left tyre has a slow leak.", Callouts.tyre(Wheel.RL, TyreAlert.SLOW_LEAK, 200.0, UnitSystem.METRIC))
    }

    // ------------------------------------------------------------------ the demo drive's tyres

    @Test fun demoTyresWarmUpAndShowEveryKindOfReading() {
        val demo = DemoTyres(1_000_000L)
        val m = TyreMonitor(demo.setup)
        var at = -1.0
        while (at < 600) {
            val next = at + 1
            m.onMotion(next > DemoTyres.START_S, 1_000_000L + (next * 1000).toLong())
            demo.feed(m, at, next, 0)
            at = next
        }
        val s = m.state(600_000, 1_600_000, demo = true)
        assertEquals(Wheel.entries.toSet(), s.wheels.keys)
        val fl = s.wheels.getValue(Wheel.FL)
        assertEquals(32.8, fl.coldKpa!! / KPA_PER_PSI, 0.1)
        assertEquals(5.7, fl.gainKpa!! / KPA_PER_PSI, 0.1)
        assertTrue(s.wheels.values.all { (it.gainKpa ?: 0.0) <= fl.gainKpa!! })
        assertEquals(TyreAlert.SLOW_LEAK, s.wheels.getValue(Wheel.RL).alert)
        assertTrue(s.wheels.getValue(Wheel.RR).batteryLow)
        assertEquals(Wheel.RL, s.worst()!!.wheel)
        assertEquals(listOf(TyreAlert.SLOW_LEAK), m.drainEvents().map { (it as TyreEvent.Alert).alert })
    }
}
