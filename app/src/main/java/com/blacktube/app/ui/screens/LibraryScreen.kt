package com.blacktube.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.blacktube.app.R
import com.blacktube.app.download.DownloadItem
import com.blacktube.app.download.EntryState
import com.blacktube.app.download.StorageSpace
import com.blacktube.app.player.PlayMode
import com.blacktube.app.ui.LibraryViewModel
import com.blacktube.app.ui.components.EmptyState
import com.blacktube.app.ui.components.ScreenTopBar
import com.blacktube.app.ui.components.TrackActions
import com.blacktube.app.ui.components.TrackRow

private enum class Sort(val label: Int) { Date(R.string.sort_date), Title(R.string.sort_title), Artist(R.string.sort_artist), Duration(R.string.sort_duration), Size(R.string.sort_size) }

@Composable
private fun speedText(bps: Long): String =
    stringResource(R.string.speed_fmt, android.text.format.Formatter.formatFileSize(LocalContext.current, bps))

private fun etaText(sec: Long) = com.blacktube.app.download.formatDuration(sec)

@Composable
private fun StorageIndicator(space: StorageSpace) {
    val ctx = LocalContext.current
    val low = space.totalBytes > 0 && space.freeBytes < space.totalBytes / 10
    val color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Storage, null, Modifier.padding(end = 8.dp), tint = color)
            Text(
                stringResource(R.string.library_free_space, android.text.format.Formatter.formatFileSize(ctx, space.freeBytes), android.text.format.Formatter.formatFileSize(ctx, space.totalBytes), if (space.totalBytes > 0) (space.freeBytes * 100 / space.totalBytes).toInt() else 0),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        LinearProgressIndicator({ space.usedFraction }, Modifier.fillMaxWidth().padding(top = 6.dp), color = color)
        if (low) Text(stringResource(R.string.library_space_low), style = MaterialTheme.typography.labelSmall, color = color, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun LibraryScreen(vm: LibraryViewModel) {
    val allTracks by vm.tracks.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val downloads by vm.downloads.collectAsState()
    val missing by vm.missing.collectAsState()
    val space by vm.space.collectAsState()
    val resume by vm.resumePositions.collectAsState()
    val player by vm.playerState.collectAsState()
    val playingId = player.current?.mediaId?.toLongOrNull()?.takeIf { player.isPlaying }
    val currentId = player.current?.mediaId?.toLongOrNull()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val sortPref by vm.sortPref.collectAsState()
    val sort = Sort.entries.firstOrNull { it.name == sortPref?.first } ?: Sort.Date
    val sortReversed = sortPref?.second ?: false
    val sizes by vm.sizes.collectAsState()
    var sortMenu by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var pickPlaylist by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var bulkRename by remember { mutableStateOf(false) }
    var confirmClean by remember { mutableStateOf(false) }
    var expandedIds by remember { mutableStateOf(setOf<String>()) }
    val selectionMode = selectedIds.isNotEmpty()
    BackHandler(selectionMode) { selectedIds = emptySet() }

    LaunchedEffect(Unit) { vm.refreshMissing() }
    LaunchedEffect(Unit) { vm.refreshSpace() }
    val ctx = LocalContext.current
    val renameFailed = stringResource(R.string.rename_failed)

    val tracks = remember(allTracks, query, sort, sortReversed, sizes) {
        allTracks.filter { query.isBlank() || it.title.contains(query, true) || it.artist.contains(query, true) }
            .let { list ->
                when (sort) {
                    Sort.Date -> list
                    Sort.Title -> list.sortedBy { it.title.lowercase() }
                    Sort.Artist -> list.sortedBy { it.artist.lowercase() }
                    Sort.Duration -> list.sortedByDescending { it.durationMs }
                    Sort.Size -> list.sortedByDescending { sizes[it.id] ?: 0L }
                }
            }.let { if (sortReversed) it.reversed() else it
            }
    }

    val selectedTracks = tracks.filter { it.id in selectedIds }
    val toggleSelect = { id: Long -> selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id }

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = {
            if (selectionMode) SelectionTopBar(
                selectedTracks.size,
                allSelected = selectedTracks.size == tracks.size,
                onClose = { selectedIds = emptySet() },
                onSelectAll = { selectedIds = if (selectedTracks.size == tracks.size) emptySet() else tracks.map { it.id }.toSet() },
                onAddToPlaylist = { pickPlaylist = true },
                onRename = { bulkRename = true },
                onToggleThumbnail = { vm.setHideThumbnail(selectedTracks, selectedTracks.any { !it.hideThumbnail }); selectedIds = emptySet() },
                hideThumbnail = selectedTracks.any { !it.hideThumbnail },
                onDelete = { confirmDelete = true },
            ) else ScreenTopBar(stringResource(R.string.tab_library)) {
                IconButton({ searching = !searching; if (!searching) query = "" }) { Icon(if (searching) Icons.Default.Close else Icons.Default.Search, stringResource(R.string.search_library)) }
                IconButton({ vm.play(tracks, tracks.indices.random(), fromStart = true) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Default.PlayArrow, stringResource(R.string.play_library)) }
                IconButton({ vm.cyclePlayMode() }, enabled = tracks.isNotEmpty()) {
                    Icon(
                        when (player.playMode) {
                            PlayMode.Sequential -> Icons.Default.FormatListNumbered
                            PlayMode.Shuffle -> Icons.Default.Shuffle
                            PlayMode.RepeatOne -> Icons.Default.RepeatOne
                        },
                        stringResource(when (player.playMode) {
                            PlayMode.Sequential -> R.string.play_mode_order
                            PlayMode.Shuffle -> R.string.shuffle
                            PlayMode.RepeatOne -> R.string.repeat_one
                        }),
                    )
                }
                IconButton({ sortMenu = true }) { Icon(Icons.Default.Sort, stringResource(R.string.sort)) }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    Sort.entries.forEach { s ->
                        DropdownMenuItem({ Text(stringResource(s.label) + if (s == sort && sortReversed) " ↑" else if (s == sort) " ↓" else "", color = if (s == sort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }, { if (s == sort) vm.saveSort(s.name, !sortReversed) else vm.saveSort(s.name, false); sortMenu = false })
                    }
                }
            }
        },
        floatingActionButton = {
            val idx = tracks.indexOfFirst { it.id == currentId }
            if (idx >= 0 && !selectionMode) androidx.compose.material3.SmallFloatingActionButton({
                val header = (if (searching) 1 else 0) + (if (space?.totalBytes?.let { it > 0 } == true) 1 else 0) + (if (missing.isNotEmpty()) 1 else 0) + (if (downloads.isNotEmpty()) 1 + downloads.size else 0) + 1
                scope.launch { listState.animateScrollToItem(header + idx) }
            }) { Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.now_playing_locate)) }
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState) {
            if (searching) item {
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(stringResource(R.string.search_library)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
            }
            space?.takeIf { it.totalBytes > 0 }?.let { sp -> item { StorageIndicator(sp) } }
            if (missing.isNotEmpty()) item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.missing_files_count, missing.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton({ confirmClean = true }) { Text(stringResource(R.string.remove_missing)) }
                }
            }
            if (downloads.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.downloads), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        val total = downloads.filter { it.state == WorkInfo.State.RUNNING }.sumOf { it.speedBps }
                        if (total > 0) Text(stringResource(R.string.total_speed, speedText(total)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        if (downloads.any { it.state.isFinished }) TextButton(vm::clearFinishedDownloads) { Text(stringResource(R.string.clear_finished)) }
                    }
                }
                items(downloads, key = { it.id }) { d ->
                    DownloadCard(
                        d, expanded = d.id in expandedIds,
                        onToggleExpanded = { expandedIds = if (d.id in expandedIds) expandedIds - d.id else expandedIds + d.id },
                        onPause = { vm.pauseDownload(d.id) }, onResume = { vm.resumeDownload(d.id) },
                        onCancel = { vm.cancelDownload(d.id) }, onSkip = { vm.skipDownloadEntry(d.id, it) }, onRequeue = { vm.requeueDownloadEntry(d.id, it) },
                        onRetry = d.retry?.let { r -> { vm.retryDownload(r) } },
                    )
                }
            }
            item { Text(stringResource(R.string.library_count, tracks.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp)) }
            if (allTracks.isEmpty()) item { EmptyState(Icons.Default.LibraryMusic, stringResource(R.string.library_empty)) }
            else if (tracks.isEmpty()) item { EmptyState(Icons.Default.Search, stringResource(R.string.library_no_results)) }
            items(tracks, key = { it.id }) { t ->
                TrackRow(
                    track = t,
                    playlists = playlists,
                    missing = t.id in missing,
                    resumeMs = resume[t.id] ?: 0,
                    selectionMode = selectionMode,
                    selected = t.id in selectedIds,
                    current = t.id == currentId,
                    onLongClick = { toggleSelect(t.id) },
                    actions = TrackActions(
                        toggleThumbnail = { vm.toggleThumbnail(t) },
                        playNext = { vm.playNext(t) },
                        addToQueue = { vm.addToQueue(t) },
                        addToPlaylist = { vm.addToPlaylist(it, t) },
                        deleteFile = { vm.deleteFile(t) },
                        rename = { name -> vm.renameTrack(t, name) { ok -> if (!ok) android.widget.Toast.makeText(ctx, renameFailed, android.widget.Toast.LENGTH_SHORT).show() } },
                    ),
                    extraTrailing = { Icon(if (t.id == playingId) Icons.Default.Stop else Icons.Default.PlayArrow, null) },
                    onDoubleClick = if (selectionMode) null else {{ vm.play(tracks, tracks.indexOf(t), fromStart = true) }},
                    onClick = { if (selectionMode) toggleSelect(t.id) else if (t.id == playingId) vm.stopPlayback() else vm.play(tracks, tracks.indexOf(t)) },
                )
            }
        }
    }
    if (confirmClean) AlertDialog(
        onDismissRequest = { confirmClean = false },
        title = { Text(stringResource(R.string.remove_missing_title)) },
        text = { Text(stringResource(R.string.remove_missing_message, missing.size)) },
        confirmButton = { TextButton({ confirmClean = false; vm.removeMissing() }) { Text(stringResource(R.string.remove_missing)) } },
        dismissButton = { TextButton({ confirmClean = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (pickPlaylist) com.blacktube.app.ui.components.PlaylistPickerDialog(playlists, { pickPlaylist = false }) {
        vm.addTracksToPlaylist(it, selectedTracks); selectedIds = emptySet()
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_files_title, selectedTracks.size)) },
        text = { Text(stringResource(R.string.delete_files_message, selectedTracks.size)) },
        confirmButton = { TextButton({ confirmDelete = false; vm.deleteFiles(selectedTracks); selectedIds = emptySet() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (bulkRename) com.blacktube.app.ui.components.BulkRenameDialog(selectedTracks.size, selectedTracks.firstOrNull()?.title.orEmpty(), { bulkRename = false }) { find, replace, prefix, suffix, numbering ->
        val targets = selectedTracks
        vm.renameTracks(targets, targets.mapIndexed { i, t -> com.blacktube.app.ui.components.applyBulkRename(t.title, i, find, replace, prefix, suffix, numbering) }) { failed ->
            if (failed > 0) android.widget.Toast.makeText(ctx, ctx.getString(R.string.bulk_rename_failed, failed), android.widget.Toast.LENGTH_SHORT).show()
        }
        selectedIds = emptySet()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    count: Int, allSelected: Boolean, hideThumbnail: Boolean,
    onClose: () -> Unit, onSelectAll: () -> Unit, onAddToPlaylist: () -> Unit,
    onRename: () -> Unit, onToggleThumbnail: () -> Unit, onDelete: () -> Unit,
) = CenterAlignedTopAppBar(
    title = { Text(stringResource(R.string.selected_count, count)) },
    navigationIcon = { IconButton(onClose) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) } },
    actions = {
        IconButton(onSelectAll) { Icon(Icons.Default.SelectAll, stringResource(R.string.select_all)) }
        IconButton(onAddToPlaylist) { Icon(Icons.Default.PlaylistAdd, stringResource(R.string.add_to_playlist)) }
        IconButton(onRename) { Icon(Icons.Default.Edit, stringResource(R.string.rename)) }
        IconButton(onToggleThumbnail) { Icon(if (hideThumbnail) Icons.Default.VisibilityOff else Icons.Default.Visibility, stringResource(if (hideThumbnail) R.string.hide_thumbnail else R.string.show_thumbnail)) }
        IconButton(onDelete) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
    },
)

@Composable
private fun DownloadCard(
    d: DownloadItem, expanded: Boolean, onToggleExpanded: () -> Unit,
    onPause: () -> Unit, onResume: () -> Unit, onCancel: () -> Unit, onSkip: (String) -> Unit, onRequeue: (String) -> Unit, onRetry: (() -> Unit)? = null,
) {
    val hasEntries = d.entries.size > 1
    Column {
        ListItem(
            headlineContent = { Text(d.title, maxLines = 1) },
            supportingContent = {
                Column {
                    val status = when {
                        d.paused && !d.state.isFinished -> stringResource(R.string.state_paused)
                        d.state == WorkInfo.State.RUNNING -> "${d.progress}%" + if (d.speedBps > 0) " · ${speedText(d.speedBps)}" + (if (d.etaSec > 0) " · " + stringResource(R.string.eta_fmt, etaText(d.etaSec)) else "") + (if (hasEntries && d.avgSpeedBps > 0) " · " + stringResource(R.string.avg_speed, speedText(d.avgSpeedBps)) else "") else ""
                        d.state == WorkInfo.State.ENQUEUED -> stringResource(R.string.state_waiting)
                        d.state == WorkInfo.State.SUCCEEDED -> stringResource(R.string.state_done)
                        d.state == WorkInfo.State.FAILED -> stringResource(R.string.state_failed, d.error ?: "")
                        d.state == WorkInfo.State.CANCELLED -> stringResource(R.string.state_cancelled)
                        else -> d.state.name
                    }
                    val done = d.entries.count { it.state == EntryState.Done }
                    Text(status + (if (hasEntries) " · $done/${d.entries.size}" else "") + if (d.audioOnly) " · MP3" else " · MP4")
                    if (d.state == WorkInfo.State.RUNNING) LinearProgressIndicator({ d.progress / 100f }, Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasEntries) IconButton(onToggleExpanded) { Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null) }
                    if (onRetry != null) IconButton(onRetry) { Icon(Icons.Default.Refresh, stringResource(R.string.retry)) }
                    if (!d.state.isFinished) {
                        IconButton(if (d.paused) onResume else onPause) {
                            Icon(if (d.paused) Icons.Default.PlayArrow else Icons.Default.Pause, stringResource(if (d.paused) R.string.resume else R.string.pause))
                        }
                        IconButton(onCancel) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
                    }
                }
            },
        )
        if (hasEntries && expanded) d.entries.forEach { e ->
            ListItem(
                modifier = Modifier.padding(start = 24.dp),
                headlineContent = { Text(e.title, maxLines = 1, color = if (e.state == EntryState.Skipped) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface) },
                supportingContent = {
                    Text(
                        stringResource(
                            when (e.state) {
                                EntryState.Pending -> R.string.entry_pending
                                EntryState.Running -> if (d.paused) R.string.state_paused else R.string.entry_running
                                EntryState.Done -> R.string.state_done
                                EntryState.Failed -> R.string.entry_failed
                                EntryState.Skipped -> R.string.entry_skipped
                            }
                        )
                    )
                },
                leadingContent = {
                    Icon(
                        when (e.state) {
                            EntryState.Pending -> Icons.Default.HourglassEmpty
                            EntryState.Running -> Icons.Default.Downloading
                            EntryState.Done -> Icons.Default.CheckCircle
                            EntryState.Failed -> Icons.Default.ErrorOutline
                            EntryState.Skipped -> Icons.Default.RemoveCircleOutline
                        }, null,
                        tint = if (e.state == EntryState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    if (!d.state.isFinished && (e.state == EntryState.Skipped || e.state == EntryState.Failed)) {
                        IconButton({ onRequeue(e.id) }) { Icon(Icons.Default.Refresh, stringResource(R.string.requeue_entry)) }
                    } else if (!d.state.isFinished && (e.state == EntryState.Pending || e.state == EntryState.Running)) {
                        IconButton({ onSkip(e.id) }) {
                            Icon(if (e.state == EntryState.Running) Icons.Default.SkipNext else Icons.Default.Close, stringResource(if (e.state == EntryState.Running) R.string.skip else R.string.remove_from_download))
                        }
                    }
                },
            )
        }
    }
}
