package com.blacktube.app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

private const val RESUME_EDGE_MS = 5_000L

/** Position worth remembering: 0 (= forget) when the track was barely started, finished, or its length is unknown. */
fun resumePositionToStore(positionMs: Long, durationMs: Long): Long =
    if (durationMs <= 0 || positionMs < RESUME_EDGE_MS || positionMs > durationMs - RESUME_EDGE_MS) 0 else positionMs

class MediaRepository(private val context: Context, private val db: AppDatabase) {
    private val tracks = db.trackDao()
    private val playlists = db.playlistDao()
    private val playbackState = db.playbackStateDao()
    private val positions = db.trackPositionDao()

    /** Saved resume position per track id (only tracks that are partly played). */
    val resumePositions: Flow<Map<Long, Long>> = positions.observeAll().map { list -> list.associate { it.trackId to it.positionMs } }

    suspend fun resumePosition(trackId: Long): Long = positions.get(trackId) ?: 0

    /** Remembers [positionMs] for [trackId], or forgets it when [resumePositionToStore] says it is not worth keeping. */
    suspend fun saveResumePosition(trackId: Long, positionMs: Long, durationMs: Long) {
        val keep = resumePositionToStore(positionMs, durationMs)
        if (keep > 0 && tracks.getById(trackId) != null) positions.save(TrackPositionEntity(trackId, keep)) else positions.clear(trackId)
    }

    suspend fun clearResumePosition(trackId: Long) = positions.clear(trackId)
    suspend fun clearResumePositions() = positions.clearAll()

    val allTracks: Flow<List<TrackEntity>> = tracks.observeAll()
    val allPlaylists: Flow<List<PlaylistSummary>> = playlists.observePlaylists()

    suspend fun addTrack(track: TrackEntity): Long = tracks.insert(track)
    suspend fun tracksByIds(ids: List<Long>): List<TrackEntity> {
        val map = tracks.getByIds(ids).associateBy { it.id }
        return ids.mapNotNull { map[it] }
    }

    /** Deletes the file on disk and the DB row (playlist entries cascade). */
    suspend fun existingFormats(videoId: String) = tracks.formatsFor(videoId)
    suspend fun findTrack(videoId: String, format: String) = tracks.find(videoId, format)
    suspend fun videoIds(format: String) = tracks.videoIds(format)
    fun tracksAddedSince(since: Long): Flow<Int> = tracks.countAddedSince(since)

    /** Whether the file behind [track] still exists and is readable. */
    suspend fun isAvailable(track: TrackEntity): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (track.uri.startsWith("content://")) DocumentFile.fromSingleUri(context, Uri.parse(track.uri))?.exists() == true
            else File(track.uri).exists()
        }.getOrDefault(false)
    }

    suspend fun fileSize(track: TrackEntity): Long = withContext(Dispatchers.IO) {
        runCatching {
            if (track.uri.startsWith("content://")) DocumentFile.fromSingleUri(context, Uri.parse(track.uri))?.length() ?: 0L
            else File(track.uri).length()
        }.getOrDefault(0L)
    }

    suspend fun missingIds(list: List<TrackEntity>): Set<Long> = list.filterNot { isAvailable(it) }.map { it.id }.toSet()

    /** Reuses an existing playlist with the same name so interrupted playlist downloads can resume. */
    suspend fun findOrCreatePlaylist(name: String): Long = playlists.findByName(name.trim())?.id ?: createPlaylist(name)

    suspend fun addToPlaylistIfAbsent(playlistId: Long, trackId: Long) {
        if (playlists.countEntry(playlistId, trackId) == 0) addToPlaylist(playlistId, trackId)
    }

    suspend fun deleteTrackAndFile(track: TrackEntity) = withContext(Dispatchers.IO) {
        runCatching {
            if (track.uri.startsWith("content://")) DocumentFile.fromSingleUri(context, Uri.parse(track.uri))?.delete()
            else File(track.uri).delete()
        }
        track.thumbnailUrl?.takeIf { it.startsWith("file:") }?.let { runCatching { File(Uri.parse(it).path ?: return@let).delete() } }
        tracks.delete(track)
    }

    /** Drops library records only (used for tracks whose file no longer exists). */
    suspend fun removeRecords(list: List<TrackEntity>) = list.forEach { tracks.delete(it) }

    fun playlist(id: Long) = playlists.observePlaylist(id)
    fun entries(playlistId: Long) = playlists.observeEntries(playlistId)

    suspend fun createPlaylist(name: String, icon: String = "queue_music") = playlists.insertPlaylist(PlaylistEntity(name = name.trim(), icon = icon))
    suspend fun updatePlaylist(id: Long, name: String, icon: String) = playlists.update(id, name.trim(), icon)
    suspend fun setPlaylistOrder(ids: List<Long>) = playlists.setSortOrders(ids)
    suspend fun getPlaylist(id: Long) = playlists.getPlaylist(id)

    /** Playable (existing) tracks of a playlist in order; used by the home-screen shortcut widget. */
    suspend fun playableTracks(playlistId: Long): List<TrackEntity> =
        playlists.entriesOnce(playlistId).map { it.track }.filter { isAvailable(it) }

    /** Renames the file on disk and the track title. Returns false if the file could not be renamed. */
    suspend fun renameTrack(track: TrackEntity, newName: String): Boolean = withContext(Dispatchers.IO) {
        val title = newName.trim()
        if (title.isEmpty()) return@withContext false
        val fileName = com.blacktube.app.download.safeFileName(title) + "." + track.format
        val newUri: String? = runCatching {
            if (track.uri.startsWith("content://")) {
                val doc = DocumentFile.fromSingleUri(context, Uri.parse(track.uri))
                if (doc != null && doc.renameTo(fileName)) doc.uri.toString() else null
            } else {
                val src = File(track.uri)
                val dest = File(src.parentFile, fileName)
                if (src == dest) track.uri else if (!dest.exists() && src.renameTo(dest)) dest.absolutePath else null
            }
        }.getOrNull()
        if (newUri != null) tracks.rename(track.id, title, newUri)
        newUri != null
    }
    suspend fun setHideThumbnail(ids: List<Long>, hide: Boolean) = tracks.setHideThumbnail(ids, hide)

    suspend fun deletePlaylist(id: Long) = playlists.delete(id)

    suspend fun addToPlaylist(playlistId: Long, trackId: Long) {
        playlists.insertEntry(PlaylistEntryEntity(playlistId = playlistId, trackId = trackId, position = playlists.maxPosition(playlistId) + 1))
    }

    suspend fun removeEntry(entryId: Long) = playlists.deleteEntry(entryId)

    /** Moves the entry at [from] to [to] within the playlist. */
    suspend fun moveEntry(playlistId: Long, from: Int, to: Int) {
        playlists.reorder(com.blacktube.app.download.moveItem(playlists.entryIds(playlistId), from, to))
    }

    suspend fun setOrder(orderedEntryIds: List<Long>) = playlists.reorder(orderedEntryIds)

    suspend fun loadPlaybackState() = playbackState.get()
    suspend fun savePlaybackState(state: PlaybackStateEntity) = playbackState.save(state)
}
