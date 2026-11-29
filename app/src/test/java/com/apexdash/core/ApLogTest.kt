package com.apexdash.core

import com.apexdash.core.aplog.ApAlign
import com.apexdash.core.aplog.ApLogParser
import com.apexdash.core.aplog.ApRole
import com.apexdash.core.sim.DemoDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.util.Locale
import kotlin.math.roundToInt

/** Accessport datalog import: parsing and lining a log up with a GPS drive. */
class ApLogTest {

    private val sample = """
        Time (sec),Boost (psi),Coolant Temp (F),Dyn Adv Mult (DAM),Feedback Knock (°),Gear Position (Gear),RPM (RPM),Throttle Pos (%),Vehicle Speed (mph),AP Info:[AP3-SUB-004 v1.7.4.0][2006 WRX]
        0.00,-10.2,180,1.000,0.00,1,812,0.0,0
        0.07,-9.8,180,1.000,0.00,1,830,2.4,0
        0.15,4.5,181,1.000,-1.41,2,3550,100.0,31
    """.trimIndent()

    @Test fun parsesAnAccessportLog() {
        val log = ApLogParser.parse(StringReader("﻿" + sample))
        assertEquals(3, log.size)
        assertEquals(8, log.channels.size)
        val boost = log.channel(ApRole.BOOST)!!
        assertEquals("psi", boost.unit)
        assertEquals(-10.2f, boost.values[0], 1e-4f)
        val rpm = log.channel(ApRole.RPM)!!
        assertEquals(2190f, log.valueAt(rpm, 0.11), 0.5f)
        val gear = log.channel(ApRole.GEAR)!!
        assertEquals(2f, log.valueAt(gear, 0.12, stepwise = true), 0f)
        assertEquals("DAM", log.channel(ApRole.DAM)!!.unit)
        assertEquals(-1.41f, log.channel(ApRole.KNOCK)!!.values[2], 1e-4f)
        assertEquals(31 * 0.44704f, log.speedMps()!![2], 1e-3f)
        assertTrue(log.valueAt(rpm, 5.0).isNaN())
        assertEquals("−10.2", ApRole.BOOST.format(-10.2f))
    }

    @Test fun logWithoutSpeedCannotBeLinedUp() {
        val log = ApLogParser.parse(StringReader("Time (sec),RPM (RPM)\n0,800\n0.1,900\n"))
        assertNull(log.speedMps())
    }

    @Test fun findsWhereALogSitsInADrive() {
        // The drive: built-in GPS at 1 Hz with noise. The log: 20 Hz, starting 37.3 s into the drive,
        // with a speed sensor that reads 3 % high and whole-mph resolution, like a real car.
        val start = 1_000_000L
        val gps = DemoDrive(rateHz = 1.0, noise = true).fixes(start, 0L).takeWhile { it.elapsedMs - start <= 420_000 }.toList()
        val truth = DemoDrive(rateHz = 20.0, noise = false).fixes(start, 0L).takeWhile { it.elapsedMs - start <= 420_000 }.toList()
        val logStart = 37.3
        val csv = StringBuilder("Time (sec),RPM (RPM),Vehicle Speed (mph)\n")
        for (f in truth) {
            val t = (f.elapsedMs - start) / 1000.0 - logStart
            if (t < 0 || t > 240) continue
            val mph = ((f.speedMps ?: 0.0) * MPS_TO_MPH * 1.03).roundToInt()
            csv.append(String.format(Locale.US, "%.2f,%d,%d\n", t, 800 + mph * 60, mph))
        }
        val log = ApLogParser.parse(StringReader(csv.toString()))
        val speed = log.speedMps()!!
        val result = ApAlign.align(
            DoubleArray(gps.size) { (gps[it].elapsedMs - start) / 1000.0 },
            DoubleArray(gps.size) { gps[it].speedMps ?: 0.0 },
            DoubleArray(log.size) { log.timesS[it].toDouble() },
            DoubleArray(log.size) { speed[it].toDouble() },
        )
        assertNotNull(result)
        assertEquals(logStart, result!!.offsetS, 0.15)
        assertEquals(1 / 1.03, result.speedScale, 0.015)
        assertTrue("rms ${result.rmsMps}", result.rmsMps < 0.6)
    }

    @Test fun parkedLogDoesNotMatch() {
        val start = 1_000_000L
        val gps = DemoDrive(rateHz = 1.0, noise = true).fixes(start, 0L).takeWhile { it.elapsedMs - start <= 300_000 }.toList()
        val logT = DoubleArray(600) { it * 0.1 }
        val result = ApAlign.align(
            DoubleArray(gps.size) { (gps[it].elapsedMs - start) / 1000.0 },
            DoubleArray(gps.size) { gps[it].speedMps ?: 0.0 },
            logT,
            DoubleArray(600),
        )
        assertNull(result)
    }
}
