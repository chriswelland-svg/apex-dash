package com.apexdash.data

import com.apexdash.core.UnitSystem
import com.apexdash.core.MPH_TO_MPS
import com.apexdash.core.model.GVec
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.PerfResult
import com.apexdash.core.model.SessionMeta
import com.apexdash.core.perf.TimeSlip
import com.apexdash.core.road.RoadMemory
import com.apexdash.core.sim.DemoDrive
import com.apexdash.core.trip.SpeedAlarm
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The files 1.9 adds, and the start-up order they depend on. */
class StoresTest {
    @get:Rule val dir = TemporaryFolder()

    private fun <T> wait(flow: StateFlow<T>, until: (T) -> Boolean): T = runBlocking { withTimeout(20_000) { flow.first { until(it) } } }

    /** Saves part of a lap of the demo circuit as if it had really been driven. */
    private fun save(store: SessionStore, id: String, fromS: Double, toS: Double, startUtc: Long) {
        val fixes = DemoDrive(rateHz = 1.0, seed = 5).fixes(0, startUtc).takeWhile { it.elapsedMs <= toS * 1000 }.filter { it.elapsedMs >= fromS * 1000 }.toList()
        val rec = store.begin(id, fixes.first().elapsedMs, fixes.first().utcMs)
        fixes.forEach { rec.write(it, GVec(0.1, 0.4), false) }
        rec.finish(SessionMeta(id, startUtc, startUtc + 60_000, distanceM = 900.0, samples = fixes.size), keep = true)
    }

    @Test fun roadsComeFromSavedDrivesAndGoWithThem() {
        val root = File(dir.root, "sessions")
        val file = File(dir.root, "roads.bin")
        val sessions = SessionStore(root)
        save(sessions, "one", 8.0, 45.0, 1_000)
        val roads = RoadStore(file, sessions)
        assertNull("nothing is read until it's needed", roads.roads.value)
        assertFalse(file.exists())
        roads.start()
        sessions.recover()
        val first = wait(roads.roads) { it != null }!!
        assertTrue("${first.lengthM} m", first.lengthM > 500)

        // Another drive adds its road, without changing the memory someone may be reading.
        val was = first.lengthM
        save(sessions, "two", 45.0, 80.0, 2_000)
        val second = wait(roads.roads) { it !== first }!!
        assertTrue(second.lengthM > was + 400)
        assertEquals(was, first.lengthM, 0.0)

        // A fresh start reads the file, not the drives: it's the same without them being learned again.
        val again = RoadStore(file, SessionStore(root).also { it.recover() }).also { it.start() }
        assertEquals(second.lengthM, wait(again.roads) { it != null }!!.lengthM, 0.5)

        // Delete a drive and what only it knew is gone.
        sessions.delete("one")
        val third = wait(roads.roads) { it !== second }!!
        assertTrue("${third.lengthM} of ${second.lengthM} m left", third.lengthM < second.lengthM - 400)
        sessions.deleteAll()
        assertEquals(0.0, wait(roads.roads) { it !== third }!!.lengthM, 0.0)
    }

    /** With the co-driver off every page nothing is watching the drives, so deleting one has to take the file with it. */
    @Test fun rememberedRoadsNeverOutliveADeletedDrive() {
        val file = File(dir.root, "roads.bin").apply { writeText("roads") }
        RoadStore(file, SessionStore(File(dir.root, "sessions"))).driveDeleted()
        runBlocking { withTimeout(5_000) { while (file.exists()) delay(10) } }
        assertFalse(file.exists())
    }

    @Test fun demoDrivesArentRoads() {
        val sessions = SessionStore(File(dir.root, "sessions"))
        val rec = sessions.begin("x-demo", 0, 0)
        DemoDrive(rateHz = 1.0).fixes(0, 0).takeWhile { it.elapsedMs < 60_000 }.forEach { rec.write(it, GVec.ZERO, false) }
        rec.finish(SessionMeta("x-demo", 0, 60_000, samples = 60, demo = true), keep = true)
        val roads = RoadStore(File(dir.root, "roads.bin"), sessions).also { it.start() }
        sessions.recover()
        assertEquals(0.0, wait(roads.roads) { it != null }!!.lengthM, 0.0)
    }

    @Test fun aBrokenRoadFileIsWorkedOutAgain() {
        val file = File(dir.root, "roads.bin").apply { writeBytes(ByteArray(300) { (it * 7).toByte() }) }
        val sessions = SessionStore(File(dir.root, "sessions"))
        save(sessions, "one", 8.0, 45.0, 1_000)
        val roads = RoadStore(file, sessions).also { it.start() }
        sessions.recover()
        assertTrue(wait<RoadMemory?>(roads.roads) { it != null }!!.lengthM > 500)
    }

    /** Before the list of drives has been read it's empty, which used to throw every summary away at each start. */
    @Test fun recordsWaitForTheDrivesToBeRead() {
        val root = File(dir.root, "sessions")
        val file = File(dir.root, "records.json")
        val sessions = SessionStore(root)
        save(sessions, "one", 8.0, 45.0, 1_000)
        val before = RecordStore(file, sessions).also { it.start() }
        sessions.recover()
        wait(before.records) { it != null && it.drives.size == 1 }
        runBlocking { withTimeout(5_000) { while (!file.exists()) delay(20) } }
        val saved = file.readText()
        assertTrue(saved.contains("\"one\""))

        val next = SessionStore(root)
        val after = RecordStore(file, next).also { it.start() }
        runBlocking { delay(300) }
        assertEquals("left alone until the drives are read", saved, file.readText())
        assertNull(after.records.value)
        next.recover()
        val records = wait(after.records) { it != null }!!
        assertEquals(1, records.drives.size)
        assertEquals("the G it held came along", 0.41f, records.held[0], 0.02f)
    }

    @Test fun slipsAreNumberedAndKeptWithTheBests() {
        val file = File(dir.root, "perf.json")
        val store = PerfStore(file)
        store.record(PerfResult(PerfKind.ZERO_60, 5_600, 90.0, null, 1, 10.0), demo = false)
        store.recordSlip(TimeSlip(utcMs = 5, sixtyFt = 2_100, quarter = 14_200), demo = false)
        store.record(PerfResult(PerfKind.ZERO_60, 5_500, 90.0, null, 2, 10.0), demo = false)
        store.recordSlip(TimeSlip(utcMs = 9, sixtyFt = 2_050, quarter = 14_100), demo = false)
        val book = PerfStore(file).real.value
        assertEquals(2, book.slip!!.number)
        assertEquals(14_100L, book.slip!!.quarter)
        assertEquals(5_500L, book.best[PerfKind.ZERO_60]!!.timeMs)
        assertNull("the demo's are its own", store.demo.value.slip)
    }

    @Test fun theSpeedAlarmStepsInRoundNumbers() {
        val mph = 80 * MPH_TO_MPS
        assertEquals(85 * MPH_TO_MPS, SpeedAlarm.step(mph, true, UnitSystem.IMPERIAL), 1e-6)
        assertEquals(75 * MPH_TO_MPS, SpeedAlarm.step(mph, false, UnitSystem.IMPERIAL), 1e-6)
        // 80 mph is 128.7 km/h: the next ones are 130 and 120.
        assertEquals(130 / 3.6, SpeedAlarm.step(mph, true, UnitSystem.METRIC), 1e-6)
        assertEquals(120 / 3.6, SpeedAlarm.step(mph, false, UnitSystem.METRIC), 1e-6)
        var v = mph
        repeat(60) { v = SpeedAlarm.step(v, true, UnitSystem.IMPERIAL) }
        assertEquals(160 * MPH_TO_MPS, v, 1e-6)
        repeat(60) { v = SpeedAlarm.step(v, false, UnitSystem.IMPERIAL) }
        assertEquals(20 * MPH_TO_MPS, v, 1e-6)
    }
}
