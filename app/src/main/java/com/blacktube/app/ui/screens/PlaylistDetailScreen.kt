package com.blacktube.app.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.KeyboardArrowDown
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.blacktube.app.R
import com.blacktube.app.download.moveItem
import com.blacktube.app.ui.PlaylistViewModel
import com.blacktube.app.ui.components.EmptyState
import com.blacktube.app.ui.components.TextInputDialog
import com.blacktube.app.ui.components.TrackActions
import com.blacktube.app.ui.components.TrackRow
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private enum class PlaylistSort(val label: Int) {
    Manual(R.string.sort_manual), Date(R.string.sort_date), Title(R.string.sort_title), Artist(R.string.sort_artist), Duration(R.string.sort_duration), Size(R.string.sort_size)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(vm: PlaylistViewModel, onBack: () -> Unit) {
    val playlist by vm.playlist.collectAsState()
    val entries by vm.entries.collectAsState()
    val missing by vm.missing.collectAsState()
    val resume by vm.resumePositions.collectAsState()
    val player by vm.playerState.collectAsState()
    val currentId = player.current?.mediaId?.toLongOrNull()
    val playingId = player.current?.mediaId?.toLongOrNull()?.takeIf { player.isPlaying }
    val playlistPlaying = playingId != null && entries.any { it.track.id == playingId }
    val sizes by vm.sizes.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var local by remember(entries) { mutableStateOf(entries) }
    var sort by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(PlaylistSort.Manual) }
    var sortReversed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val canReorder = sort == PlaylistSort.Manual && !sortReversed
    val shown = remember(local, sort, sortReversed, sizes) {
        when (sort) {
            PlaylistSort.Manual -> local
            PlaylistSort.Date -> local.sortedByDescending { it.track.addedAt }
            PlaylistSort.Title -> local.sortedBy { it.track.title.lowercase() }
            PlaylistSort.Artist -> local.sortedBy { it.track.artist.lowercase() }
            PlaylistSort.Duration -> local.sortedByDescending { it.track.durationMs }
            PlaylistSort.Size -> local.sortedByDescending { sizes[it.track.id] ?: 0L }
        }.let { if (sortReversed) it.reversed() else it }
    }
    val shownTracks = shown.map { it.track }
    val totalMs = entries.sumOf { it.track.durationMs }
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        local = moveItem(local, from.index, to.index)
    }
    LaunchedEffect(Unit) { vm.refreshMissing() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val renameFailed = stringResource(R.string.rename_failed)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(playlist?.name.orEmpty(), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.tracks_count, entries.size) + if (totalMs > 0) " · " + stringResource(R.string.total_duration, com.blacktube.app.ui.components.formatTime(totalMs)) else "",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton({ sortMenu = true }) { Icon(Icons.Default.Sort, stringResource(R.string.sort)) }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        PlaylistSort.entries.forEach { o ->
                            DropdownMenuItem({ Text(stringResource(o.label) + if (o == sort && sortReversed) " ↑" else if (o == sort && o != PlaylistSort.Manual) " ↓" else "", color = if (o == sort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }, { if (o == sort) sortReversed = !sortReversed else { sort = o; sortReversed = false }; sortMenu = false })
                        }
                    }
                    IconButton({ renaming = true }) { Icon(Icons.Default.Edit, stringResource(R.string.rename)) }
                    IconButton({ vm.addAllToQueue(shownTracks) }, enabled = entries.isNotEmpty()) { Icon(Icons.Default.PlaylistAdd, stringResource(R.string.add_all_to_queue)) }
                    IconButton({ vm.playShuffled(shownTracks) }, enabled = entries.isNotEmpty()) { Icon(Icons.Default.Shuffle, stringResource(R.string.shuffle)) }
                    IconButton({ if (playlistPlaying) vm.stopPlayback() else vm.play(shownTracks) }, enabled = entries.isNotEmpty()) { Icon(if (playlistPlaying) Icons.Default.Stop else Icons.Default.PlayArrow, stringResource(R.string.play_all)) }
                },
            )
        },
        floatingActionButton = {
            val idx = shown.indexOfFirst { it.track.id == currentId }
            if (idx >= 0) androidx.compose.material3.SmallFloatingActionButton({ scope.launch { listState.animateScrollToItem(idx) } }) {
                Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.now_playing_locate))
            }
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState) {
            if (shown.isEmpty()) item { EmptyState(Icons.Default.QueueMusic, stringResource(R.string.playlist_empty)) }
            itemsIndexed(shown, key = { _, e -> e.entry.id }) { index, e ->
                ReorderableItem(reorderState, key = e.entry.id) { dragging ->
                    Surface(tonalElevation = if (dragging) 8.dp else 0.dp, shadowElevation = if (dragging) 8.dp else 0.dp, color = MaterialTheme.colorScheme.surface) {
                        TrackRow(
                            track = e.track,
                            missing = e.track.id in missing,
                            current = e.track.id == currentId,
                            resumeMs = resume[e.track.id] ?: 0,
                            actions = TrackActions(
                                playNext = { vm.playNext(e.track) },
                                addToQueue = { vm.addToQueue(e.track) },
                                removeFromPlaylist = { vm.remove(e) },
                                deleteFile = { vm.deleteFile(e.track) },
                                toggleThumbnail = { vm.toggleThumbnail(e.track) },
                                rename = { name -> vm.renameTrack(e.track, name) { ok -> if (!ok) android.widget.Toast.makeText(ctx, renameFailed, android.widget.Toast.LENGTH_SHORT).show() } },
                            ),
                            extraTrailing = {
                                Icon(if (e.track.id == playingId) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                                if (canReorder) IconButton(
                                    onClick = {},
                                    modifier = Modifier.draggableHandle(onDragStopped = { vm.setOrder(local.map { it.entry.id }) }),
                                ) { Icon(Icons.Default.DragHandle, stringResource(R.string.reorder)) }
                            },
                            onDoubleClick = { vm.play(shownTracks, index, fromStart = true) },
                            onClick = { if (e.track.id == playingId) vm.stopPlayback() else vm.play(shownTracks, index) },
                        )
                    }
                }
            }
        }
    }
    if (renaming) com.blacktube.app.ui.components.PlaylistEditDialog(stringResource(R.string.rename_playlist), playlist?.name.orEmpty(), playlist?.icon ?: com.blacktube.app.ui.PlaylistIcons.DEFAULT, stringResource(R.string.rename), { renaming = false }, vm::update)
}
