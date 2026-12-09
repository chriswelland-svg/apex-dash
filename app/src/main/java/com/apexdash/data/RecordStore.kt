package com.apexdash.data

import com.apexdash.core.analysis.DriveSummary
import com.apexdash.core.analysis.Records
import com.apexdash.core.model.SessionMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * All-time records, kept as a small summary per saved drive (records.json) so the page opens
 * instantly. A drive is summarised once, when it's first seen finished; summaries of deleted
 * drives are dropped. Follows [SessionStore.sessions], so it's always up to date.
 */
class RecordStore(private val file: File, private val sessions: SessionStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = HashMap<String, DriveSummary>()
    private val _records = MutableStateFlow<Records?>(null)
    val records: StateFlow<Records?> = _records

    fun start() {
        scope.launch {
            load()
            // The list is empty until it's been read: going by that would throw every summary away at each start.
            sessions.awaitLoaded()
            sessions.sessions.collectLatest { update(it) }
        }
    }

    private fun update(list: List<SessionMeta>) {
        val finished = list.filter { !it.inProgress }
        val ids = finished.mapTo(HashSet()) { it.id }
        var changed = cache.keys.retainAll(ids)
        for (m in finished) {
            val have = cache[m.id]
            if (have != null && have.version == DriveSummary.VERSION && have.samples == m.samples && m.samples > 0) continue
            val samples = try {
                sessions.samples(m.id)
            } catch (e: Exception) {
                continue
            }
            cache[m.id] = DriveSummary.of(m, samples)
            changed = true
        }
        if (changed) persist()
        _records.value = Records.of(cache.values)
    }

    private fun load() {
        try {
            if (file.exists()) {
                json.decodeFromString(ListSerializer(DriveSummary.serializer()), file.readText()).forEach { cache[it.id] = it }
            }
        } catch (_: Exception) {
            cache.clear()
        }
    }

    private fun persist() {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(json.encodeToString(ListSerializer(DriveSummary.serializer()), cache.values.toList()))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (_: Exception) {
        }
    }
}
