package com.apexdash.data

import com.apexdash.core.aplog.ApImport
import com.apexdash.core.aplog.ApLogParser
import com.apexdash.core.aplog.ApOverlay
import com.apexdash.core.model.SessionMeta
import com.apexdash.core.storage.Sample
import com.apexdash.core.storage.SampleCodec
import com.apexdash.core.trip.TripComputer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Sessions live in files/sessions/<id>/ as samples.bin (append-only) + meta.json.
 * All disk work happens on one background thread, in order.
 */
class SessionStore(private val root: File) {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "apex-io").apply { isDaemon = true } }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _sessions = MutableStateFlow<List<SessionMeta>>(emptyList())
    val sessions: StateFlow<List<SessionMeta>> = _sessions
    private val loaded = CompletableDeferred<Unit>()

    /** Waits for the list to be read at start-up: before that it's empty, which doesn't mean there are no drives. */
    suspend fun awaitLoaded() = loaded.await()

    init {
        root.mkdirs()
    }

    /** Close out anything a crash or power cut left open, then load the list. */
    fun recover() = io.execute {
        root.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            val meta = readMeta(dir)
            when {
                meta == null && File(dir, SAMPLES).length() <= HEADER_BYTES -> dir.deleteRecursively()
                meta == null -> rebuildMeta(dir)?.let { writeMeta(dir, it) }
                meta.inProgress -> writeMeta(dir, meta.copy(inProgress = false))
            }
        }
        _sessions.value = loadAll()
        loaded.complete(Unit)
    }

    fun refresh() = io.execute {
        _sessions.value = loadAll()
        loaded.complete(Unit)
    }

    fun begin(id: String, startElapsedMs: Long, startUtcMs: Long): Recorder = Recorder(id, File(root, id), startElapsedMs, startUtcMs)

    /** Blocking: call from a background dispatcher. */
    fun samples(id: String): List<Sample> {
        val f = File(File(root, id), SAMPLES)
        if (!f.exists()) return emptyList()
        return f.inputStream().use { SampleCodec.read(it) }
    }

    fun meta(id: String): SessionMeta? = readMeta(File(root, id))

    /** Blocking: rewrite a finished session's summary (e.g. after re-timing it). */
    fun saveMeta(meta: SessionMeta) {
        writeMeta(File(root, meta.id), meta)
        _sessions.value = loadAll()
    }

    /** Blocking: stores an imported Accessport log (the original CSV, untouched) and where it lines up. */
    fun saveApLog(id: String, csv: String, import: ApImport) {
        val dir = File(root, id)
        dir.mkdirs()
        File(dir, AP_CSV).writeText(csv)
        File(dir, AP_META).writeText(json.encodeToString(ApImport.serializer(), import))
    }

    /** Blocking: the drive's imported Accessport log, parsed, or null if there isn't one. */
    fun apLog(id: String): ApOverlay? = try {
        val dir = File(root, id)
        val metaFile = File(dir, AP_META)
        val csvFile = File(dir, AP_CSV)
        if (!metaFile.exists() || !csvFile.exists()) null else {
            val import = json.decodeFromString(ApImport.serializer(), metaFile.readText())
            val log = csvFile.bufferedReader().use { ApLogParser.parse(it) }
            ApOverlay(log, import)
        }
    } catch (e: Exception) {
        null
    }

    /** Blocking. */
    fun deleteApLog(id: String) {
        val dir = File(root, id)
        File(dir, AP_CSV).delete()
        File(dir, AP_META).delete()
    }

    fun delete(id: String) = io.execute {
        File(root, id).deleteRecursively()
        _sessions.value = loadAll()
    }

    fun deleteAll() = io.execute {
        root.listFiles()?.forEach { it.deleteRecursively() }
        _sessions.value = emptyList()
    }

    /** Demo drives are kept for trying out replay, but only the latest few. */
    fun pruneDemo(keep: Int) = io.execute {
        loadAll().filter { it.demo && !it.inProgress }.drop(keep).forEach { File(root, it.id).deleteRecursively() }
        _sessions.value = loadAll()
    }

    fun totalBytes(): Long = root.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    inner class Recorder(val id: String, private val dir: File, startElapsedMs: Long, startUtcMs: Long) {
        @Volatile private var writer: SampleCodec.Writer? = null
        var count = 0
            private set

        init {
            io.execute {
                dir.mkdirs()
                writer = SampleCodec.Writer(FileOutputStream(File(dir, SAMPLES)), startElapsedMs, startUtcMs)
            }
        }

        fun write(fix: com.apexdash.core.model.Fix, g: com.apexdash.core.model.GVec, imu: Boolean) {
            count++
            io.execute { writer?.write(fix, g, imu) }
        }

        fun checkpoint(meta: SessionMeta) = io.execute {
            writer?.flush()
            writeMeta(dir, meta)
            _sessions.value = loadAll()
        }

        fun finish(meta: SessionMeta, keep: Boolean) = io.execute {
            writer?.close()
            writer = null
            if (keep) writeMeta(dir, meta) else dir.deleteRecursively()
            _sessions.value = loadAll()
        }
    }

    private fun loadAll(): List<SessionMeta> =
        root.listFiles()?.filter { it.isDirectory }?.mapNotNull { readMeta(it) }?.sortedByDescending { it.startUtc } ?: emptyList()

    private fun readMeta(dir: File): SessionMeta? = try {
        val f = File(dir, META)
        if (f.exists()) json.decodeFromString(SessionMeta.serializer(), f.readText()) else null
    } catch (e: Exception) {
        null
    }

    private fun writeMeta(dir: File, meta: SessionMeta) {
        dir.mkdirs()
        val tmp = File(dir, "$META.tmp")
        tmp.writeText(json.encodeToString(SessionMeta.serializer(), meta))
        val target = File(dir, META)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    /** Minimal summary for a session whose meta never got written (e.g. power cut on the first minute). */
    private fun rebuildMeta(dir: File): SessionMeta? = try {
        val samples = File(dir, SAMPLES).inputStream().use { SampleCodec.read(it) }
        if (samples.size < 2) null else {
            val trip = TripComputer()
            samples.forEach {
                trip.onFix(it.fix, it.fix.speedMps ?: 0.0)
                trip.onG(it.g, it.fix.speedMps ?: 0.0)
            }
            val info = trip.info()
            SessionMeta(
                id = dir.name,
                startUtc = samples.first().fix.utcMs,
                endUtc = samples.last().fix.utcMs,
                distanceM = info.distanceM,
                movingMs = info.movingMs,
                durationMs = info.durationMs,
                maxSpeedMps = info.maxSpeedMps,
                peakG = trip.peak.combined,
                samples = samples.size,
                demo = dir.name.endsWith("-demo"),
            )
        }
    } catch (e: Exception) {
        null
    }

    companion object {
        const val SAMPLES = "samples.bin"
        const val META = "meta.json"
        const val AP_CSV = "accessport.csv"
        const val AP_META = "accessport.json"
        private const val HEADER_BYTES = 22L
    }
}
