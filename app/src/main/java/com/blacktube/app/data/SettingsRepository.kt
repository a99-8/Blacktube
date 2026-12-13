package com.blacktube.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("settings")

const val MAX_CONCURRENT_DOWNLOADS = 4
const val DEFAULT_CONCURRENT_DOWNLOADS = 2
const val DEFAULT_ADBLOCK_URL = "https://raw.githubusercontent.com/Cats-Team/AdRules/main/adblock_plus.txt"

class SettingsRepository(private val context: Context) {
    private val dirKey = stringPreferencesKey("download_tree_uri")

    private val themeKey = stringPreferencesKey("theme_mode")
    private val dynamicKey = booleanPreferencesKey("dynamic_color")

    /** One of "system", "light", "dark". */
    val themeMode: Flow<String> = context.dataStore.data.map { it[themeKey] ?: "system" }
    val dynamicColor: Flow<Boolean> = context.dataStore.data.map { it[dynamicKey] ?: true }

    suspend fun setThemeMode(mode: String) { context.dataStore.edit { it[themeKey] = mode } }
    suspend fun setDynamicColor(on: Boolean) { context.dataStore.edit { it[dynamicKey] = on } }

    private val heightKey = intPreferencesKey("video_max_height")
    private val audioQKey = stringPreferencesKey("audio_quality")
    private val adUrlKey = stringPreferencesKey("adblock_rules_url")

    private fun heightKeyFor(shorts: Boolean, mobile: Boolean) =
        intPreferencesKey("${if (shorts) "shorts" else "video"}_height_${if (mobile) "mobile" else "wifi"}")

    /** Max video height in pixels (0 = best) for regular videos / Shorts on Wi-Fi or mobile data; falls back to the legacy single setting. */
    fun heightFlow(shorts: Boolean, mobile: Boolean): Flow<Int> =
        context.dataStore.data.map { it[heightKeyFor(shorts, mobile)] ?: it[heightKey] ?: 0 }

    suspend fun setHeight(shorts: Boolean, mobile: Boolean, h: Int) { context.dataStore.edit { it[heightKeyFor(shorts, mobile)] = h } }
    private fun playKey(shorts: Boolean, mobile: Boolean) =
        intPreferencesKey("play_${if (shorts) "shorts" else "video"}_${if (mobile) "mobile" else "wifi"}")

    /** Max in-browser playback height in pixels; 0 = automatic. */
    fun playHeightFlow(shorts: Boolean, mobile: Boolean): Flow<Int> = context.dataStore.data.map { it[playKey(shorts, mobile)] ?: 0 }
    suspend fun setPlayHeight(shorts: Boolean, mobile: Boolean, h: Int) { context.dataStore.edit { it[playKey(shorts, mobile)] = h } }

    suspend fun resolveHeight(shorts: Boolean, mobile: Boolean): Int = heightFlow(shorts, mobile).first()
    /** yt-dlp audio quality: "0" (best), "192K" or "128K". */
    val audioQuality: Flow<String> = context.dataStore.data.map { it[audioQKey] ?: "0" }
    val adblockRulesUrl: Flow<String> = context.dataStore.data.map { it[adUrlKey] ?: DEFAULT_ADBLOCK_URL }

    suspend fun setAudioQuality(q: String) { context.dataStore.edit { it[audioQKey] = q } }
    suspend fun setAdblockRulesUrl(url: String) { context.dataStore.edit { it[adUrlKey] = url.trim() } }

    private val scUserKey = stringPreferencesKey("soundcloud_user")
    private val scAutoSyncKey = booleanPreferencesKey("soundcloud_auto_sync")
    private val scSyncKey = stringPreferencesKey("soundcloud_sync_result")

    /** SoundCloud username or profile link used to fetch liked tracks. */
    val soundCloudUser: Flow<String> = context.dataStore.data.map { it[scUserKey] ?: "" }
    suspend fun setSoundCloudUser(u: String) { context.dataStore.edit { it[scUserKey] = u.trim() } }

    /** Download missing SoundCloud likes automatically when the app starts. */
    val soundCloudAutoSync: Flow<Boolean> = context.dataStore.data.map { it[scAutoSyncKey] ?: true }
    suspend fun setSoundCloudAutoSync(on: Boolean) { context.dataStore.edit { it[scAutoSyncKey] = on } }

    /** Last SoundCloud sync result encoded as `likes|matched|missing|blocked|epochMillis`. */
    val scSyncResult: Flow<String?> = context.dataStore.data.map { it[scSyncKey] }
    suspend fun setScSyncResult(v: String) { context.dataStore.edit { it[scSyncKey] = v } }

    private val scExcludedKey = stringSetPreferencesKey("sc_excluded_ids")
    private val scTracksKey = stringPreferencesKey("sc_tracks")

    /** SoundCloud track ids the user unticked: never downloaded automatically. */
    val soundCloudExcluded: Flow<Set<String>> = context.dataStore.data.map { it[scExcludedKey] ?: emptySet() }
    suspend fun setSoundCloudExcluded(id: String, excluded: Boolean) {
        context.dataStore.edit { it[scExcludedKey] = (it[scExcludedKey] ?: emptySet()).let { s -> if (excluded) s + id else s - id } }
    }

    /** Likes seen in the last sync, one `trackId\ttitle` per line. */
    val soundCloudTracks: Flow<String> = context.dataStore.data.map { it[scTracksKey] ?: "" }
    suspend fun setSoundCloudTracks(v: String) { context.dataStore.edit { it[scTracksKey] = v } }

    private val scYtFallbackKey = booleanPreferencesKey("sc_youtube_fallback")
    private val scBlockedKey = stringSetPreferencesKey("sc_blocked_ids")

    /** SoundCloud track ids yt-dlp cannot download (DRM / geo restricted). */
    val soundCloudBlocked: Flow<Set<String>> = context.dataStore.data.map { it[scBlockedKey] ?: emptySet() }
    suspend fun addSoundCloudBlocked(id: String) { context.dataStore.edit { it[scBlockedKey] = (it[scBlockedKey] ?: emptySet()) + id } }
    suspend fun removeSoundCloudBlocked(id: String) { context.dataStore.edit { it[scBlockedKey] = (it[scBlockedKey] ?: emptySet()) - id } }
    suspend fun clearSoundCloudBlocked() { context.dataStore.edit { it.remove(scBlockedKey) } }

    /** Download a YouTube copy of a SoundCloud track that is DRM protected or geo restricted. */
    val scYoutubeFallback: Flow<Boolean> = context.dataStore.data.map { it[scYtFallbackKey] ?: true }
    suspend fun setScYoutubeFallback(on: Boolean) { context.dataStore.edit { it[scYtFallbackKey] = on } }

    private val wifiOnlyKey = booleanPreferencesKey("download_wifi_only")
    private val chargingOnlyKey = booleanPreferencesKey("download_charging_only")
    private val maxConcurrentKey = intPreferencesKey("download_max_concurrent")
    private val autoUpdateKey = booleanPreferencesKey("ytdlp_auto_update")

    /** Only start downloads on an unmetered (Wi-Fi) connection. */
    val wifiOnly: Flow<Boolean> = context.dataStore.data.map { it[wifiOnlyKey] ?: false }
    /** Only run downloads while the device is charging. */
    val chargingOnly: Flow<Boolean> = context.dataStore.data.map { it[chargingOnlyKey] ?: false }
    /** How many downloads may run at the same time (1..[MAX_CONCURRENT_DOWNLOADS]). */
    val maxConcurrent: Flow<Int> = context.dataStore.data.map { (it[maxConcurrentKey] ?: DEFAULT_CONCURRENT_DOWNLOADS).coerceIn(1, MAX_CONCURRENT_DOWNLOADS) }
    val autoUpdateYtDlp: Flow<Boolean> = context.dataStore.data.map { it[autoUpdateKey] ?: true }

    private val rememberPositionKey = booleanPreferencesKey("remember_position")
    /** Resume partly played tracks where they were left off. */
    val rememberPosition: Flow<Boolean> = context.dataStore.data.map { it[rememberPositionKey] ?: true }
    suspend fun setRememberPosition(on: Boolean) { context.dataStore.edit { it[rememberPositionKey] = on } }

    private val librarySortKey = stringPreferencesKey("library_sort")
    private val librarySortReversedKey = booleanPreferencesKey("library_sort_reversed")
    /** Last library sort: enum name and whether it is reversed. */
    val librarySort: Flow<Pair<String, Boolean>> = context.dataStore.data.map { (it[librarySortKey] ?: "Date") to (it[librarySortReversedKey] ?: false) }
    suspend fun setLibrarySort(name: String, reversed: Boolean) { context.dataStore.edit { it[librarySortKey] = name; it[librarySortReversedKey] = reversed } }

    private val shortsAutoplayKey = booleanPreferencesKey("shorts_autoplay")
    /** Move to the next Short automatically when one finishes. */
    val shortsAutoplay: Flow<Boolean> = context.dataStore.data.map { it[shortsAutoplayKey] ?: true }
    suspend fun setShortsAutoplay(on: Boolean) { context.dataStore.edit { it[shortsAutoplayKey] = on } }

    suspend fun setWifiOnly(on: Boolean) { context.dataStore.edit { it[wifiOnlyKey] = on } }
    suspend fun setChargingOnly(on: Boolean) { context.dataStore.edit { it[chargingOnlyKey] = on } }
    suspend fun setMaxConcurrent(n: Int) { context.dataStore.edit { it[maxConcurrentKey] = n.coerceIn(1, MAX_CONCURRENT_DOWNLOADS) } }
    suspend fun setAutoUpdateYtDlp(on: Boolean) { context.dataStore.edit { it[autoUpdateKey] = on } }

    /** SAF tree uri chosen by the user, or null for the app default folder. */
    val downloadTreeUri: Flow<String?> = context.dataStore.data.map { it[dirKey] }

    suspend fun currentTreeUri(): String? = downloadTreeUri.first()

    suspend fun setDownloadTreeUri(uri: String?) {
        context.dataStore.edit { if (uri == null) it.remove(dirKey) else it[dirKey] = uri }
    }
}
