package com.blacktube.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.blacktube.app.R
import com.blacktube.app.data.PlaylistSummary
import com.blacktube.app.download.moveItem
import com.blacktube.app.ui.LibraryViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PlaylistsScreen(vm: LibraryViewModel, onOpen: (Long) -> Unit) {
    val playlists by vm.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<PlaylistSummary?>(null) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var local by remember(playlists) { mutableStateOf(playlists) }
    val selectionMode = selectedIds.isNotEmpty()
    BackHandler(selectionMode) { selectedIds = emptySet() }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to -> local = moveItem(local, from.index, to.index) }
    val toggleSelect = { id: Long -> selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id }

    androidx.compose.material3.Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = {
            if (selectionMode) CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.selected_count, selectedIds.size)) },
                navigationIcon = { IconButton({ selectedIds = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) } },
                actions = {
                    IconButton({ selectedIds = if (selectedIds.size == playlists.size) emptySet() else playlists.map { it.id }.toSet() }) { Icon(Icons.Default.SelectAll, stringResource(R.string.select_all)) }
                    IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
                },
            ) else com.blacktube.app.ui.components.ScreenTopBar(stringResource(R.string.tab_playlists))
        },
    ) { pad ->
    Box(Modifier.fillMaxSize().padding(pad)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            if (local.isEmpty()) item { com.blacktube.app.ui.components.EmptyState(Icons.Default.QueueMusic, stringResource(R.string.playlists_empty)) }
            itemsIndexed(local, key = { _, p -> p.id }) { _, p ->
                ReorderableItem(reorderState, key = p.id) { dragging ->
                    Surface(tonalElevation = if (dragging) 8.dp else 0.dp, shadowElevation = if (dragging) 8.dp else 0.dp, color = MaterialTheme.colorScheme.surface) {
                        ListItem(
                            modifier = Modifier.combinedClickable(onLongClick = { toggleSelect(p.id) }, onClick = { if (selectionMode) toggleSelect(p.id) else onOpen(p.id) }),
                            colors = if (p.id in selectedIds) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ListItemDefaults.colors(),
                            leadingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (selectionMode) Checkbox(p.id in selectedIds, null, Modifier.padding(end = 12.dp))
                                    Icon(com.blacktube.app.ui.PlaylistIcons.get(p.icon), null)
                                }
                            },
                            headlineContent = { Text(p.name) },
                            supportingContent = { Text(stringResource(R.string.tracks_count, p.trackCount) + if (p.totalDurationMs > 0) " · " + com.blacktube.app.ui.components.formatTime(p.totalDurationMs) else "") },
                            trailingContent = if (selectionMode) null else {{
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton({ renaming = p }) { Icon(Icons.Default.Edit, stringResource(R.string.rename)) }
                                    IconButton({}, modifier = Modifier.draggableHandle(onDragStopped = { vm.setPlaylistOrder(local.map { it.id }) })) { Icon(Icons.Default.DragHandle, stringResource(R.string.reorder)) }
                                }
                            }},
                        )
                    }
                }
            }
        }
        if (!selectionMode) FloatingActionButton({ creating = true }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Icon(Icons.Default.Add, stringResource(R.string.new_playlist)) }
    }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_playlists_title, selectedIds.size)) },
        text = { Text(stringResource(R.string.delete_playlists_message, selectedIds.size)) },
        confirmButton = { TextButton({ confirmDelete = false; vm.deletePlaylists(selectedIds); selectedIds = emptySet() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (creating) com.blacktube.app.ui.components.PlaylistEditDialog(stringResource(R.string.new_playlist), confirm = stringResource(R.string.create), onDismiss = { creating = false }, onConfirm = vm::createPlaylist)
    renaming?.let { p -> com.blacktube.app.ui.components.PlaylistEditDialog(stringResource(R.string.rename_playlist), p.name, p.icon, stringResource(R.string.rename), { renaming = null }) { n, i -> vm.updatePlaylist(p.id, n, i) } }
}
