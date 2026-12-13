package com.blacktube.app.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.blacktube.app.data.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class DownloadItem(
    val id: String,
    val title: String,
    val state: WorkInfo.State,
    val progress: Int,
    val audioOnly: Boolean,
    val error: String?,
    val speedBps: Long = 0,
    val etaSec: Long = 0,
    val avgSpeedBps: Long = 0,
    val entries: List<EntryStatus> = emptyList(),
    val paused: Boolean = false,
    /** Present for failed downloads so they can be started again. */
    val retry: RetryRequest? = null,
)

data class RetryRequest(val url: String, val audioOnly: Boolean, val name: String, val playlist: Boolean, val ids: List<String>, val playlistTitle: String, val saveAsPlaylist: Boolean = false, val limit: Int = 0)

class DownloadScheduler(private val context: Context, private val settings: SettingsRepository) {
    private val wm get() = WorkManager.getInstance(context)
    val jobs = DownloadJobs()
    val gate = ConcurrencyGate()

    private val _sessionCompleted = MutableStateFlow(0)
    /** Number of clips finished since the app process started. */
    val sessionCompleted: StateFlow<Int> = _sessionCompleted
    fun clipCompleted() { _sessionCompleted.update { it + 1 } }

    suspend fun enqueue(url: String, audioOnly: Boolean, name: String, playlist: Boolean = false, ids: List<String>? = null, playlistTitle: String = "", titles: Map<String, String> = emptyMap(), saveAsPlaylist: Boolean = false, limit: Int = 0) {
        if (ids != null) {
            val chunks = chunkIds(ids)
            if (chunks.size > 1) {
                chunks.forEach { enqueue(url, audioOnly, name, playlist, it, playlistTitle, titles, saveAsPlaylist, limit) }
                return
            }
        }
        val target = if (playlist) playlistUrl(url) else url
        val chargingOnly = settings.chargingOnly.first()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (settings.wifiOnly.first()) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(chargingOnly)
            .build()
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_URL to target, DownloadWorker.KEY_AUDIO to audioOnly, DownloadWorker.KEY_NAME to name, DownloadWorker.KEY_PLAYLIST to playlist, DownloadWorker.KEY_IDS to (ids?.toTypedArray() ?: emptyArray<String>()), DownloadWorker.KEY_PLAYLIST_TITLE to playlistTitle, DownloadWorker.KEY_SAVE_PLAYLIST to saveAsPlaylist, DownloadWorker.KEY_LIMIT to limit))
            .setConstraints(constraints)
            .apply { if (!chargingOnly) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
            .addTag(TAG)
            .build()
        if (!ids.isNullOrEmpty()) jobs.get(request.id.toString(), ids.map { EntryStatus(it, titles[it] ?: it) })
        wm.enqueueUniqueWork("$target|$audioOnly|$playlist|$limit|${ids?.joinToString(",")}", ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(id: String) {
        jobs.peek(id)?.userCancelled = true
        wm.cancelWorkById(java.util.UUID.fromString(id))
    }
    suspend fun retry(r: RetryRequest) = enqueue(r.url, r.audioOnly, r.name, r.playlist, r.ids.ifEmpty { null }, r.playlistTitle, saveAsPlaylist = r.saveAsPlaylist, limit = r.limit)
    fun pause(id: String) = jobs.get(id).pause()
    fun resume(id: String) = jobs.get(id).resume()
    fun skip(id: String, entryId: String) = jobs.peek(id)?.skip(entryId)
    fun requeue(id: String, entryId: String) = jobs.peek(id)?.requeue(entryId)

    /** Stops every download (running processes included); partial files are kept so they can resume later. */
    fun cancelAll() {
        jobs.all().forEach { it.killProcess() }
        wm.cancelAllWorkByTag(TAG).result.get()
    }
    fun clearFinished() = wm.pruneWork()

    val downloads: Flow<List<DownloadItem>> = combine(wm.getWorkInfosByTagFlow(TAG), jobs.states) { list, states ->
        list.map {
            DownloadItem(
                id = it.id.toString(),
                title = it.progress.getString(DownloadWorker.KEY_TITLE)
                    ?: it.outputData.getString(DownloadWorker.KEY_TITLE) ?: context.getString(com.blacktube.app.R.string.preparing),
                state = it.state,
                progress = it.progress.getInt(DownloadWorker.KEY_PROGRESS, 0),
                audioOnly = it.progress.getBoolean(DownloadWorker.KEY_AUDIO, false) ||
                    it.outputData.getBoolean(DownloadWorker.KEY_AUDIO, false),
                error = it.outputData.getString(DownloadWorker.KEY_ERROR),
                speedBps = it.progress.getLong(DownloadWorker.KEY_SPEED, 0),
                etaSec = it.progress.getLong(DownloadWorker.KEY_ETA, 0),
                avgSpeedBps = it.progress.getLong(DownloadWorker.KEY_AVG_SPEED, 0),
                entries = states[it.id.toString()]?.entries.orEmpty(),
                paused = states[it.id.toString()]?.paused == true && !it.state.isFinished,
                retry = if (it.state == WorkInfo.State.FAILED || (it.state == WorkInfo.State.SUCCEEDED && it.outputData.getInt(DownloadWorker.KEY_FAILED, 0) > 0)) it.outputData.getString(DownloadWorker.KEY_URL)?.let { url ->
                    RetryRequest(
                        url, it.outputData.getBoolean(DownloadWorker.KEY_AUDIO, false), it.outputData.getString(DownloadWorker.KEY_NAME).orEmpty(),
                        it.outputData.getBoolean(DownloadWorker.KEY_PLAYLIST, false), it.outputData.getStringArray(DownloadWorker.KEY_IDS)?.toList().orEmpty(),
                        it.outputData.getString(DownloadWorker.KEY_PLAYLIST_TITLE).orEmpty(), it.outputData.getBoolean(DownloadWorker.KEY_SAVE_PLAYLIST, false), it.outputData.getInt(DownloadWorker.KEY_LIMIT, 0),
                    )
                } else null,
            )
        }.sortedBy { it.state.isFinished }
    }

    /** Clips still to be downloaded: pending/running entries of playlists, one per other unfinished download. */
    val remaining: Flow<Int> = downloads.map { list ->
        list.filterNot { it.state.isFinished }.sumOf { d ->
            if (d.entries.size > 1) d.entries.count { it.state == EntryState.Pending || it.state == EntryState.Running } else 1
        }
    }

    companion object {
        const val TAG = "download"
        /** WorkManager input data is limited to 10 KB, so very long id lists are split over several jobs. */
        const val MAX_IDS_PER_JOB = 400

        fun playlistId(url: String): String? = runCatching { android.net.Uri.parse(url).getQueryParameter("list") }.getOrNull()?.takeIf { it.isNotBlank() }
        /** Mix ("RD…") playlists are only viewable through a watch url, so keep the video id for them. */
        fun playlistUrl(url: String): String {
            val list = playlistId(url) ?: return url
            val video = runCatching { android.net.Uri.parse(url).getQueryParameter("v") }.getOrNull()
            return if (list.startsWith("RD") && video != null) "https://www.youtube.com/watch?v=$video&list=$list"
            else "https://www.youtube.com/playlist?list=$list"
        }
    }
}
