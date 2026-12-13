package com.blacktube.app.download

import com.blacktube.app.data.MediaRepository
import com.blacktube.app.data.SettingsRepository
import com.blacktube.app.ui.screens.resolveShortLink
import com.blacktube.app.ui.screens.soundCloudLikesUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class ScTrack(val id: String, val title: String)

data class SyncResult(val likes: Int, val matched: Int, val missing: Int, val blocked: Int = 0, val at: Long)

sealed interface SyncState {
    data object Idle : SyncState
    data object Syncing : SyncState
    /** [queued] tracks were sent to the downloader; [busy] means queueing was skipped because downloads are already running. */
    data class Done(val result: SyncResult, val queued: Int, val busy: Boolean = false) : SyncState
    data class Failed(val message: String) : SyncState
}

/** Compares the user's public SoundCloud likes with the library and queues the missing tracks as mp3 downloads. */
class SoundCloudSync(
    private val settings: SettingsRepository,
    private val repository: MediaRepository,
    private val ytDlp: YtDlpEngine,
    private val downloads: DownloadScheduler,
) {
    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state

    /** Last successful sync, persisted so the summary survives restarts. */
    val lastResult = settings.scSyncResult.map { it?.toSyncResult() }

    /** Likes from the last sync, for the selection list. */
    val tracks = settings.soundCloudTracks.map { raw ->
        raw.lines().mapNotNull { l -> l.split("\t", limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { ScTrack(it[0], it[1]) } }
    }

    suspend fun sync() {
        if (_state.value == SyncState.Syncing) return
        val input = settings.soundCloudUser.first().trim().let { if (it.contains("on.soundcloud.com")) resolveShortLink("https://" + it.substring(it.indexOf("on.soundcloud.com"))) else it }
        val url = soundCloudLikesUrl(input) ?: return
        _state.value = SyncState.Syncing
        try {
            val fetched = ytDlp.fetchPlaylist(url, limit = 10_000)
            val meta = fetched.copy(entries = fetched.entries.filter { "/sets/" !in it.id }.map { e ->
                if (e.id.startsWith("http") || e.trackId.isNullOrBlank()) e else e.copy(id = "https://api.soundcloud.com/tracks/${e.trackId}")
            })
            settings.setSoundCloudTracks(meta.entries.filter { it.trackId != null }.joinToString("\n") { "${it.trackId}\t${it.title.replace('\n', ' ').replace('\t', ' ')}" })
            val library = repository.videoIds("mp3").toSet()
            val blocked = settings.soundCloudBlocked.first()
            val unmatched = meta.entries.filter { e -> e.trackId == null || e.trackId !in library }
            val excluded = settings.soundCloudExcluded.first()
            val missing = unmatched.filter { e -> e.trackId == null || (e.trackId !in blocked && e.trackId !in excluded) }
            val result = SyncResult(meta.entries.size, meta.entries.size - unmatched.size, missing.size, unmatched.count { it.trackId != null && it.trackId in blocked }, System.currentTimeMillis())
            settings.setScSyncResult(result.serialize())
            val busy = downloads.remaining.first() > 0
            val queued = if (missing.isNotEmpty() && !busy) {
                downloads.enqueue(
                    url, audioOnly = true, name = meta.title, playlist = true,
                    ids = missing.map { it.id }, playlistTitle = meta.title,
                    titles = missing.associate { it.id to it.title },
                )
                missing.size
            } else 0
            _state.value = SyncState.Done(result, queued, busy && missing.isNotEmpty())
        } catch (e: CancellationException) {
            _state.value = SyncState.Idle
            throw e
        } catch (e: Exception) {
            _state.value = SyncState.Failed(e.message?.take(200) ?: "Sync failed")
        }
    }
}

private fun SyncResult.serialize() = "$likes|$matched|$missing|$blocked|$at"
private fun String.toSyncResult() = split("|").let { p ->
    runCatching {
        if (p.size == 4) SyncResult(p[0].toInt(), p[1].toInt(), p[2].toInt(), at = p[3].toLong())
        else if (p.size == 5) SyncResult(p[0].toInt(), p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toLong())
        else null
    }.getOrNull()
}
