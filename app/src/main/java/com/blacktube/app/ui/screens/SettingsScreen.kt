package com.blacktube.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.blacktube.app.R
import com.blacktube.app.ui.SettingsViewModel

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))

@Composable
private fun RadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, onClick = onSelect, role = Role.RadioButton), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null, Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp))
        Text(label)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
private fun QualityRow(label: String, height: Int, zeroLabel: Int = R.string.quality_best, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = listOf(0, 1080, 720, 480, 360)
    @Composable fun name(h: Int) = if (h == 0) stringResource(zeroLabel) else "${h}p"
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        androidx.compose.foundation.layout.Box {
            OutlinedButton({ open = true }) { Text(name(height)) }
            androidx.compose.material3.DropdownMenu(open, { open = false }) {
                options.forEach { h -> androidx.compose.material3.DropdownMenuItem({ Text(name(h)) }, { open = false; onChange(h) }) }
            }
        }
    }
}

@Composable
private fun SettingsLink(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.padding(end = 16.dp).size(28.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SubScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.material3.Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = {
            androidx.compose.material3.CenterAlignedTopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) { content() }
    }
}

@Composable
fun SettingsScreen(onSection: (String) -> Unit) {
    androidx.compose.material3.Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = { com.blacktube.app.ui.components.ScreenTopBar(stringResource(R.string.tab_settings)) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            SettingsLink(Icons.Default.Tune, stringResource(R.string.settings_general)) { onSection("general") }
            HorizontalDivider()
            SettingsLink(Icons.Default.SmartDisplay, stringResource(R.string.settings_youtube)) { onSection("youtube") }
            HorizontalDivider()
            SettingsLink(Icons.Default.Download, stringResource(R.string.downloads)) { onSection("downloads") }
            HorizontalDivider()
            SettingsLink(Icons.Default.CloudQueue, stringResource(R.string.settings_soundcloud)) { onSection("soundcloud") }
        }
    }
}

@Composable
fun GeneralSettingsScreen(vm: SettingsViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val themeMode by vm.themeMode.collectAsState()
    val dynamic by vm.dynamicColor.collectAsState()
    val rememberPosition by vm.rememberPosition.collectAsState()
    var language by remember { mutableStateOf(AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-')) }

    SubScaffold(stringResource(R.string.settings_general), onBack) {
        SectionTitle(stringResource(R.string.settings_language))
        listOf("" to R.string.language_system, "en" to R.string.language_en, "ar" to R.string.language_ar).forEach { (tag, name) ->
            RadioRow(stringResource(name), language == tag) {
                language = tag
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
            }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))

        SectionTitle(stringResource(R.string.settings_theme))
        listOf("system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark).forEach { (mode, name) ->
            RadioRow(stringResource(name), themeMode == mode) { vm.setThemeMode(mode) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_dynamic_color), Modifier.weight(1f))
            Switch(dynamic, vm::setDynamicColor)
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))

        SectionTitle(stringResource(R.string.settings_playback))
        SwitchRow(stringResource(R.string.remember_position), rememberPosition, vm::setRememberPosition)
        Text(stringResource(R.string.remember_position_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        HorizontalDivider(Modifier.padding(top = 8.dp))

        SectionTitle(stringResource(R.string.settings_background))
        var unrestricted by remember { mutableStateOf(com.blacktube.app.Battery.isUnrestricted(ctx)) }
        val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { unrestricted = com.blacktube.app.Battery.isUnrestricted(ctx) }
        androidx.compose.runtime.DisposableEffect(Unit) {
            val owner = lifecycleOwner
            val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) unrestricted = com.blacktube.app.Battery.isUnrestricted(ctx) }
            owner.lifecycle.addObserver(obs)
            onDispose { owner.lifecycle.removeObserver(obs) }
        }
        Text(stringResource(if (unrestricted) R.string.background_unrestricted else R.string.background_restricted), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.background_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        if (!unrestricted) Button({ batteryLauncher.launch(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))) }, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.background_allow)) }
        OutlinedButton({ com.blacktube.app.Battery.openSettings(ctx) }, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.background_open_settings)) }
    }
}

@Composable
fun YouTubeSettingsScreen(vm: SettingsViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val savedAdUrl by vm.adblockUrl.collectAsState()
    var adUrl by remember(savedAdUrl) { mutableStateOf(savedAdUrl) }
    val adOk = stringResource(R.string.adblock_updated, 0)
    val adFail = stringResource(R.string.adblock_failed, "%s")
    val adStats by vm.adStats.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshAdStats() }
    val dateFmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }

    val shortsAutoplay by vm.shortsAutoplay.collectAsState()
    SubScaffold(stringResource(R.string.settings_youtube), onBack) {
        SwitchRow(stringResource(R.string.shorts_autoplay), shortsAutoplay, vm::setShortsAutoplay)
        Text(stringResource(R.string.shorts_autoplay_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        HorizontalDivider(Modifier.padding(top = 8.dp))
        SectionTitle(stringResource(R.string.video_quality))
        listOf(false to R.string.quality_regular, true to R.string.quality_shorts).forEach { (shorts, title) ->
            Text(stringResource(title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            listOf(false to R.string.quality_on_wifi, true to R.string.quality_on_mobile).forEach { (mobile, label) ->
                val h by vm.heights.getValue(shorts to mobile).collectAsState()
                QualityRow(stringResource(label), h) { vm.setHeight(shorts, mobile, it) }
            }
        }
        Text(stringResource(R.string.quality_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        SectionTitle(stringResource(R.string.playback_quality))
        listOf(false to R.string.quality_regular, true to R.string.quality_shorts).forEach { (shorts, title) ->
            Text(stringResource(title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            listOf(false to R.string.quality_on_wifi, true to R.string.quality_on_mobile).forEach { (mobile, label) ->
                val h by vm.playHeights.getValue(shorts to mobile).collectAsState()
                QualityRow(stringResource(label), h, R.string.quality_auto) { vm.setPlayHeight(shorts, mobile, it) }
            }
        }
        Text(stringResource(R.string.playback_quality_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        HorizontalDivider(Modifier.padding(top = 8.dp))

        SectionTitle(stringResource(R.string.settings_adblock))
        Text(stringResource(R.string.adblock_stats_blocked, java.text.NumberFormat.getInstance().format(adStats.blockedTotal)), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.adblock_stats_rules, adStats.rulesCount, adStats.builtInCount), style = MaterialTheme.typography.bodySmall)
        Text(
            if (adStats.updatedAt > 0) stringResource(R.string.adblock_stats_updated, dateFmt.format(java.util.Date(adStats.updatedAt))) else stringResource(R.string.adblock_stats_builtin_only),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp),
        )
        androidx.compose.material3.OutlinedTextField(adUrl, { adUrl = it }, singleLine = true, label = { Text(stringResource(R.string.adblock_url_hint)) }, modifier = Modifier.fillMaxWidth())
        OutlinedButton(
            {
                vm.updateAdRules(adUrl) { n, err ->
                    Toast.makeText(ctx, if (n != null) adOk.replace("0", n.toString()) else adFail.replace("%s", err.orEmpty()), Toast.LENGTH_LONG).show()
                }
            },
            Modifier.padding(top = 8.dp), enabled = adUrl.startsWith("https://"),
        ) { Text(stringResource(R.string.adblock_update)) }
    }
}

@Composable
fun DownloadSettingsScreen(vm: SettingsViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val treeUri by vm.treeUri.collectAsState()
    val audioQuality by vm.audioQuality.collectAsState()
    val wifiOnly by vm.wifiOnly.collectAsState()
    val chargingOnly by vm.chargingOnly.collectAsState()
    val maxConcurrent by vm.maxConcurrent.collectAsState()
    val autoUpdate by vm.autoUpdateYtDlp.collectAsState()
    val engine by vm.ytDlpInfo.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshEngineInfo() }
    val dateFmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    val updated = stringResource(R.string.settings_updated)
    val failedFmt = stringResource(R.string.settings_update_failed, "%s")

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            vm.setTree(uri.toString())
        }
    }
    val defaultDir = stringResource(R.string.settings_default_dir)
    val label = treeUri?.let { Uri.parse(it) }?.let { runCatching { Uri.decode(DocumentsContract.getTreeDocumentId(it)) }.getOrNull() } ?: defaultDir

    SubScaffold(stringResource(R.string.downloads), onBack) {
        SectionTitle(stringResource(R.string.audio_quality))
        listOf("0" to R.string.audio_high, "192K" to R.string.audio_medium, "128K" to R.string.audio_low).forEach { (q, label) ->
            RadioRow(stringResource(label), audioQuality == q) { vm.setAudioQuality(q) }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))

        SectionTitle(stringResource(R.string.settings_download_options))
        SwitchRow(stringResource(R.string.download_wifi_only), wifiOnly, vm::setWifiOnly)
        SwitchRow(stringResource(R.string.download_charging_only), chargingOnly, vm::setChargingOnly)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.download_max_concurrent), Modifier.weight(1f))
            var open by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.Box {
                OutlinedButton({ open = true }) { Text("$maxConcurrent") }
                androidx.compose.material3.DropdownMenu(open, { open = false }) {
                    (1..com.blacktube.app.data.MAX_CONCURRENT_DOWNLOADS).forEach { n -> androidx.compose.material3.DropdownMenuItem({ Text("$n") }, { open = false; vm.setMaxConcurrent(n) }) }
                }
            }
        }
        val speed by vm.speedMbps.collectAsState()
        val testing by vm.speedTesting.collectAsState()
        val ctxS = LocalContext.current
        val speedFailed = stringResource(R.string.speed_test_failed)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.net_speed))
                Text(
                    speed?.let { stringResource(R.string.net_speed_value, "%.1f".format(it), com.blacktube.app.download.recommendedConcurrent(it)) } ?: stringResource(R.string.net_speed_unknown),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (testing) androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp), strokeWidth = 2.dp)
            OutlinedButton({ vm.testSpeed { Toast.makeText(ctxS, speedFailed, Toast.LENGTH_SHORT).show() } }, enabled = !testing) { Text(stringResource(R.string.refresh_speed)) }
        }
        speed?.let { s -> androidx.compose.material3.TextButton({ vm.setMaxConcurrent(com.blacktube.app.download.recommendedConcurrent(s)) }) { Text(stringResource(R.string.apply_recommended)) } }
        Text(stringResource(R.string.download_options_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        HorizontalDivider(Modifier.padding(top = 8.dp))

        SectionTitle(stringResource(R.string.settings_download_dir))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
        Button({ picker.launch(null) }) { Text(stringResource(R.string.settings_choose_folder)) }
        if (treeUri != null) OutlinedButton({ vm.setTree(null) }, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.settings_reset_default)) }
        HorizontalDivider(Modifier.padding(top = 16.dp))

        SectionTitle(stringResource(R.string.settings_engine))
        Text(stringResource(R.string.settings_engine_hint), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.ytdlp_version, engine.version ?: "…"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        Text(
            if (engine.lastUpdate > 0) stringResource(R.string.ytdlp_last_update, dateFmt.format(java.util.Date(engine.lastUpdate))) else stringResource(R.string.ytdlp_never_updated),
            style = MaterialTheme.typography.bodySmall,
        )
        SwitchRow(stringResource(R.string.ytdlp_auto_update), autoUpdate, vm::setAutoUpdateYtDlp)
        OutlinedButton(
            { vm.updateYtDlp { err -> Toast.makeText(ctx, if (err == null) updated else failedFmt.replace("%s", err), Toast.LENGTH_LONG).show() } },
            Modifier.padding(top = 8.dp), enabled = !engine.updating,
        ) {
            if (engine.updating) androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
            Text(stringResource(if (engine.updating) R.string.ytdlp_updating else R.string.settings_update_ytdlp))
        }
    }
}

@Composable
fun SoundCloudSettingsScreen(vm: SettingsViewModel, onBack: () -> Unit) {
    val savedUser by vm.soundCloudUser.collectAsState()
    var user by remember(savedUser) { mutableStateOf(savedUser) }
    val autoSync by vm.soundCloudAutoSync.collectAsState()
    val state by vm.scSyncState.collectAsState()
    val last by vm.scLastSync.collectAsState()
    val today by vm.scTodayCount.collectAsState()
    val syncing = state is com.blacktube.app.download.SyncState.Syncing
    val done = state as? com.blacktube.app.download.SyncState.Done
    val result = done?.result ?: last
    val dateFmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
    val save = { vm.setSoundCloudUser(user) }

    SubScaffold(stringResource(R.string.settings_soundcloud), onBack) {
        OutlinedTextField(
            user, { user = it },
            label = { Text(stringResource(R.string.sc_likes_label)) },
            supportingText = { Text(stringResource(R.string.sc_likes_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { save() }),
            modifier = Modifier.fillMaxWidth(),
        )
        SwitchRow(stringResource(R.string.sc_auto_sync), autoSync, vm::setSoundCloudAutoSync)
        Text(stringResource(R.string.sc_auto_sync_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        val ytFallback by vm.scYoutubeFallback.collectAsState()
        SwitchRow(stringResource(R.string.sc_yt_fallback), ytFallback, vm::setScYoutubeFallback)
        Text(stringResource(R.string.sc_yt_fallback_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Button({ save(); vm.syncSoundCloud() }, enabled = soundCloudLikesUrl(user) != null && !syncing) {
                if (syncing) androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                Text(stringResource(if (syncing) R.string.sc_syncing else R.string.sc_sync_now))
            }
        }
        (state as? com.blacktube.app.download.SyncState.Failed)?.let {
            Text(stringResource(R.string.sc_sync_failed, it.message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
        if (done != null && done.queued > 0) Text(stringResource(R.string.sc_sync_queued, done.queued), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        if (done != null && done.busy) Text(stringResource(R.string.sc_sync_busy), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        result?.let { r ->
            androidx.compose.material3.Card(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    listOf(
                        R.string.sc_stat_likes to r.likes,
                        R.string.sc_stat_today to today,
                        R.string.sc_stat_matched to r.matched,
                        R.string.sc_stat_missing to r.missing,
                    ).forEach { (label, value) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text("$value", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (r.blocked > 0) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.sc_stat_blocked), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text("${r.blocked}", style = MaterialTheme.typography.bodyMedium)
                        }
                        androidx.compose.material3.TextButton({ vm.retryBlockedLikes() }, enabled = !syncing) { Text(stringResource(R.string.sc_retry_blocked)) }
                    }
                    Text(stringResource(R.string.sc_last_sync, dateFmt.format(java.util.Date(r.at))), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        val scTracks by vm.scTracks.collectAsState()
        val excluded by vm.scExcluded.collectAsState()
        if (scTracks.isNotEmpty()) {
            Text(stringResource(R.string.sc_tracks_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp))
            Text(stringResource(R.string.sc_tracks_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 4.dp))
            scTracks.forEach { t ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(t.id !in excluded, { vm.setScExcluded(t.id, !it) })
                    Text(t.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                }
            }
        }
    }
}
