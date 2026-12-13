package com.blacktube.app.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.blacktube.app.MainActivity
import com.blacktube.app.container
import com.blacktube.app.data.PlaybackStateEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Hosts the ExoPlayer + MediaSession so playback survives the UI and shows media notification. */
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var saveJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val activityIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(activityIntent).build()
        restoreState()
        scope.launch { while (true) { delay(5000); if (player.isPlaying) { saveNow(); captureResume(); persistResume(trackedId, trackedPos, trackedDur) } } }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                val finished = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                if (finished) forgetResume(trackedId) else persistResume(trackedId, trackedPos, trackedDur)
                captureResume()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) { forgetResume(trackedId); captureResume() }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) { captureResume(); keepAlive() }
                else if (player.playbackState != Player.STATE_ENDED) { captureResume(); persistResume(trackedId, trackedPos, trackedDur) }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.e("PlaybackService", "Playback error", error)
                if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play() }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                    )
                ) scheduleSave()
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED)) {
                    PlayerWidget.publish(
                        this@PlaybackService, player.mediaMetadata.title?.toString(),
                        player.mediaMetadata.artist?.toString(), player.isPlaying, player.mediaMetadata.artworkUri?.toString(),
                    )
                }
            }
        })
    }

    private fun restoreState() = scope.launch {
        val state = container.repository.loadPlaybackState() ?: return@launch
        val ids = state.queue.split(",").mapNotNull { it.toLongOrNull() }
        val items = container.repository.tracksByIds(ids).map { it.toMediaItem() }
        if (items.isEmpty() || player.mediaItemCount > 0) return@launch
        player.repeatMode = state.repeatMode
        player.shuffleModeEnabled = state.shuffle
        player.setMediaItems(items, state.index.coerceIn(0, items.lastIndex), state.positionMs)
        player.prepare()
    }

    private var trackedId: Long? = null
    private var trackedPos = 0L
    private var trackedDur = 0L

    /** Remembers which downloaded track is playing and where; must run on the main thread. */
    private fun captureResume() {
        trackedId = player.currentMediaItem?.mediaId?.toLongOrNull()
        trackedPos = player.currentPosition.coerceAtLeast(0)
        trackedDur = player.duration.takeIf { it > 0 } ?: 0
    }

    /** Saves progress; ignored while the duration is still unknown (e.g. buffering) so a fresh start never wipes the saved spot. */
    private fun persistResume(id: Long?, positionMs: Long, durationMs: Long) {
        if (id == null || durationMs <= 0) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (container.settings.rememberPosition.first()) container.repository.saveResumePosition(id, positionMs, durationMs)
            }
        }
    }

    private fun forgetResume(id: Long?) {
        if (id == null) return
        scope.launch(Dispatchers.IO) { runCatching { container.repository.clearResumePosition(id) } }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch { delay(500); saveNow() }
    }

    /** Must be called on the main thread (ExoPlayer's application thread). */
    private fun snapshot(): PlaybackStateEntity? {
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val persistable = ids.filter { it.toLongOrNull() != null }
        if (persistable.isEmpty()) return null
        val current = ids.getOrNull(player.currentMediaItemIndex)?.takeIf { it.toLongOrNull() != null }
        return PlaybackStateEntity(
            queue = persistable.joinToString(","), index = persistable.indexOf(current).coerceAtLeast(0),
            positionMs = player.currentPosition, repeatMode = player.repeatMode, shuffle = player.shuffleModeEnabled,
        )
    }

    private suspend fun saveNow() { snapshot()?.let { container.repository.savePlaybackState(it) } }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        player.pause()
        stopSelf()
    }

    private fun keepAlive() {
        runCatching { androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, PlaybackService::class.java)) }
    }

    override fun onDestroy() {
        if (player.mediaItemCount > 0) {
            captureResume()
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                runCatching { trackedId?.takeIf { trackedDur > 0 }?.let { if (container.settings.rememberPosition.first()) container.repository.saveResumePosition(it, trackedPos, trackedDur) } }
            }
            snapshot()?.let { s -> kotlinx.coroutines.runBlocking(Dispatchers.IO) { runCatching { container.repository.savePlaybackState(s) } } }
        }
        PlayerWidget.publish(this, null, null, false)
        session?.release(); session = null
        player.release()
        scope.cancel()
        super.onDestroy()
    }
}
