package com.blacktube.app.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.blacktube.app.container
import com.blacktube.app.data.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private val app = ctx.container
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private var title = ctx.getString(com.blacktube.app.R.string.notif_downloading)
    private val audio = inputData.getBoolean(KEY_AUDIO, false)
    private var overallBase = 0f
    private var overallSpan = 1f
    private var lastReport = 0L
    private val control = app.downloads.jobs.get(id.toString())
    private var playlistMode = false
    private var pendingAfter = 0
    private var entryStarted = 0L
    private val entryTimes = mutableListOf<Long>()
    private var speedSum = 0L
    private var speedCount = 0

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val processId = id.toString()
        control.killProcess = { app.ytDlp.cancel(processId) }
        return try {
            setForeground(foregroundInfo(0, 0))
            app.downloads.gate.withPermit({ app.settings.maxConcurrent.first() }) {
                if (inputData.getBoolean(KEY_PLAYLIST, false)) downloadPlaylist(url, processId) else {
                    val name = inputData.getString(KEY_NAME)?.trim()?.takeIf { it.isNotEmpty() }
                    val t = downloadOne(url, name, processId, null, "main") { it }
                    nm.cancel(NOTIF_ID + id.hashCode())
                    notifyDone(applicationContext.getString(com.blacktube.app.R.string.notif_downloaded, t))
                    Result.success(workDataOf(KEY_TITLE to t, KEY_AUDIO to audio))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("DownloadWorker", "Download failed", e)
            nm.cancel(NOTIF_ID + id.hashCode())
            if (runAttemptCount < MAX_RETRIES && isTransientDownloadError(e.message)) return Result.retry()
            notifyDone(applicationContext.getString(com.blacktube.app.R.string.notif_failed, e.message?.take(100).orEmpty()))
            Result.failure(failureData(e.message ?: "Unknown error", title))
        }
    }

    private suspend fun downloadPlaylist(url: String, processId: String): Result {
        val ctx = applicationContext
        val chosen = inputData.getStringArray(KEY_IDS)?.takeIf { it.isNotEmpty() }
        val playlist = if (chosen != null) PlaylistMeta(inputData.getString(KEY_PLAYLIST_TITLE).orEmpty().ifBlank { "YouTube playlist" }, chosen.map { PlaylistEntryMeta(it, control.entry(it)?.title ?: it) })
        else app.ytDlp.fetchPlaylist(url, inputData.getInt(KEY_LIMIT, 0))
        control.setEntriesIfEmpty(playlist.entries.map { EntryStatus(it.id, it.title) })
        val localId = if (inputData.getBoolean(KEY_SAVE_PLAYLIST, false)) app.repository.findOrCreatePlaylist(playlist.title) else null
        val n = playlist.entries.size
        var ok = control.state.value.entries.count { it.state == EntryState.Done }
        playlistMode = true
        while (true) {
            val entry = control.nextPending() ?: break
            val pending = control.todo().size
            overallBase = (n - pending) / n.toFloat(); overallSpan = 1f / n
            pendingAfter = pending - 1
            entryStarted = System.currentTimeMillis()
            control.mark(entry.id, EntryState.Running)
            try {
                var attempt = 0
                while (true) {
                    try {
                        val entryUrl = if (entry.id.startsWith("http")) entry.id else "https://www.youtube.com/watch?v=${entry.id}"
                        downloadOne(entryUrl, null, processId, localId, entry.id, reuseExisting = true) { t -> ctx.getString(com.blacktube.app.R.string.playlist_item_progress, t, n - pending + 1, n) }
                        break
                    } catch (e: SkippedException) {
                        throw e
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (++attempt >= 3 || !isTransientDownloadError(e.message)) throw e
                        delay(3_000L * attempt)
                    }
                }
                control.mark(entry.id, EntryState.Done)
                ok++
                (System.currentTimeMillis() - entryStarted).takeIf { it > 3_000 }?.let { entryTimes += it }
            } catch (e: SkippedException) {
                Unit
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("DownloadWorker", "Playlist entry ${entry.id} failed", e)
                blockedSoundCloudId(e.message)?.let { app.settings.addSoundCloudBlocked(it) }
                control.mark(entry.id, EntryState.Failed)
            }
        }
        nm.cancel(NOTIF_ID + id.hashCode())
        notifyDone(ctx.getString(com.blacktube.app.R.string.notif_playlist_done, ok, n))
        val entries = control.state.value.entries
        val failedIds = entries.filter { it.state == EntryState.Failed }.map { it.id }
        val data = Data.Builder().putAll(inputData)
            .putString(KEY_TITLE, playlist.title).putString(KEY_PLAYLIST_TITLE, playlist.title).putBoolean(KEY_AUDIO, audio)
            .putStringArray(KEY_IDS, if (chunkIds(failedIds).size <= 1) failedIds.toTypedArray() else emptyArray())
            .putInt(KEY_FAILED, failedIds.size)
        return if (ok == 0 && entries.none { it.state == EntryState.Skipped }) Result.failure(data.putString(KEY_ERROR, ctx.getString(com.blacktube.app.R.string.notif_playlist_done, 0, n)).build())
        else Result.success(data.build())
    }

    /** Downloads a single video, stores it and (optionally) appends it to a local playlist. Returns its title. */
    private suspend fun downloadOne(url: String, nameOverride: String?, processId: String, localPlaylistId: Long?, entryId: String, reuseExisting: Boolean = localPlaylistId != null, label: (String) -> String): String {
        val format = if (audio) "mp3" else "mp4"
        val videoId = Regex("[?&]v=([\\w-]{11})").find(url)?.groupValues?.get(1)
        if (reuseExisting && videoId != null) {
            app.repository.findTrack(videoId, format)?.takeIf { app.repository.isAvailable(it) }?.let {
                localPlaylistId?.let { id -> app.repository.addToPlaylistIfAbsent(id, it.id) }
                return it.title
            }
        }
        control.awaitRunnable(entryId)
        val fallbackOn = app.settings.scYoutubeFallback.first()
        val isSc = "soundcloud.com" in url
        var searchUrl: String? = null
        var originalBlockedError: Exception? = null
        val fetched = try {
            app.ytDlp.fetchMeta(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!(fallbackOn && isSc)) throw e
            val blockedId = blockedSoundCloudId(e.message) ?: Regex("tracks/(\\d+)").find(url)?.groupValues?.get(1) ?: url
            originalBlockedError = e
            val entryTitle = nameOverride ?: control.entry(entryId)?.title ?: blockedId
            searchUrl = youtubeSearchQuery(entryTitle, "")
            VideoMeta(id = blockedId, title = entryTitle, artist = "", durationMs = 0, thumbnail = null)
        }
        control.rename(entryId, fetched.title)
        if (control.isSkipped(entryId)) throw SkippedException()
        val meta = nameOverride?.let { fetched.copy(title = it) } ?: fetched
        title = label(meta.title)
        report(0f, 0, 0, force = true)

        val tmpDir = File(applicationContext.cacheDir, "dl/${meta.id}-$format")
        val isShorts = url.contains("/shorts/")
        val mobile = isMetered()
        val height = app.settings.resolveHeight(isShorts, mobile)
        val quality = app.settings.audioQuality.first()
        checkFreeSpace(meta, height)
        val file = try {
            var result: File? = null
            while (result == null) {
                control.awaitRunnable(entryId)
                val pauses = control.pauseCount
                try {
                    result = app.ytDlp.download(
                        searchUrl ?: url, meta, audio, tmpDir, processId,
                        videoHeight = height, audioQuality = quality,
                        matchFilter = if (searchUrl != null) durationMatchFilter(meta.durationMs) else null,
                        interrupted = { control.pauseCount != pauses || control.isSkipped(entryId) },
                    ) { p, eta, speed -> report(p, eta, speed) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (control.isSkipped(entryId)) throw SkippedException()
                    if (searchUrl == null && fallbackOn && isSc) {
                        originalBlockedError = e
                        searchUrl = youtubeSearchQuery(meta.title, meta.artist)
                        continue
                    }
                    if (control.pauseCount == pauses) throw originalBlockedError ?: e
                }
            }
            result
        } catch (e: CancellationException) {
            app.ytDlp.cancel(processId); if (control.userCancelled) tmpDir.deleteRecursively(); throw e
        } catch (e: SkippedException) {
            tmpDir.deleteRecursively(); throw e
        }

        if (searchUrl != null) app.settings.removeSoundCloudBlocked(meta.id)
        val finalUri = app.storage.save(file, safeFileName(meta.title))
        tmpDir.deleteRecursively()
        val coverUri = if (audio && meta.thumbnail != null) withContext(Dispatchers.IO) {
            runCatching {
                val cover = File(applicationContext.filesDir, "covers/${meta.id}.jpg")
                cover.parentFile?.mkdirs()
                URL(meta.thumbnail).openStream().use { input -> cover.outputStream().use { input.copyTo(it) } }
                Uri.fromFile(cover).toString()
            }.getOrNull()
        } else null
        val trackId = app.repository.addTrack(
            TrackEntity(
                videoId = meta.id, title = meta.title, artist = meta.artist, durationMs = meta.durationMs,
                thumbnailUrl = coverUri ?: meta.thumbnail, uri = finalUri, format = if (audio) "mp3" else "mp4",
            )
        )
        localPlaylistId?.let { app.repository.addToPlaylistIfAbsent(it, trackId) }
        app.downloads.clipCompleted()
        return meta.title
    }

    /** Failure output carries the original request so the UI can offer "Retry". */
    private fun failureData(error: String, title: String) = Data.Builder().putAll(inputData)
        .putString(KEY_ERROR, error).putString(KEY_TITLE, title).putBoolean(KEY_AUDIO, audio).build()

    /** Fails early (instead of mid-download) when the cache or destination volume clearly cannot hold the file. */
    private suspend fun checkFreeSpace(meta: VideoMeta, height: Int) {
        val need = estimateDownloadBytes(meta.durationMs, audio, height)
        val cacheFree = runCatching { android.os.StatFs(applicationContext.cacheDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        val destFree = app.storage.destinationFreeBytes()
        if (cacheFree < need * 3 / 2 || (destFree != null && destFree < need)) {
            error(applicationContext.getString(com.blacktube.app.R.string.error_no_space, android.text.format.Formatter.formatFileSize(applicationContext, need)))
        }
    }

    private fun isMetered() = applicationContext.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true

    private fun report(percent: Float, eta: Long, speed: Long, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (speed > 0) { speedSum += speed; speedCount++ }
        if (!force && now - lastReport < 500) return
        lastReport = now
        val overall = ((overallBase + overallSpan * percent.coerceIn(0f, 100f) / 100f) * 100).toInt()
        val totalEta = if (playlistMode) eta + pendingAfter * averageEntrySec(now, percent) else eta
        val avgSpeed = if (speedCount > 0) speedSum / speedCount else 0L
        nm.notify(NOTIF_ID + id.hashCode(), notification(overall, speed, totalEta))
        setProgressAsync(workDataOf(KEY_PROGRESS to overall, KEY_TITLE to title, KEY_AUDIO to audio, KEY_SPEED to speed, KEY_ETA to totalEta, KEY_AVG_SPEED to avgSpeed))
    }

    /** Typical seconds per clip: the mean of the clips finished so far, else extrapolated from the current one. */
    private fun averageEntrySec(now: Long, percent: Float): Long = when {
        entryTimes.isNotEmpty() -> entryTimes.average().toLong() / 1000
        percent > 5f -> ((now - entryStarted) / 1000 * (100f / percent)).toLong()
        else -> 0L
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, applicationContext.getString(com.blacktube.app.R.string.notif_channel_downloads), NotificationManager.IMPORTANCE_LOW))
    }

    private fun notification(progress: Int, speed: Long = 0, eta: Long = 0) = NotificationCompat.Builder(applicationContext, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(title)
        .setContentText(
            "$progress%" + (if (speed > 0) " · ${android.text.format.Formatter.formatFileSize(applicationContext, speed)}/s" else "") +
                (if (eta > 0) " · " + applicationContext.getString(com.blacktube.app.R.string.eta_fmt, formatDuration(eta)) else "")
        )
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(100, progress, progress == 0)
        .addAction(android.R.drawable.ic_menu_close_clear_cancel, applicationContext.getString(com.blacktube.app.R.string.cancel),
            androidx.work.WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
        .build()

    private fun foregroundInfo(progress: Int, speed: Long): ForegroundInfo {
        ensureChannel()
        val n = notification(progress, speed)
        val nid = NOTIF_ID + id.hashCode()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(nid, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(nid, n)
    }

    private fun notifyDone(text: String) {
        ensureChannel()
        nm.notify(
            NOTIF_ID + id.hashCode() + 1,
            NotificationCompat.Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("BlackTube").setContentText(text).setAutoCancel(true).build(),
        )
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_NAME = "name"
        const val KEY_IDS = "ids"
        const val KEY_PLAYLIST_TITLE = "playlist_title"
        const val KEY_PLAYLIST = "playlist"
        const val KEY_SAVE_PLAYLIST = "save_playlist"
        const val KEY_SPEED = "speed"
        const val KEY_ETA = "eta"
        const val KEY_AVG_SPEED = "avg_speed"
        const val KEY_FAILED = "failed"
        const val KEY_LIMIT = "limit"
        const val KEY_AUDIO = "audio"
        const val KEY_TITLE = "title"
        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"
        private const val MAX_RETRIES = 3
        private const val CHANNEL = "downloads"
        private const val NOTIF_ID = 1000
    }
}
