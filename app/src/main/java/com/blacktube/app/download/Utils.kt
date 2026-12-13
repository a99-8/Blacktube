package com.blacktube.app.download

private val illegalFileChars = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
private val speedRegex = Regex("""at\s+([\d.]+)\s*([KMGT]?)i?B/s""")

/** Makes [name] safe to use as a file name on Android/FAT/SAF providers. */
fun safeFileName(name: String): String =
    name.replace(illegalFileChars, "_").trim().trimEnd('.').take(120).ifEmpty { "video" }

/** Parses yt-dlp's `at 1.20MiB/s` progress text into bytes per second (0 if absent). */
fun parseSpeed(line: String): Long {
    val m = speedRegex.find(line) ?: return 0
    val unit = when (m.groupValues[2]) { "K" -> 1L shl 10; "M" -> 1L shl 20; "G" -> 1L shl 30; "T" -> 1L shl 40; else -> 1L }
    return ((m.groupValues[1].toDoubleOrNull() ?: 0.0) * unit).toLong()
}

/** Returns a copy of [list] with the item at [from] moved to [to]; unchanged when indices are invalid. */
fun <T> moveItem(list: List<T>, from: Int, to: Int): List<T> {
    if (from !in list.indices || to !in list.indices || from == to) return list
    return list.toMutableList().also { it.add(to, it.removeAt(from)) }
}

/** yt-dlp format selector for MP4 capped at [maxHeight] (0 = best). */
fun videoFormat(maxHeight: Int): String {
    val h = if (maxHeight > 0) "[height<=$maxHeight]" else ""
    return "bv*$h[ext=mp4]+ba[ext=m4a]/b$h[ext=mp4]/bv*$h+ba/b$h"
}

private val transientErrorRegex = Regex(
    "timed out|timeout|connection (reset|aborted|refused)|temporary failure|network is unreachable|" +
        "unexpected end of|incomplete read|http error 5\\d\\d|http error 429|urlopen error|remote end closed|ssl error|sslerror",
    RegexOption.IGNORE_CASE,
)

private val scBlockedError = Regex("""\[soundcloud\]\s+(\d+):""")
private val scBlockedReason = Regex("DRM protected|geo restriction", RegexOption.IGNORE_CASE)

/** The SoundCloud track id when [message] is a permanently undownloadable (DRM/geo) yt-dlp error, else null. */
fun blockedSoundCloudId(message: String?): String? =
    if (message != null && scBlockedReason.containsMatchIn(message)) scBlockedError.find(message)?.groupValues?.get(1) else null

/** `ytsearch1:` query "title - artist" for a YouTube fallback download; artist may be blank/unknown. */
fun youtubeSearchQuery(title: String, artist: String): String =
    "ytsearch1:" + listOf(title.trim(), artist.trim()).filter { it.isNotEmpty() }.joinToString(" - ")

/** yt-dlp `--match-filter` expression accepting durations within ±20% (at least ±10s) of [durationMs], or null when unknown. */
fun durationMatchFilter(durationMs: Long): String? {
    if (durationMs <= 0) return null
    val s = durationMs / 1000
    val tol = maxOf(10, s / 5)
    return "duration>=${s - tol} & duration<=${s + tol}"
}

/** True when a yt-dlp failure looks like a network hiccup that is worth retrying (partial files are resumed). */
fun isTransientDownloadError(message: String?): Boolean = message != null && transientErrorRegex.containsMatchIn(message)

private const val SPACE_MARGIN = 32L shl 20
private const val UNKNOWN_DURATION_BYTES = 150L shl 20

/** Rough size of a finished download, used to refuse downloads that clearly do not fit (0 duration = unknown/live). */
fun estimateDownloadBytes(durationMs: Long, audioOnly: Boolean, maxHeight: Int): Long {
    if (durationMs <= 0) return UNKNOWN_DURATION_BYTES
    val bytesPerSecond = when {
        audioOnly -> 40_000L
        maxHeight == 0 -> 1_200_000L
        maxHeight >= 1080 -> 800_000L
        maxHeight >= 720 -> 400_000L
        else -> 200_000L
    }
    return durationMs / 1000 * bytesPerSecond + SPACE_MARGIN
}

/** Suggested number of simultaneous downloads for a measured connection speed in Mbit/s. */
fun recommendedConcurrent(mbps: Double): Int = when {
    mbps < 5 -> 1
    mbps < 15 -> 2
    mbps < 40 -> 3
    mbps < 100 -> 4
    else -> 5
}.coerceAtMost(com.blacktube.app.data.MAX_CONCURRENT_DOWNLOADS)

/** Downloads test data for a few seconds and returns the speed in Mbit/s, or null on failure. */
suspend fun measureSpeedMbps(): Double? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    runCatching {
        val conn = java.net.URL("https://speed.cloudflare.com/__down?bytes=25000000").openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 5000; conn.readTimeout = 5000
        try {
            val buf = ByteArray(64 * 1024)
            var total = 0L
            val start = System.nanoTime()
            conn.inputStream.use { s ->
                while (System.nanoTime() - start < 5_000_000_000L) { val n = s.read(buf); if (n < 0) break; total += n }
            }
            val sec = (System.nanoTime() - start) / 1e9
            if (total > 0 && sec > 0) total * 8 / sec / 1e6 else null
        } finally { conn.disconnect() }
    }.getOrNull()
}

/** Groups [ids] into chunks fitting WorkManager's Data limit: ≤ [maxItems] per chunk and sum(len+8) ≤ [maxChars]. An over-long id gets its own chunk. */
fun chunkIds(ids: List<String>, maxItems: Int = DownloadScheduler.MAX_IDS_PER_JOB, maxChars: Int = 6000): List<List<String>> {
    if (ids.isEmpty()) return emptyList()
    val chunks = mutableListOf<MutableList<String>>()
    var items = 0
    var chars = 0
    for (id in ids) {
        val cost = id.length + 8
        if (items >= maxItems || (items > 0 && chars + cost > maxChars)) {
            chunks.add(mutableListOf())
            items = 0; chars = 0
        }
        if (chunks.isEmpty()) chunks.add(mutableListOf())
        chunks.last().add(id)
        items++; chars += cost
    }
    return chunks
}

/** Formats a number of seconds as `m:ss` or `h:mm:ss`. */
fun formatDuration(sec: Long): String =
    if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec % 3600 / 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
