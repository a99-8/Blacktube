package com.blacktube.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.blacktube.app.R
import com.blacktube.app.download.PlaylistEntryMeta
import com.blacktube.app.download.PlaylistMeta
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private val SC_RESERVED_FIRST = setOf(
    "you", "discover", "search", "stream", "upload", "settings", "pages", "terms-of-use", "charts",
    "mobile", "notifications", "messages", "people", "imprint", "jobs", "popular", "tags", "signin",
    "logout", "feed", "home", "stations", "artist-tools", "creator", "creators", "go", "connect",
    "legal", "community-guidelines", "press", "help", "premium", "subscription", "checkout", "apps",
    "pro", "sitemap", "robots.txt",
)
private val SC_RESERVED_SECOND = setOf(
    "sets", "likes", "tracks", "albums", "reposts", "followers", "following", "popular-tracks",
    "comments", "spotlight", "playlists", "sounds", "stations", "toptracks", "insights", "recommended",
)

/** Normalises an `a[href]` to `https://soundcloud.com/<artist>/<track>` (secret `s-` links kept); null when the href isn't a track page. */
fun soundCloudTrackUrl(href: String): String? {
    val uri = runCatching { java.net.URI(href.trim()) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (host !in setOf("soundcloud.com", "www.soundcloud.com", "m.soundcloud.com")) return null
    val seg = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
    if (seg.firstOrNull() in SC_RESERVED_FIRST || seg.getOrNull(1) in SC_RESERVED_SECOND) return null
    val parts = when {
        seg.size == 2 -> seg
        seg.size == 3 && seg[2].startsWith("s-") -> seg
        else -> return null
    }
    return "https://soundcloud.com/" + parts.joinToString("/")
}

/** Dedupes (href, text) page anchors into track entries, keeping first-appearance order and the longest non-blank title seen per URL. */
fun collectSoundCloudTracks(links: List<Pair<String, String>>): List<PlaylistEntryMeta> {
    val order = LinkedHashMap<String, String>()
    for ((href, text) in links) {
        val url = soundCloudTrackUrl(href) ?: continue
        val clean = text.replace(Regex("\\s+"), " ").trim()
        val prev = order[url]
        order[url] = when {
            prev == null -> clean
            prev.isNotBlank() && prev.length >= clean.length -> prev
            else -> clean
        }
    }
    return order.map { (url, title) ->
        PlaylistEntryMeta(url, title.ifBlank { url.substringAfterLast('/').replace('-', ' ') })
    }
}

/** Returns JSON `[[href, text], ...]` for every anchor on the page; filtering happens in Kotlin. */
const val SC_SCRAPE_JS =
    "(function(){var out=[];document.querySelectorAll('a[href]').forEach(function(a){out.push([a.href,(a.textContent||a.getAttribute('aria-label')||a.title||'')])});return JSON.stringify(out)})()"

/** Scrolls the page to the bottom so lazy-loaded rows render. */
const val SC_SCROLL_JS =
    "(function(){var e=document.scrollingElement||document.documentElement;e.scrollTop=e.scrollHeight;window.scrollTo(0,document.body.scrollHeight);return 1})()"

private const val SC_LIKES_URL = "https://soundcloud.com/you/likes"
private const val SC_MAX_TRACKS = 5000
private const val SC_STALE_ROUNDS = 4

private suspend fun evalJs(webView: WebView, js: String): String? = suspendCancellableCoroutine { cont ->
    webView.evaluateJavascript(js) { cont.resume(it) }
}

private fun parseScrapePairs(raw: String?): List<Pair<String, String>> = runCatching {
    val arr = org.json.JSONArray(org.json.JSONTokener(raw).nextValue() as String)
    (0 until arr.length()).map { arr.getJSONArray(it).let { r -> r.getString(0) to r.getString(1) } }
}.getOrDefault(emptyList())

/** In-app SoundCloud browser: sign in, open likes, then auto-scroll the page and collect every track link for download. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SoundCloudWebScreen(onBack: () -> Unit, onDownload: (DownloadRequest) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var popup by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var collecting by remember { mutableStateOf(false) }
    var found by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<PlaylistEntryMeta>?>(null) }
    var confirmData by remember { mutableStateOf<Triple<List<String>, String, Map<String, String>>?>(null) }
    val noTracks = stringResource(R.string.sc_no_tracks)
    val likesTitle = stringResource(R.string.sc_likes_title)

    fun closePopup() {
        popup?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); it.destroy() }
        popup = null
    }

    val webView = remember {
        WebView(context).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(" Version/4.0", "")
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                    val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                    closePopup()
                    popup = createAuthPopup(view.context, { it.contains("soundcloud.com") }, { u -> closePopup(); view.loadUrl(u) }, ::closePopup)
                    transport.webView = popup
                    resultMsg.sendToTarget()
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean =
                    request.url.scheme != "http" && request.url.scheme != "https"
                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    canGoBack = view.canGoBack()
                }
                override fun onPageFinished(view: WebView, url: String) {
                    canGoBack = view.canGoBack()
                }
            }
            loadUrl(SC_LIKES_URL)
        }
    }

    DisposableEffect(Unit) {
        onDispose { CookieManager.getInstance().flush(); closePopup(); webView.destroy() }
    }

    BackHandler {
        if (popup != null) closePopup()
        else if (webView.canGoBack()) webView.goBack()
        else onBack()
    }

    val startCollect = {
        if (!collecting) scope.launch {
            collecting = true
            found = 0
            var tracks = emptyList<PlaylistEntryMeta>()
            var stale = 0
            var prev = -1
            while (stale < SC_STALE_ROUNDS && collecting && tracks.size < SC_MAX_TRACKS) {
                tracks = collectSoundCloudTracks(tracks.map { it.id to it.title } + parseScrapePairs(evalJs(webView, SC_SCRAPE_JS)))
                found = tracks.size
                if (tracks.size > prev) { stale = 0; prev = tracks.size } else stale++
                evalJs(webView, SC_SCROLL_JS)
                delay(1500)
            }
            collecting = false
            if (tracks.isEmpty()) Toast.makeText(context, noTracks, Toast.LENGTH_SHORT).show()
            else entries = tracks
        }
    }

    Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text("SoundCloud") },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton({ webView.loadUrl(SC_LIKES_URL) }) { Icon(Icons.Default.Favorite, stringResource(R.string.sc_likes_title)) }
                    IconButton({ webView.reload() }) { Icon(Icons.Default.Refresh, stringResource(R.string.retry)) }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = startCollect,
                icon = { Icon(Icons.Default.Download, null) },
                text = { Text(stringResource(R.string.sc_download_page)) },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
            popup?.let { AuthPopupOverlay(it, ::closePopup) }
        }
    }

    if (collecting) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.sc_download_page)) },
            text = {
                Column {
                    Text(stringResource(R.string.sc_loading_tracks, found))
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton({ collecting = false }) { Text(stringResource(R.string.sc_stop)) } },
        )
    }

    entries?.let { list ->
        PickVideosDialog(
            load = { PlaylistMeta(likesTitle, list) },
            onDismiss = { entries = null },
        ) { ids, title, titles ->
            entries = null
            confirmData = Triple(ids, title, titles)
        }
    }

    confirmData?.let { (ids, title, titles) ->
        var saveAsPlaylist by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { confirmData = null },
            title = { Text(stringResource(R.string.download_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.sc_download_mp3, ids.size))
                    Row(
                        Modifier.fillMaxWidth().selectable(saveAsPlaylist, onClick = { saveAsPlaylist = !saveAsPlaylist }).padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(saveAsPlaylist, null)
                        Text(stringResource(R.string.save_as_playlist), Modifier.padding(start = 12.dp))
                    }
                }
            },
            confirmButton = {
                TextButton({
                    onDownload(DownloadRequest(webView.url.orEmpty(), audioOnly = true, playlist = true, ids = ids, playlistTitle = title, titles = titles, saveAsPlaylist = saveAsPlaylist))
                    confirmData = null
                }) { Text(stringResource(R.string.mp3_audio)) }
            },
            dismissButton = { TextButton({ confirmData = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
