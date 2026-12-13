package com.blacktube.app.ui.components

import com.blacktube.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PowerSettingsNew
import com.blacktube.app.exitApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

@Composable
fun Artwork(url: String?, size: Dp, modifier: Modifier = Modifier, corner: Dp = 8.dp) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(corner)).let { it },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url != null) AsyncImage(url, null, Modifier.size(size), contentScale = ContentScale.Crop)
    }
}

@Composable
fun TextInputDialog(title: String, initial: String = "", confirm: String? = null, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ if (text.isNotBlank()) { onConfirm(text); onDismiss() } }) { Text(confirm ?: stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlaylistEditDialog(
    title: String,
    initialName: String = "",
    initialIcon: String = com.blacktube.app.ui.PlaylistIcons.DEFAULT,
    confirm: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, icon: String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var icon by remember { mutableStateOf(initialIcon) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.playlist_name)) }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.playlist_icon), Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
                androidx.compose.foundation.layout.FlowRow {
                    com.blacktube.app.ui.PlaylistIcons.all.forEach { (key, vector) ->
                        val selected = key == icon
                        androidx.compose.material3.IconButton(
                            { icon = key },
                            colors = androidx.compose.material3.IconButtonDefaults.iconButtonColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        ) { Icon(vector, key) }
                    }
                }
            }
        },
        confirmButton = { TextButton({ if (name.isNotBlank()) { onConfirm(name, icon); onDismiss() } }) { Text(confirm ?: stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        Text(text, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ScreenTopBar(title: String, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    var confirmExit by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.CenterAlignedTopAppBar(
        title = { Text(title) },
        actions = {
            actions()
            androidx.compose.material3.IconButton({ confirmExit = true }) { Icon(Icons.Default.PowerSettingsNew, stringResource(R.string.exit_app)) }
        },
    )
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text(stringResource(R.string.exit_app)) },
        text = { Text(stringResource(R.string.exit_app_message)) },
        confirmButton = { TextButton({ confirmExit = false; (ctx.applicationContext as com.blacktube.app.BlackTubeApp).container.exitApp(ctx.findActivity()) }) { Text(stringResource(R.string.exit_app)) } },
        dismissButton = { TextButton({ confirmExit = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun android.content.Context.findActivity(): android.app.Activity {
    var c = this
    while (c is android.content.ContextWrapper) { if (c is android.app.Activity) return c; c = c.baseContext }
    error("No activity")
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    return if (h > 0) "%d:%02d:%02d".format(h, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun PlaylistPickerDialog(playlists: List<com.blacktube.app.data.PlaylistSummary>, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_to_playlist).removeSuffix("…")) },
        text = {
            if (playlists.isEmpty()) Text(stringResource(R.string.no_playlists_dialog))
            else Column {
                playlists.forEach { p ->
                    Text(p.name, Modifier.fillMaxWidth().clickable { onPick(p.id); onDismiss() }.padding(vertical = 12.dp))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun BulkRenameDialog(count: Int, sample: String, onDismiss: () -> Unit, onConfirm: (find: String, replace: String, prefix: String, suffix: String, numbering: Boolean) -> Unit) {
    var find by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    var suffix by remember { mutableStateOf("") }
    var numbering by remember { mutableStateOf(false) }
    val preview = applyBulkRename(sample, 0, find, replace, prefix, suffix, numbering)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bulk_rename_title, count)) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                OutlinedTextField(find, { find = it }, singleLine = true, label = { Text(stringResource(R.string.bulk_find)) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(replace, { replace = it }, singleLine = true, label = { Text(stringResource(R.string.bulk_replace)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                OutlinedTextField(prefix, { prefix = it }, singleLine = true, label = { Text(stringResource(R.string.bulk_prefix)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                OutlinedTextField(suffix, { suffix = it }, singleLine = true, label = { Text(stringResource(R.string.bulk_suffix)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().clickable { numbering = !numbering }.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Checkbox(numbering, null)
                    Text(stringResource(R.string.bulk_numbering), Modifier.padding(start = 12.dp))
                }
                Text(stringResource(R.string.bulk_preview, preview), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton({ onConfirm(find, replace, prefix, suffix, numbering); onDismiss() }, enabled = preview.isNotBlank()) { Text(stringResource(R.string.rename)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

fun applyBulkRename(title: String, index: Int, find: String, replace: String, prefix: String, suffix: String, numbering: Boolean): String {
    val base = if (find.isEmpty()) title else title.replace(find, replace)
    val num = if (numbering) "${index + 1}. " else ""
    return (num + prefix + base.trim() + suffix).trim()
}
