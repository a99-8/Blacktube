package com.blacktube.app.ui.components

import com.blacktube.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.blacktube.app.data.PlaylistSummary
import com.blacktube.app.data.TrackEntity

class TrackActions(
    val playNext: (() -> Unit)? = null,
    val addToQueue: (() -> Unit)? = null,
    val addToPlaylist: ((Long) -> Unit)? = null,
    val removeFromPlaylist: (() -> Unit)? = null,
    val deleteFile: (() -> Unit)? = null,
    val rename: ((String) -> Unit)? = null,
    val toggleThumbnail: (() -> Unit)? = null,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: TrackEntity,
    actions: TrackActions,
    playlists: List<PlaylistSummary> = emptyList(),
    missing: Boolean = false,
    resumeMs: Long = 0,
    extraTrailing: @Composable () -> Unit = {},
    selectionMode: Boolean = false,
    selected: Boolean = false,
    current: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var pickPlaylist by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }

    ListItem(
        modifier = Modifier.combinedClickable(onLongClick = onLongClick, onDoubleClick = onDoubleClick, onClick = onClick),
        colors = if (selected) androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer) else if (current) androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer) else androidx.compose.material3.ListItemDefaults.colors(),
        leadingContent = {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (selectionMode) androidx.compose.material3.Checkbox(selected, null, Modifier.padding(end = 12.dp))
                Artwork(track.thumbnailUrl.takeUnless { track.hideThumbnail }, 48.dp)
            }
        },
        headlineContent = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            if (missing) Text(stringResource(R.string.file_missing), color = androidx.compose.material3.MaterialTheme.colorScheme.error, maxLines = 1)
            else Text(
                stringResource(R.string.track_subtitle, track.artist, track.format.uppercase(), formatTime(track.durationMs)) +
                    if (resumeMs > 0) " · " + stringResource(R.string.resume_at, formatTime(resumeMs)) else "",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = if (selectionMode) null else {{
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                extraTrailing()
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                DropdownMenu(menu, { menu = false }) {
                    actions.playNext?.let { DropdownMenuItem({ Text(stringResource(R.string.play_next)) }, { menu = false; it() }) }
                    actions.addToQueue?.let { DropdownMenuItem({ Text(stringResource(R.string.add_to_queue)) }, { menu = false; it() }) }
                    actions.addToPlaylist?.let { DropdownMenuItem({ Text(stringResource(R.string.add_to_playlist)) }, { menu = false; pickPlaylist = true }) }
                    actions.removeFromPlaylist?.let { DropdownMenuItem({ Text(stringResource(R.string.remove_from_playlist)) }, { menu = false; it() }) }
                    actions.rename?.let { DropdownMenuItem({ Text(stringResource(R.string.rename_file)) }, { menu = false; renaming = true }) }
                    actions.toggleThumbnail?.let { DropdownMenuItem({ Text(stringResource(if (track.hideThumbnail) R.string.show_thumbnail else R.string.hide_thumbnail)) }, { menu = false; it() }) }
                    actions.deleteFile?.let { DropdownMenuItem({ Text(stringResource(R.string.delete_local_file)) }, { menu = false; confirmDelete = true }) }
                }
            }
        }},
    )

    if (renaming) TextInputDialog(stringResource(R.string.rename_file_title), track.title, stringResource(R.string.rename), { renaming = false }) { actions.rename?.invoke(it) }
    if (pickPlaylist) PlaylistPickerDialog(playlists, { pickPlaylist = false }) { actions.addToPlaylist?.invoke(it) }
    if (confirmDelete) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_file_title)) },
        text = { Text(stringResource(R.string.delete_file_message, track.title)) },
        confirmButton = { androidx.compose.material3.TextButton({ confirmDelete = false; actions.deleteFile?.invoke() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { androidx.compose.material3.TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
