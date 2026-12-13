package com.blacktube.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.blacktube.app.AppContainer
import com.blacktube.app.data.EntryWithTrack
import com.blacktube.app.data.TrackEntity
import com.blacktube.app.download.RetryRequest
import com.blacktube.app.download.StorageSpace
import com.blacktube.app.player.PlaylistWidget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private fun startOfToday(): Long = java.util.Calendar.getInstance().apply {
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis

private fun <T> kotlinx.coroutines.flow.Flow<T>.state(vm: ViewModel, initial: T) =
    stateIn(vm.viewModelScope, SharingStarted.WhileSubscribed(5000), initial)

private fun filterPlayable(list: List<TrackEntity>, index: Int, missing: Set<Long>): Pair<List<TrackEntity>, Int>? {
    val target = list.getOrNull(index) ?: return null
    if (target.id in missing) return null
    val ok = list.filter { it.id !in missing }
    return ok to ok.indexOf(target)
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    val tracks = c.repository.allTracks.state(this, emptyList())
    private val recheck = MutableStateFlow(0)
    val missing = combine(tracks, recheck) { t, _ -> t }.mapLatest { c.repository.missingIds(it) }.state(this, emptySet())
    fun refreshMissing() { recheck.value++ }
    val sizes = tracks.mapLatest { list -> list.associate { it.id to c.repository.fileSize(it) } }.state(this, emptyMap())
    val playlists = c.repository.allPlaylists.state(this, emptyList())
    val downloads = c.downloads.downloads.state(this, emptyList())
    val resumePositions = c.repository.resumePositions.state(this, emptyMap())
    val sortPref = c.settings.librarySort.state(this, null as Pair<String, Boolean>?)
    fun saveSort(name: String, reversed: Boolean) { viewModelScope.launch { c.settings.setLibrarySort(name, reversed) } }
    fun cyclePlayMode() = c.player.cyclePlayMode()

    private val _space = MutableStateFlow<StorageSpace?>(null)
    /** Free/total space of the download volume; refreshed by [refreshSpace]. */
    val space: kotlinx.coroutines.flow.StateFlow<StorageSpace?> = _space
    fun refreshSpace() { viewModelScope.launch { _space.value = c.storage.space() } }

    init {
        viewModelScope.launch {
            combine(c.repository.allTracks, c.downloads.downloads) { t, d -> Triple(t.size, d.count { it.state.isFinished }, d.count { it.state == androidx.work.WorkInfo.State.RUNNING }) }
                .distinctUntilChanged().collect { kotlinx.coroutines.delay(300); _space.value = c.storage.space() }
        }
    }
    fun retryDownload(r: RetryRequest) { viewModelScope.launch { c.downloads.retry(r) } }

    fun play(list: List<TrackEntity>, index: Int, fromStart: Boolean = false) {
        filterPlayable(list, index, missing.value)?.let { (ok, i) -> c.player.playTracks(ok, i, fromStart) }
    }
    /** Plays all playable tracks of [list] in random order. */
    fun playShuffled(list: List<TrackEntity>) {
        val ok = list.filter { it.id !in missing.value }
        if (ok.isNotEmpty()) c.player.playTracks(ok.shuffled(), 0, fromStart = true)
    }
    fun removeMissing() = viewModelScope.launch { c.repository.removeRecords(tracks.value.filter { it.id in missing.value }) }
    fun playNext(t: TrackEntity) = c.player.playNext(t)
    fun addToQueue(t: TrackEntity) = c.player.addToQueue(t)
    fun addToPlaylist(playlistId: Long, t: TrackEntity) = viewModelScope.launch { c.repository.addToPlaylist(playlistId, t.id) }
    fun deleteFile(t: TrackEntity) = viewModelScope.launch { c.repository.deleteTrackAndFile(t) }
    fun toggleThumbnail(t: TrackEntity) = viewModelScope.launch { c.repository.setHideThumbnail(listOf(t.id), !t.hideThumbnail) }
    fun addTracksToPlaylist(playlistId: Long, ts: List<TrackEntity>) = viewModelScope.launch { ts.forEach { c.repository.addToPlaylistIfAbsent(playlistId, it.id) } }
    fun deleteFiles(ts: List<TrackEntity>) = viewModelScope.launch { ts.forEach { c.repository.deleteTrackAndFile(it) } }
    fun setHideThumbnail(ts: List<TrackEntity>, hide: Boolean) = viewModelScope.launch { c.repository.setHideThumbnail(ts.map { it.id }, hide) }
    fun renameTracks(ts: List<TrackEntity>, names: List<String>, onResult: (failed: Int) -> Unit) = viewModelScope.launch {
        onResult(ts.indices.count { !c.repository.renameTrack(ts[it], names[it]) })
    }
    fun createPlaylist(name: String, icon: String) = viewModelScope.launch { c.repository.createPlaylist(name, icon); PlaylistWidget.refreshAll(c.app) }
    fun updatePlaylist(id: Long, name: String, icon: String) = viewModelScope.launch { c.repository.updatePlaylist(id, name, icon); PlaylistWidget.refreshAll(c.app) }
    fun renameTrack(t: TrackEntity, name: String, onResult: (Boolean) -> Unit) = viewModelScope.launch { onResult(c.repository.renameTrack(t, name)) }
    fun deletePlaylist(id: Long) = viewModelScope.launch { c.repository.deletePlaylist(id); PlaylistWidget.refreshAll(c.app) }
    fun deletePlaylists(ids: Collection<Long>) = viewModelScope.launch { ids.forEach { c.repository.deletePlaylist(it) }; PlaylistWidget.refreshAll(c.app) }
    fun setPlaylistOrder(ids: List<Long>) = viewModelScope.launch { c.repository.setPlaylistOrder(ids); PlaylistWidget.refreshAll(c.app) }
    val playerState = c.player.state
    fun stopPlayback() = c.player.stop()
    fun cancelDownload(id: String) = c.downloads.cancel(id)
    fun pauseDownload(id: String) = c.downloads.pause(id)
    fun resumeDownload(id: String) = c.downloads.resume(id)
    fun skipDownloadEntry(id: String, entryId: String) = c.downloads.skip(id, entryId)
    fun requeueDownloadEntry(id: String, entryId: String) = c.downloads.requeue(id, entryId)
    fun clearFinishedDownloads() = c.downloads.clearFinished()
}

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistViewModel(private val c: AppContainer, private val id: Long) : ViewModel() {
    val playlist = c.repository.playlist(id).state(this, null)
    val entries = c.repository.entries(id).state(this, emptyList())
    val resumePositions = c.repository.resumePositions.state(this, emptyMap())
    val playerState = c.player.state
    fun stopPlayback() = c.player.stop()
    private val recheck = MutableStateFlow(0)
    val missing = combine(entries, recheck) { e, _ -> e.map { it.track } }.mapLatest { c.repository.missingIds(it) }.state(this, emptySet())
    fun refreshMissing() { recheck.value++ }

    val sizes = entries.mapLatest { list -> list.associate { it.track.id to c.repository.fileSize(it.track) } }.state(this, emptyMap())

    /** Plays [list] (the order currently shown on screen) starting at [startIndex]. */
    fun play(list: List<TrackEntity>, startIndex: Int = 0, fromStart: Boolean = false) {
        filterPlayable(list, startIndex, missing.value)?.let { (ok, i) -> c.player.playTracks(ok, i, fromStart) }
    }
    /** Plays all playable tracks of [list] in random order. */
    fun playShuffled(list: List<TrackEntity>) {
        val ok = list.filter { it.id !in missing.value }
        if (ok.isNotEmpty()) c.player.playTracks(ok.shuffled(), 0, fromStart = true)
    }
    fun setOrder(entryIds: List<Long>) = viewModelScope.launch { c.repository.setOrder(entryIds) }
    fun playNext(t: TrackEntity) = c.player.playNext(t)
    fun addToQueue(t: TrackEntity) = c.player.addToQueue(t)
    fun addAllToQueue(list: List<TrackEntity>) = c.player.addAllToQueue(list)
    fun remove(e: EntryWithTrack) = viewModelScope.launch { c.repository.removeEntry(e.entry.id) }
    fun move(from: Int, to: Int) = viewModelScope.launch { c.repository.moveEntry(id, from, to) }
    fun deleteFile(t: TrackEntity) = viewModelScope.launch { c.repository.deleteTrackAndFile(t) }
    fun toggleThumbnail(t: TrackEntity) = viewModelScope.launch { c.repository.setHideThumbnail(listOf(t.id), !t.hideThumbnail) }
    fun update(name: String, icon: String) = viewModelScope.launch { c.repository.updatePlaylist(id, name, icon); PlaylistWidget.refreshAll(c.app) }
    fun renameTrack(t: TrackEntity, name: String, onResult: (Boolean) -> Unit) = viewModelScope.launch { onResult(c.repository.renameTrack(t, name)) }
    fun delete() = viewModelScope.launch { c.repository.deletePlaylist(id) }
}

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val treeUri = c.settings.downloadTreeUri.state(this, null)
    val themeMode = c.settings.themeMode.state(this, "system")
    val dynamicColor = c.settings.dynamicColor.state(this, true)
    val heights = listOf(false, true).flatMap { s -> listOf(false, true).map { m -> (s to m) to c.settings.heightFlow(s, m).state(this, 0) } }.toMap()
    val audioQuality = c.settings.audioQuality.state(this, "0")
    val adblockUrl = c.settings.adblockRulesUrl.state(this, "")
    val playHeights = listOf(false, true).flatMap { s -> listOf(false, true).map { m -> (s to m) to c.settings.playHeightFlow(s, m).state(this, 0) } }.toMap()
    val wifiOnly = c.settings.wifiOnly.state(this, false)
    val chargingOnly = c.settings.chargingOnly.state(this, false)
    val maxConcurrent = c.settings.maxConcurrent.state(this, com.blacktube.app.data.DEFAULT_CONCURRENT_DOWNLOADS)
    val autoUpdateYtDlp = c.settings.autoUpdateYtDlp.state(this, true)
    val rememberPosition = c.settings.rememberPosition.state(this, true)
    val shortsAutoplay = c.settings.shortsAutoplay.state(this, true)
    fun setShortsAutoplay(on: Boolean) = viewModelScope.launch { c.settings.setShortsAutoplay(on) }
    val soundCloudUser = c.settings.soundCloudUser.state(this, "")
    val soundCloudAutoSync = c.settings.soundCloudAutoSync.state(this, true)
    val scSyncState = c.scSync.state
    val scLastSync = c.scSync.lastResult.state(this, null)
    val scTodayCount = c.repository.tracksAddedSince(startOfToday()).state(this, 0)
    fun setSoundCloudUser(u: String) = viewModelScope.launch { c.settings.setSoundCloudUser(u) }
    fun setSoundCloudAutoSync(on: Boolean) = viewModelScope.launch { c.settings.setSoundCloudAutoSync(on) }
    val scYoutubeFallback = c.settings.scYoutubeFallback.state(this, true)
    fun setScYoutubeFallback(on: Boolean) = viewModelScope.launch { c.settings.setScYoutubeFallback(on) }
    val scTracks = c.scSync.tracks.state(this, emptyList())
    val scExcluded = c.settings.soundCloudExcluded.state(this, emptySet())
    fun setScExcluded(id: String, excluded: Boolean) = viewModelScope.launch { c.settings.setSoundCloudExcluded(id, excluded) }
    fun syncSoundCloud() = viewModelScope.launch { c.scSync.sync() }
    fun retryBlockedLikes() = viewModelScope.launch { c.settings.clearSoundCloudBlocked(); c.scSync.sync() }
    val adStats = com.blacktube.app.ui.screens.AdBlocker.stats
    private val _ytDlp = MutableStateFlow(YtDlpInfo())
    val ytDlpInfo: kotlinx.coroutines.flow.StateFlow<YtDlpInfo> = _ytDlp

    private val _speed = MutableStateFlow<Double?>(null)
    val speedMbps: kotlinx.coroutines.flow.StateFlow<Double?> = _speed
    private val _testing = MutableStateFlow(false)
    val speedTesting: kotlinx.coroutines.flow.StateFlow<Boolean> = _testing
    fun testSpeed(onFail: () -> Unit) {
        if (_testing.value) return
        viewModelScope.launch {
            _testing.value = true
            com.blacktube.app.download.measureSpeedMbps()?.let { _speed.value = it } ?: onFail()
            _testing.value = false
        }
    }

    data class YtDlpInfo(val version: String? = null, val lastUpdate: Long = 0, val updating: Boolean = false)

    fun refreshEngineInfo() { viewModelScope.launch { _ytDlp.update { it.copy(version = runCatching { c.ytDlp.version() }.getOrNull(), lastUpdate = c.ytDlp.lastUpdate()) } } }
    fun refreshAdStats() = com.blacktube.app.ui.screens.AdBlocker.flushStats(c.app)
    fun setWifiOnly(on: Boolean) = viewModelScope.launch { c.settings.setWifiOnly(on) }
    fun setChargingOnly(on: Boolean) = viewModelScope.launch { c.settings.setChargingOnly(on) }
    fun setMaxConcurrent(n: Int) = viewModelScope.launch { c.settings.setMaxConcurrent(n) }
    fun setAutoUpdateYtDlp(on: Boolean) = viewModelScope.launch {
        c.settings.setAutoUpdateYtDlp(on)
        if (on) com.blacktube.app.download.YtDlpUpdateWorker.schedule(c.app) else com.blacktube.app.download.YtDlpUpdateWorker.cancel(c.app)
    }
    fun setRememberPosition(on: Boolean) = viewModelScope.launch {
        c.settings.setRememberPosition(on)
        if (!on) c.repository.clearResumePositions()
    }
    fun setPlayHeight(shorts: Boolean, mobile: Boolean, h: Int) = viewModelScope.launch { c.settings.setPlayHeight(shorts, mobile, h) }
    fun setHeight(shorts: Boolean, mobile: Boolean, h: Int) = viewModelScope.launch { c.settings.setHeight(shorts, mobile, h) }
    fun setAudioQuality(q: String) = viewModelScope.launch { c.settings.setAudioQuality(q) }
    fun updateAdRules(url: String, onDone: (Int?, String?) -> Unit) = viewModelScope.launch {
        c.settings.setAdblockRulesUrl(url)
        runCatching { com.blacktube.app.ui.screens.AdBlocker.update(c.app, url) }
            .onSuccess { onDone(it, null) }.onFailure { onDone(null, it.message ?: "?") }
    }
    fun setThemeMode(m: String) = viewModelScope.launch { c.settings.setThemeMode(m) }
    fun setDynamicColor(on: Boolean) = viewModelScope.launch { c.settings.setDynamicColor(on) }
    fun setTree(uri: String?) = viewModelScope.launch { c.settings.setDownloadTreeUri(uri) }
    fun updateYtDlp(onDone: (String?) -> Unit) = viewModelScope.launch {
        _ytDlp.update { it.copy(updating = true) }
        val error = runCatching { c.ytDlp.updateBinary(); null }.getOrElse { it.message ?: "?" }
        _ytDlp.update { it.copy(updating = false) }
        refreshEngineInfo()
        onDone(error)
    }
}

class PlayerViewModel(private val c: AppContainer) : ViewModel() {
    val state = c.player.state
    val controller get() = c.player
    fun download(url: String, audioOnly: Boolean, name: String, playlist: Boolean = false, ids: List<String>? = null, playlistTitle: String = "", titles: Map<String, String> = emptyMap(), saveAsPlaylist: Boolean = false, limit: Int = 0) {
        viewModelScope.launch { c.downloads.enqueue(url, audioOnly, name, playlist, ids, playlistTitle, titles, saveAsPlaylist, limit) }
    }
}

fun factory(c: AppContainer) = viewModelFactory {
    initializer { LibraryViewModel(c) }
    initializer { SettingsViewModel(c) }
    initializer { PlayerViewModel(c) }
}

fun playlistFactory(c: AppContainer, id: Long) = viewModelFactory { initializer { PlaylistViewModel(c, id) } }
