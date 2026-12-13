package com.blacktube.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.blacktube.app.R
import com.blacktube.app.container
import kotlinx.coroutines.launch

private fun scSegments(url: String): List<String>? {
    val u = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return null
    val host = u.host.orEmpty().lowercase()
    if (host != "soundcloud.com" && !host.endsWith(".soundcloud.com")) return null
    return u.pathSegments.filter { it.isNotBlank() }
}

/** SoundCloud playlist pages: sets (`/artist/sets/name`) or public likes (`/user/likes`), downloadable via yt-dlp as a playlist. */
fun isSoundCloudPlaylist(url: String): Boolean {
    val seg = scSegments(url) ?: return false
    return (seg.size >= 3 && seg[1] == "sets") ||
        (seg.size == 2 && seg[1] == "likes" && seg[0] != "you")
}

private val scReservedUsers = setOf("you", "discover", "search", "stream", "upload", "settings")
private val scUserName = Regex("[A-Za-z0-9_-]+")

/** Builds `https://soundcloud.com/<user>/likes` from a bare username or a soundcloud.com profile URL; null if invalid. */
fun soundCloudLikesUrl(input: String): String? {
    val s = input.trim().removePrefix("@")
    val user = if (s.contains("://")) {
        val uri = runCatching { java.net.URI(s) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "soundcloud.com" && !host.endsWith(".soundcloud.com")) return null
        uri.path.orEmpty().split('/').firstOrNull { it.isNotBlank() } ?: return null
    } else s
    if (!scUserName.matches(user) || user.lowercase() in scReservedUsers) return null
    return "https://soundcloud.com/$user/likes"
}

/** Strips site suffixes/prefixes from a page title so it can be used as a file name. */
fun cleanPageTitle(title: String?): String = title.orEmpty()
    .removeSuffix(" - YouTube")
    .replace(Regex("\\s*\\|\\s*Listen (online )?(to .*)?(for free )?(on|to) SoundCloud$", RegexOption.IGNORE_CASE), "")
    .removePrefix("Stream ")
    .trim()

suspend fun resolveShortLink(url: String): String {
    if (!android.net.Uri.parse(url).host.equals("on.soundcloud.com", true)) return url
    return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            var cur = url
            repeat(5) {
                val c = java.net.URL(cur).openConnection() as java.net.HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 10000; c.readTimeout = 10000
                val loc = c.getHeaderField("Location"); c.disconnect()
                if (loc == null) return@runCatching cur
                cur = java.net.URL(java.net.URL(cur), loc).toString()
                if (!android.net.Uri.parse(cur).host.equals("on.soundcloud.com", true)) return@runCatching cur.substringBefore('?')
            }
            cur
        }.getOrDefault(url)
    }
}

private fun extractUrl(text: String) = Regex("https?://\\S+").find(text)?.value

@Composable
fun LinkDownloadScreen(initialUrl: String?, onConsumed: () -> Unit, onOpenSoundCloud: () -> Unit = {}, onDownload: (DownloadRequest) -> Unit) {
    var input by remember { mutableStateOf("") }
    var chooser by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val url = extractUrl(input)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var resolving by remember { mutableStateOf(false) }
    val open = { u: String -> scope.launch { resolving = true; chooser = resolveShortLink(u); resolving = false } }

    val container = LocalContext.current.container
    val savedScUser by container.settings.soundCloudUser.collectAsState(initial = "")
    var scInput by remember { mutableStateOf("") }
    LaunchedEffect(savedScUser) { if (scInput.isBlank()) scInput = savedScUser }
    val fetchLikes: () -> Unit = {
        soundCloudLikesUrl(scInput)?.let { likes ->
            scope.launch { container.settings.setSoundCloudUser(scInput); chooser = likes }
            Unit
        }
    }

    LaunchedEffect(initialUrl) {
        if (initialUrl != null) { input = initialUrl; open(initialUrl); onConsumed() }
    }

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = { com.blacktube.app.ui.components.ScreenTopBar(stringResource(R.string.tab_link)) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp)) {
            OutlinedTextField(
                input, { input = it },
                label = { Text(stringResource(R.string.link_label)) },
                supportingText = { Text(stringResource(R.string.link_hint)) },
                trailingIcon = {
                    IconButton({ clipboard.getText()?.text?.let { input = it } }) { Icon(Icons.Default.ContentPaste, stringResource(R.string.paste)) }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { url?.let { open(it) } }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Button({ url?.let { open(it) } }, enabled = url != null && !resolving) {
                    Icon(Icons.Default.Download, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.download))
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Text(stringResource(R.string.sc_likes_title), style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                scInput, { scInput = it },
                label = { Text(stringResource(R.string.sc_likes_label)) },
                supportingText = { Text(stringResource(R.string.sc_likes_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { fetchLikes() }),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Button(fetchLikes, enabled = soundCloudLikesUrl(scInput) != null && !resolving) {
                    Icon(Icons.Default.Favorite, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.sc_likes_fetch))
                }
            }
            OutlinedButton(onOpenSoundCloud, Modifier.padding(top = 8.dp)) {
                Icon(Icons.Default.Language, null, Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.sc_open_web))
            }
            Text(stringResource(R.string.sc_open_web_hint), style = androidx.compose.material3.MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
    }

    chooser?.let { u ->
        DownloadDialog(u, null, { emptyList() }, { chooser = null }, onDownload, allowPage = false)
    }
}
