package com.apexdash.core.storage

import com.apexdash.core.model.Fix
import com.apexdash.core.model.GVec
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.roundToInt

/** One recorded point: the GPS fix plus the G-force the app showed at that moment. */
data class Sample(val fix: Fix, val g: GVec, val imu: Boolean)

/**
 * Append-only binary log, 28 bytes per sample (about 100 KB per hour at 1 Hz).
 * Records are fixed-size, so a file cut short by a crash or power loss is still readable
 * up to the last complete record.
 */
object SampleCodec {
    private const val MAGIC = 0x41505831 // "APX1"
    const val VERSION: Short = 1
    const val RECORD_BYTES = 28
    private const val U16_NONE = 0xFFFF
    private const val I32_NONE = Int.MIN_VALUE

    class Writer(out: OutputStream, private val startElapsedMs: Long, startUtcMs: Long) : Closeable {
        private val data = DataOutputStream(BufferedOutputStream(out, 16 * 1024))
        var count = 0
            private set

        init {
            data.writeInt(MAGIC)
            data.writeShort(VERSION.toInt())
            data.writeLong(startElapsedMs)
            data.writeLong(startUtcMs)
        }

        fun write(fix: Fix, g: GVec, imu: Boolean) {
            data.writeInt((fix.elapsedMs - startElapsedMs).toInt())
            data.writeInt((fix.lat * 1e7).roundToInt())
            data.writeInt((fix.lon * 1e7).roundToInt())
            data.writeInt(fix.altM?.let { (it * 10).roundToInt() } ?: I32_NONE)
            data.writeShort(fix.speedMps?.let { (it * 100).roundToInt().coerceIn(0, U16_NONE - 1) } ?: U16_NONE)
            data.writeShort(fix.bearingDeg?.let { (((it % 360) + 360) % 360 * 100).roundToInt().coerceIn(0, 35_999) } ?: U16_NONE)
            data.writeShort(fix.accuracyM?.let { (it * 10).roundToInt().coerceIn(0, U16_NONE - 1) } ?: U16_NONE)
            data.writeShort((g.lon * 1000).roundToInt().coerceIn(-32_000, 32_000))
            data.writeShort((g.lat * 1000).roundToInt().coerceIn(-32_000, 32_000))
            data.writeByte((fix.satellites ?: 255).coerceIn(0, 255))
            data.writeByte(if (imu) 1 else 0)
            count++
        }

        fun flush() = data.flush()

        override fun close() = data.close()
    }

    data class Header(val startElapsedMs: Long, val startUtcMs: Long)

    fun read(input: InputStream, onHeader: (Header) -> Unit = {}): List<Sample> {
        val data = DataInputStream(BufferedInputStream(input, 16 * 1024))
        val magic = try { data.readInt() } catch (e: EOFException) { return emptyList() }
        if (magic != MAGIC) throw IOException("Not an Apex session file")
        data.readShort()
        val header = Header(data.readLong(), data.readLong())
        onHeader(header)
        val out = ArrayList<Sample>(4096)
        val rec = ByteArray(RECORD_BYTES)
        while (true) {
            if (!readFully(data, rec)) break
            val r = DataInputStream(rec.inputStream())
            val dt = r.readInt()
            val lat = r.readInt() / 1e7
            val lon = r.readInt() / 1e7
            val alt = r.readInt().let { if (it == I32_NONE) null else it / 10.0 }
            val speed = r.readUnsignedShort().let { if (it == U16_NONE) null else it / 100.0 }
            val bearing = r.readUnsignedShort().let { if (it == U16_NONE) null else it / 100.0 }
            val acc = r.readUnsignedShort().let { if (it == U16_NONE) null else it / 10.0 }
            val gLon = r.readShort() / 1000.0
            val gLat = r.readShort() / 1000.0
            val sats = r.readUnsignedByte().let { if (it == 255) null else it }
            val flags = r.readUnsignedByte()
            val elapsed = header.startElapsedMs + dt
            out += Sample(
                Fix(elapsed, header.startUtcMs + dt, lat, lon, alt, speed, bearing, acc, sats),
                GVec(gLon, gLat),
                flags and 1 == 1,
            )
        }
        return out
    }

    /** Reads exactly buf.size bytes; returns false on a clean or partial end of file. */
    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) return false
            off += n
        }
        return true
    }
}

object Exporters {
    private fun iso(utcMs: Long): String {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return f.format(java.util.Date(utcMs))
    }

    fun gpx(name: String, samples: List<Sample>, out: Appendable) {
        out.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        out.append("""<gpx version="1.1" creator="Apex" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
        out.append("  <trk><name>").append(escape(name)).append("</name><trkseg>\n")
        for (s in samples) {
            val f = s.fix
            out.append("    <trkpt lat=\"").append("%.7f".format(java.util.Locale.US, f.lat))
                .append("\" lon=\"").append("%.7f".format(java.util.Locale.US, f.lon)).append("\">")
            f.altM?.let { out.append("<ele>").append("%.1f".format(java.util.Locale.US, it)).append("</ele>") }
            out.append("<time>").append(iso(f.utcMs)).append("</time>")
            f.speedMps?.let { out.append("<extensions><speed>").append("%.2f".format(java.util.Locale.US, it)).append("</speed></extensions>") }
            out.append("</trkpt>\n")
        }
        out.append("  </trkseg></trk>\n</gpx>\n")
    }

    fun csv(samples: List<Sample>, out: Appendable) {
        out.append("utc,elapsed_s,lat,lon,alt_m,speed_mps,speed_mph,heading_deg,g_lon,g_lat,accuracy_m,satellites\n")
        val t0 = samples.firstOrNull()?.fix?.elapsedMs ?: 0L
        for (s in samples) {
            val f = s.fix
            out.append(iso(f.utcMs)).append(',')
                .append("%.3f".format(java.util.Locale.US, (f.elapsedMs - t0) / 1000.0)).append(',')
                .append("%.7f".format(java.util.Locale.US, f.lat)).append(',')
                .append("%.7f".format(java.util.Locale.US, f.lon)).append(',')
                .append(f.altM?.let { "%.1f".format(java.util.Locale.US, it) } ?: "").append(',')
                .append(f.speedMps?.let { "%.2f".format(java.util.Locale.US, it) } ?: "").append(',')
                .append(f.speedMps?.let { "%.1f".format(java.util.Locale.US, it * 2.2369362920544) } ?: "").append(',')
                .append(f.bearingDeg?.let { "%.1f".format(java.util.Locale.US, it) } ?: "").append(',')
                .append("%.3f".format(java.util.Locale.US, s.g.lon)).append(',')
                .append("%.3f".format(java.util.Locale.US, s.g.lat)).append(',')
                .append(f.accuracyM?.let { "%.1f".format(java.util.Locale.US, it) } ?: "").append(',')
                .append(f.satellites?.toString() ?: "").append('\n')
        }
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
