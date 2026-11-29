package com.apexdash.data

import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.geo.haversineM
import com.apexdash.core.laps.ReferenceLap
import com.apexdash.core.laps.TrackTools
import com.apexdash.core.model.Fix
import com.apexdash.core.model.GVec
import com.apexdash.core.model.Track
import com.apexdash.core.storage.SampleCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/** Saved tracks (tracks.json) plus each track's all-time best lap (<id>.ref) for cross-session delta. */
class TrackStore(private val root: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(root, "tracks.json")
    private val _tracks = MutableStateFlow(load())
    val tracks: StateFlow<List<Track>> = _tracks

    fun get(id: String): Track? = _tracks.value.firstOrNull { it.id == id }

    fun save(track: Track) {
        val list = _tracks.value.filter { it.id != track.id } + track
        _tracks.value = list.sortedBy { it.name }
        persist()
    }

    fun delete(id: String) {
        _tracks.value = _tracks.value.filter { it.id != id }
        File(root, "$id.ref").delete()
        persist()
    }

    /** [fixes] are rebased so the start line is t = 0 (see EngineEvent.NewReferenceLap). */
    fun saveReference(trackId: String, fixes: List<Fix>) {
        if (fixes.isEmpty()) return
        root.mkdirs()
        val first = fixes.first()
        FileOutputStream(File(root, "$trackId.ref")).use { out ->
            val w = SampleCodec.Writer(out, first.elapsedMs, first.utcMs)
            fixes.forEach { w.write(it, GVec.ZERO, false) }
            w.close()
        }
    }

    fun loadReference(track: Track): ReferenceLap? {
        val best = track.bestLapMs ?: return null
        val f = File(root, "${track.id}.ref")
        if (!f.exists()) return null
        return try {
            val fixes = f.inputStream().use { SampleCodec.read(it) }.map { it.fix }
            TrackTools.referenceLap(fixes, LocalProjection(track.origin.lat, track.origin.lon), 0, best)
        } catch (e: Exception) {
            null
        }
    }

    /** The saved track whose start/finish is closest to this position, if within [maxM]. */
    fun nearest(lat: Double, lon: Double, maxM: Double, includeDemo: Boolean = false): Track? =
        _tracks.value.asSequence()
            .filter { includeDemo || !it.demo }
            .map { it to haversineM(lat, lon, it.origin.lat, it.origin.lon) }
            .filter { it.second <= maxM }
            .minByOrNull { it.second }?.first

    private fun load(): List<Track> = try {
        if (file.exists()) json.decodeFromString(ListSerializer(Track.serializer()), file.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun persist() {
        root.mkdirs()
        val tmp = File(root, "tracks.json.tmp")
        tmp.writeText(json.encodeToString(ListSerializer(Track.serializer()), _tracks.value))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
