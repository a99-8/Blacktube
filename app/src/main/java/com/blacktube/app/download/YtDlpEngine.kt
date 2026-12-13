package com.blacktube.app.download

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class VideoMeta(
    val id: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnail: String?,
)

data class ListenInfo(val title: String, val artist: String, val thumbnail: String?, val streamUrl: String)

data class PlaylistEntryMeta(val id: String, val title: String, val trackId: String? = null)
data class PlaylistMeta(val title: String, val entries: List<PlaylistEntryMeta>)

/** Thin coroutine wrapper around the yt-dlp binary shipped by youtubedl-android. */
class YtDlpEngine(private val context: Context) {
    private val prefs get() = context.getSharedPreferences("ytdlp", Context.MODE_PRIVATE)
    private val initMutex = Mutex()
    private var initialized = false

    private suspend fun ensureInit() = initMutex.withLock {
        if (!initialized) withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().init(context)
            FFmpeg.getInstance().init(context)
            initialized = true
            updateOnFirstInstall()
        }
    }

    /** Updates yt-dlp once after the first install; retried on next launch until it succeeds (e.g. offline). */
    private fun updateOnFirstInstall() {
        val prefs = context.getSharedPreferences("ytdlp", Context.MODE_PRIVATE)
        if (prefs.getBoolean("updated_on_install", false)) return
        runCatching { YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE) }
            .onSuccess { prefs.edit().putBoolean("updated_on_install", true).putLong(KEY_LAST_UPDATE, System.currentTimeMillis()).apply() }
            .onFailure { android.util.Log.w("YtDlpEngine", "yt-dlp update failed", it) }
    }

    /** Initialises the engine (and triggers the first-install update) in the background. */
    suspend fun warmUp() = ensureInit()

    suspend fun fetchMeta(url: String): VideoMeta = withContext(Dispatchers.IO) {
        ensureInit()
        val info = YoutubeDL.getInstance().getInfo(YoutubeDLRequest(url).apply { addOption("--no-playlist") })
        VideoMeta(
            id = info.id ?: url.hashCode().toString(),
            title = info.title ?: "Unknown title",
            artist = info.uploader ?: "Unknown artist",
            durationMs = info.duration * 1000L,
            thumbnail = info.thumbnail,
        )
    }

    /** Downloads to [outDir] named `<id>.<ext>`; returns the resulting file. */
    suspend fun download(
        url: String,
        meta: VideoMeta,
        audioOnly: Boolean,
        outDir: File,
        processId: String,
        videoHeight: Int = 0,
        audioQuality: String = "0",
        matchFilter: String? = null,
        interrupted: () -> Boolean = { false },
        onProgress: (percent: Float, etaSec: Long, speedBps: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        ensureInit()
        outDir.mkdirs()
        val ext = if (audioOnly) "mp3" else "mp4"

        fun request(embedArt: Boolean) = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("-o", File(outDir, "${meta.id}.%(ext)s").absolutePath)
            addOption("--embed-metadata")
            addOption("--continue")
            addOption("--retries", "10")
            addOption("--fragment-retries", "10")
            addOption("--socket-timeout", "30")
            if (matchFilter != null) addOption("--match-filter", matchFilter)
            if (audioOnly) {
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("--audio-quality", audioQuality)
                if (embedArt) { addOption("--embed-thumbnail"); addOption("--convert-thumbnails", "jpg") }
            } else {
                addOption("-f", videoFormat(videoHeight))
                addOption("--merge-output-format", "mp4")
            }
        }

        val callback: (Float, Long, String) -> Unit = { progress, eta, line -> onProgress(progress, eta, parseSpeed(line)) }
        try {
            YoutubeDL.getInstance().execute(request(audioOnly), processId, callback)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!audioOnly || interrupted()) throw e
            android.util.Log.w("YtDlpEngine", "Retrying without embedded artwork", e)
            YoutubeDL.getInstance().execute(request(false), processId, callback)
        }
        File(outDir, "${meta.id}.$ext").also { check(it.exists()) { "Download produced no file" } }
    }

    /** Resolves title, artist, artwork and a direct audio stream url in a single yt-dlp run for in-app listening. */
    suspend fun fetchListenInfo(url: String): ListenInfo = withContext(Dispatchers.IO) {
        ensureInit()
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("-f", "bestaudio[ext=m4a]/bestaudio")
            addOption("--socket-timeout", "30")
            addOption("--retries", "5")
            addOption("--print", "%(title)s|||%(uploader)s|||%(thumbnail)s|||%(url)s")
        }
        val row = YoutubeDL.getInstance().execute(request).out.lines().map { it.split("|||") }.firstOrNull { it.size >= 4 && it[3].startsWith("http") }
            ?: error("No stream found")
        ListenInfo(row[0], row[1].takeIf { it != "NA" } ?: "", row[2].takeIf { it.startsWith("http") }, row[3].trim())
    }

    /** Lists the entries of a playlist without downloading anything. */
    suspend fun fetchPlaylist(url: String, limit: Int = 0): PlaylistMeta = withContext(Dispatchers.IO) {
        ensureInit()
        val request = YoutubeDLRequest(url).apply {
            addOption("--flat-playlist")
            addOption("--yes-playlist")
            addOption("--playlist-end", (if (limit > 0) limit else 1000).toString())
            addOption("--print", "%(playlist_title)s|||%(id)s|||%(title)s|||%(webpage_url)s")
        }
        val rows = YoutubeDL.getInstance().execute(request).out.lines().map { it.split("|||") }.filter { it.size >= 3 && it[1].isNotBlank() && it[1] != "NA" }
        check(rows.isNotEmpty()) { "Playlist is empty or unavailable" }
        PlaylistMeta(
            title = rows.first()[0].takeIf { it.isNotBlank() && it != "NA" } ?: "YouTube playlist",
            entries = rows.map { r ->
                val ref = r.getOrNull(3)?.trim().takeIf { it.orEmpty().startsWith("http") } ?: r[1].trim()
                PlaylistEntryMeta(ref, r[2].takeIf { t -> t != "NA" } ?: r[1], r[1].trim())
            },
        )
    }

    fun cancel(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }

    suspend fun updateBinary() = withContext(Dispatchers.IO) {
        ensureInit()
        YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE).also { prefs.edit().putLong(KEY_LAST_UPDATE, System.currentTimeMillis()).apply() }
    }

    /** Installed yt-dlp version (null until the engine is initialised) and the epoch millis of the last successful update (0 = never). */
    suspend fun version(): String? = withContext(Dispatchers.IO) { ensureInit(); runCatching { YoutubeDL.getInstance().version(context) }.getOrNull() }
    fun lastUpdate(): Long = prefs.getLong(KEY_LAST_UPDATE, 0)

    private companion object { const val KEY_LAST_UPDATE = "last_update" }
}
