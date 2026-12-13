package com.blacktube.app.download

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

enum class EntryState { Pending, Running, Done, Failed, Skipped }

data class EntryStatus(val id: String, val title: String, val state: EntryState = EntryState.Pending)

data class JobState(val entries: List<EntryStatus> = emptyList(), val paused: Boolean = false)

class SkippedException : Exception("Skipped")

/** Live, in-memory control surface shared between a [DownloadWorker] and the UI (pause/resume, skip entries). */
class JobControl(initial: List<EntryStatus> = emptyList()) {
    val state = MutableStateFlow(JobState(initial))
    @Volatile var killProcess: () -> Unit = {}
    /** Set when the user cancelled the download from the app, so partial files can be discarded (otherwise they are kept for resuming). */
    @Volatile var userCancelled = false
    @Volatile var pauseCount = 0
        private set

    val paused get() = state.value.paused

    fun setEntriesIfEmpty(list: List<EntryStatus>) = state.update { if (it.entries.isEmpty()) it.copy(entries = list) else it }
    fun entry(id: String) = state.value.entries.firstOrNull { it.id == id }
    fun isSkipped(id: String) = entry(id)?.state == EntryState.Skipped

    fun mark(id: String, to: EntryState) = state.update { s ->
        s.copy(entries = s.entries.map { if (it.id == id && it.state != EntryState.Skipped) it.copy(state = to) else it })
    }

    fun rename(id: String, title: String) = state.update { s -> s.copy(entries = s.entries.map { if (it.id == id) it.copy(title = title) else it }) }

    fun pause() { pauseCount++; state.update { it.copy(paused = true) }; killProcess() }
    fun resume() = state.update { it.copy(paused = false) }

    /** Marks a pending entry as skipped, or aborts the running one so the worker moves on. */
    fun skip(id: String) {
        val before = entry(id)?.state ?: return
        if (before != EntryState.Pending && before != EntryState.Running) return
        state.update { s -> s.copy(entries = s.entries.map { if (it.id == id) it.copy(state = EntryState.Skipped) else it }) }
        if (before == EntryState.Running) killProcess()
    }

    /** Puts a skipped or failed entry back at the end of the queue so the worker downloads it again. */
    fun requeue(id: String) = state.update { s ->
        val e = s.entries.firstOrNull { it.id == id } ?: return@update s
        if (e.state != EntryState.Skipped && e.state != EntryState.Failed) s
        else s.copy(entries = s.entries.filter { it.id != id } + e.copy(state = EntryState.Pending))
    }

    /** Entries still to download; a stale Running one (left by an interrupted attempt) counts too. */
    fun todo() = state.value.entries.filter { it.state == EntryState.Pending || it.state == EntryState.Running }
    fun nextPending() = todo().firstOrNull()

    /** Suspends while paused; throws [SkippedException] if the entry was skipped in the meantime. */
    suspend fun awaitRunnable(id: String) {
        state.first { !it.paused || it.entries.firstOrNull { e -> e.id == id }?.state == EntryState.Skipped }
        if (isSkipped(id)) throw SkippedException()
    }
}

class DownloadJobs {
    private val controls = MutableStateFlow<Map<String, JobControl>>(emptyMap())

    fun get(id: String, initial: List<EntryStatus> = emptyList()): JobControl {
        controls.value[id]?.let { return it }
        return controls.updateAndGet { if (id in it) it else it + (id to JobControl(initial)) }.getValue(id)
    }

    fun peek(id: String) = controls.value[id]
    fun all() = controls.value.values.toList()

    @OptIn(ExperimentalCoroutinesApi::class)
    val states: Flow<Map<String, JobState>> = controls.flatMapLatest { map ->
        if (map.isEmpty()) flowOf(emptyMap())
        else combine(map.map { (id, c) -> c.state.map { id to it } }) { it.toMap() }
    }
}
