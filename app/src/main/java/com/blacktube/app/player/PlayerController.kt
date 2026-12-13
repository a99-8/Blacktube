package com.blacktube.app.player

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.blacktube.app.data.TrackEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

data class QueueEntry(val mediaId: String, val title: String, val artist: String, val artworkUrl: String?)

enum class PlayMode { Sequential, Shuffle, RepeatOne }

data class PlayerState(
    val current: QueueEntry? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val speed: Float = 1f,
    /** Epoch millis when the sleep timer fires, or 0 when inactive. */
    val sleepEndsAt: Long = 0,
) {
    val playMode: PlayMode
        get() = when {
            shuffle -> PlayMode.Shuffle
            repeatMode == Player.REPEAT_MODE_ONE -> PlayMode.RepeatOne
            else -> PlayMode.Sequential
        }
}

/** UI-side facade over the MediaController connected to [PlaybackService]. */
class PlayerController(
    private val context: Context,
    /** Saved resume position (ms) for a track id; 0 when none. */
    private val resumePosition: suspend (trackId: Long) -> Long = { 0 },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller = CompletableDeferred<MediaController>()
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()
    private var ticker: Job? = null
    private var connecting = false
    private var sleepJob: Job? = null
    private var sleepEndsAt = 0L

    /** Call from the UI once; safe to call repeatedly. */
    fun connect() {
        if (connecting) return
        connecting = true
        scope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val c = MediaController.Builder(context, token).buildAsync().await()
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = refresh(player)
                override fun onIsPlayingChanged(isPlaying: Boolean) = updateTicker(isPlaying)
            })
            controller.complete(c)
            refresh(c)
            updateTicker(c.isPlaying)
        }
    }

    private fun updateTicker(playing: Boolean) {
        ticker?.cancel()
        if (!playing) return
        ticker = scope.launch {
            val c = controller.await()
            while (true) { refresh(c); delay(500) }
        }
    }

    private fun refresh(p: Player) {
        val queue = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).toEntry() }
        _state.value = PlayerState(
            current = p.currentMediaItem?.toEntry(),
            isPlaying = p.isPlaying,
            positionMs = p.currentPosition.coerceAtLeast(0),
            durationMs = p.duration.takeIf { it > 0 } ?: 0,
            repeatMode = p.repeatMode,
            shuffle = p.shuffleModeEnabled,
            hasNext = p.hasNextMediaItem(),
            hasPrevious = p.hasPreviousMediaItem(),
            queue = queue,
            currentIndex = p.currentMediaItemIndex,
            speed = p.playbackParameters.speed,
            sleepEndsAt = sleepEndsAt,
        )
    }

    private fun MediaItem.toEntry() = QueueEntry(
        mediaId, mediaMetadata.title?.toString().orEmpty(), mediaMetadata.artist?.toString().orEmpty(), mediaMetadata.artworkUri?.toString(),
    )

    private fun run(block: (MediaController) -> Unit) { connect(); scope.launch { block(controller.await()) } }

    fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0, fromStart: Boolean = false) {
        if (tracks.isEmpty()) return
        connect()
        scope.launch {
            val c = controller.await()
            val index = startIndex.coerceIn(0, tracks.lastIndex)
            c.setMediaItems(tracks.map(TrackEntity::toMediaItem), index, if (fromStart) 0 else runCatching { resumePosition(tracks[index].id) }.getOrDefault(0))
            c.prepare(); c.play()
        }
    }

    fun playNext(track: TrackEntity) = run {
        if (it.mediaItemCount == 0) { it.setMediaItem(track.toMediaItem()); it.prepare(); it.play() }
        else it.addMediaItem(it.currentMediaItemIndex + 1, track.toMediaItem())
    }

    fun addToQueue(track: TrackEntity) = run {
        if (it.mediaItemCount == 0) { it.setMediaItem(track.toMediaItem()); it.prepare() } else it.addMediaItem(track.toMediaItem())
    }

    fun addAllToQueue(tracks: List<TrackEntity>) = run { it.addMediaItems(tracks.map(TrackEntity::toMediaItem)); if (it.playbackState == Player.STATE_IDLE) it.prepare() }

    fun togglePlay() = run { if (it.isPlaying) it.pause() else it.play() }
    fun next() = run { it.seekToNextMediaItem() }
    fun previous() = run { if (it.currentPosition > 3000 || !it.hasPreviousMediaItem()) it.seekTo(0) else it.seekToPreviousMediaItem() }
    fun seekTo(ms: Long) = run { it.seekTo(ms) }
    fun skipTo(index: Int) {
        connect()
        scope.launch {
            val c = controller.await()
            val id = c.getMediaItemAt(index).mediaId.toLongOrNull()
            c.seekTo(index, id?.let { runCatching { resumePosition(it) }.getOrDefault(0) } ?: 0)
            c.play()
        }
    }
    fun removeFromQueue(index: Int) = run { it.removeMediaItem(index) }
    fun toggleShuffle() = run { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = run {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
    fun cyclePlayMode() = run {
        when {
            it.shuffleModeEnabled -> { it.shuffleModeEnabled = false; it.repeatMode = Player.REPEAT_MODE_ONE }
            it.repeatMode == Player.REPEAT_MODE_ONE -> { it.shuffleModeEnabled = false; it.repeatMode = Player.REPEAT_MODE_ALL }
            else -> { it.shuffleModeEnabled = true; it.repeatMode = Player.REPEAT_MODE_ALL }
        }
    }
    fun setSpeed(speed: Float) = run { it.setPlaybackSpeed(speed) }

    /** Pauses playback after [minutes]; 0 cancels the timer. */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        sleepEndsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        if (minutes > 0) sleepJob = scope.launch {
            delay(minutes * 60_000L)
            sleepEndsAt = 0
            controller.await().pause()
        }
        scope.launch { refresh(controller.await()) }
    }

    /** Streams a remote audio url without saving it. */
    fun playStream(title: String, artist: String, artworkUrl: String?, streamUrl: String) = run {
        val item = MediaItem.Builder()
            .setMediaId("stream:${streamUrl.hashCode()}")
            .setUri(streamUrl)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder().setTitle(title).setArtist(artist)
                    .setArtworkUri(artworkUrl?.let(android.net.Uri::parse)).build()
            ).build()
        it.setMediaItem(item); it.prepare(); it.play()
    }

    fun stop() = run { it.stop(); it.clearMediaItems() }

    /** Pauses playback (the queue is saved for next launch) and shuts the background service down when the user exits the app. */
    suspend fun shutdown() {
        if (!connecting) { context.stopService(android.content.Intent(context, PlaybackService::class.java)); return }
        ticker?.cancel(); sleepJob?.cancel()
        kotlinx.coroutines.withTimeoutOrNull(2_000) { controller.await() }?.let { it.pause(); it.release() }
        context.stopService(android.content.Intent(context, PlaybackService::class.java))
    }
}
