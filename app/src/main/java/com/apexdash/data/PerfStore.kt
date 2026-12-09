package com.apexdash.data

import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.PerfResult
import com.apexdash.core.perf.TimeSlip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class PerfBook(
    val best: Map<PerfKind, PerfResult> = emptyMap(),
    val last: Map<PerfKind, PerfResult> = emptyMap(),
    val history: List<PerfResult> = emptyList(),
    /** The last drag-strip slip, and how many there have been. */
    val slip: TimeSlip? = null,
    val slips: Int = 0,
)

/** Best and latest drag-timer results across all drives. Demo results stay in memory only. */
class PerfStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _real = MutableStateFlow(load())
    private val _demo = MutableStateFlow(PerfBook())
    val real: StateFlow<PerfBook> = _real
    val demo: StateFlow<PerfBook> = _demo

    fun record(result: PerfResult, demo: Boolean) {
        val flow = if (demo) _demo else _real
        val book = flow.value
        val prevBest = book.best[result.kind]
        val better = prevBest == null || when (result.kind) {
            PerfKind.SIXTY_ZERO -> result.distanceM < prevBest.distanceM
            else -> result.timeMs < prevBest.timeMs
        }
        flow.value = book.copy(
            best = if (better) book.best + (result.kind to result) else book.best,
            last = book.last + (result.kind to result),
            history = (listOf(result) + book.history).take(60),
        )
        if (!demo) persist()
    }

    fun recordSlip(slip: TimeSlip, demo: Boolean) {
        val flow = if (demo) _demo else _real
        val n = flow.value.slips + 1
        flow.value = flow.value.copy(slip = slip.copy(number = n), slips = n)
        if (!demo) persist()
    }

    fun isBest(result: PerfResult, demo: Boolean): Boolean =
        (if (demo) _demo else _real).value.best[result.kind] == result

    fun clear() {
        _real.value = PerfBook()
        _demo.value = PerfBook()
        persist()
    }

    private fun load(): PerfBook = try {
        if (file.exists()) json.decodeFromString(PerfBook.serializer(), file.readText()) else PerfBook()
    } catch (e: Exception) {
        PerfBook()
    }

    private fun persist() {
        try {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(PerfBook.serializer(), _real.value))
        } catch (_: Exception) {
        }
    }
}
