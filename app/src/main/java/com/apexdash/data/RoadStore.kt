package com.apexdash.data

import com.apexdash.core.model.SessionMeta
import com.apexdash.core.road.RoadLearner
import com.apexdash.core.road.RoadMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * The roads in your saved drives (roads.bin), for the co-driver. Each drive is learned once, when it's
 * finished. Delete a drive and the roads only it knew are forgotten with it: they're worked out again
 * from the drives that are left. Nothing happens until [start], so it costs nothing while no page has the co-driver.
 */
class RoadStore(private val file: File, private val sessions: SessionStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val learned = LinkedHashSet<String>()
    private val _roads = MutableStateFlow<RoadMemory?>(null)

    /** Null until the saved drives have been read. Never changes once published: a new one replaces it. */
    val roads: StateFlow<RoadMemory?> = _roads
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            var memory = load()
            sessions.awaitLoaded()
            sessions.sessions.collect { memory = update(memory, it) }
        }
    }

    /**
     * A drive is being deleted. While the co-driver is in use it notices by itself; otherwise the file goes, so
     * where you've been never outlives the drive. It's worked out again if the co-driver comes back.
     */
    fun driveDeleted() {
        if (!started) scope.launch { file.delete() }
    }

    private fun update(memory: RoadMemory?, list: List<SessionMeta>): RoadMemory {
        val drives = list.filter { !it.inProgress && !it.demo }
        val ids = drives.mapTo(HashSet()) { it.id }
        var roads = memory
        if (roads == null || learned.any { it !in ids }) {
            learned.clear()
            roads = RoadMemory()
        }
        val unread = drives.filter { it.id !in learned }.sortedBy { it.startUtc }
        if (unread.isNotEmpty()) {
            if (roads === _roads.value) roads = roads.copy()
            for (d in unread) {
                val samples = try {
                    sessions.samples(d.id)
                } catch (e: Exception) {
                    emptyList()
                }
                val learner = RoadLearner(roads)
                samples.forEach { learner.onFix(it.fix) }
                learned += d.id
            }
        }
        if (roads !== memory || unread.isNotEmpty()) save(roads)
        _roads.value = roads
        return roads
    }

    private fun load(): RoadMemory? = try {
        if (!file.exists()) null else DataInputStream(file.inputStream().buffered()).use { d ->
            if (d.readInt() != MAGIC || d.readInt() != VERSION) throw IOException("Another version")
            repeat(d.readInt()) { learned += d.readUTF() }
            RoadMemory.read(d)
        }
    } catch (e: Exception) {
        learned.clear()
        null
    }

    private fun save(roads: RoadMemory) {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { d ->
                d.writeInt(MAGIC)
                d.writeInt(VERSION)
                d.writeInt(learned.size)
                learned.forEach { d.writeUTF(it) }
                roads.write(d)
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (_: Exception) {
        }
    }

    private companion object {
        const val MAGIC = 0x41505852 // "APXR"

        /** Goes up when what's learned from a drive changes, so every drive is read again. */
        const val VERSION = 1
    }
}
