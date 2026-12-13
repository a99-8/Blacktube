package com.blacktube.app.ui.components

import com.blacktube.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.blacktube.app.player.PlayerController
import com.blacktube.app.player.PlayerState

/** Thin progress bar that can be tapped or dragged to seek. */
@Composable
private fun MiniSeekBar(progress: Float, enabled: Boolean, onSeek: (Float) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    fun fraction(x: Float, width: Int) = (x / width).coerceIn(0f, 1f).let { if (rtl) 1f - it else it }
    Box(
        Modifier.fillMaxWidth().height(20.dp)
            .pointerInput(enabled) { if (enabled) detectTapGestures { onSeek(fraction(it.x, size.width)) } }
            .pointerInput(enabled) {
                if (enabled) detectHorizontalDragGestures(
                    onDragStart = { dragging = fraction(it.x, size.width) },
                    onDragEnd = { dragging?.let(onSeek); dragging = null },
                    onDragCancel = { dragging = null },
                ) { change, _ -> change.consume(); dragging = fraction(change.position.x, size.width) }
            },
        contentAlignment = Alignment.Center,
    ) {
        LinearProgressIndicator(progress = { (dragging ?: progress).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun MiniPlayer(state: PlayerState, controller: PlayerController, onExpand: () -> Unit) {
    val current = state.current ?: return
    Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth().clickable(onClick = onExpand)) {
        Column {
            MiniSeekBar(
                progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f,
                enabled = state.durationMs > 0,
            ) { controller.seekTo((it * state.durationMs).toLong()) }
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(current.artworkUrl, 44.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(current.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                IconButton({ controller.seekTo(0) }) { Icon(Icons.Default.Replay, stringResource(R.string.restart_track)) }
                IconButton(controller::previous, enabled = true) { Icon(Icons.Default.SkipPrevious, stringResource(R.string.previous)) }
                IconButton(controller::togglePlay) { Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(R.string.play_pause)) }
                IconButton(controller::next, enabled = state.hasNext) { Icon(Icons.Default.SkipNext, stringResource(R.string.next)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayer(state: PlayerState, controller: PlayerController, onCollapse: () -> Unit) {
    var showQueue by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val current = state.current
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onCollapse) { Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.collapse)) }
                Text(stringResource(R.string.now_playing), style = MaterialTheme.typography.titleMedium)
                IconButton({ showQueue = true }) { Icon(Icons.Default.QueueMusic, stringResource(R.string.queue)) }
            }
            Artwork(current?.artworkUrl, 300.dp, Modifier.padding(vertical = 24.dp), corner = 16.dp)
            Text(current?.title ?: stringResource(R.string.nothing_playing), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(current?.artist.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            val duration = state.durationMs.coerceAtLeast(1)
            val shown = dragging ?: (state.positionMs.toFloat() / duration)
            Slider(
                value = shown.coerceIn(0f, 1f),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { controller.seekTo((it * duration).toLong()) }; dragging = null },
                modifier = Modifier.padding(top = 16.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(((dragging ?: (state.positionMs.toFloat() / duration)) * duration).toLong()), style = MaterialTheme.typography.labelMedium)
                Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium)
            }

            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(controller::toggleShuffle) {
                    Icon(Icons.Default.Shuffle, stringResource(R.string.shuffle), tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(controller::previous) { Icon(Icons.Default.SkipPrevious, stringResource(R.string.previous), Modifier.size(36.dp)) }
                FilledIconButton(controller::togglePlay, Modifier.size(72.dp)) {
                    Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(R.string.play_pause), Modifier.size(40.dp))
                }
                IconButton(controller::next, enabled = state.hasNext) { Icon(Icons.Default.SkipNext, stringResource(R.string.next), Modifier.size(36.dp)) }
                IconButton(controller::cycleRepeat) {
                    val active = state.repeatMode != Player.REPEAT_MODE_OFF
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        stringResource(R.string.repeat),
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                when (state.repeatMode) { Player.REPEAT_MODE_ONE -> stringResource(R.string.repeat_one); Player.REPEAT_MODE_ALL -> stringResource(R.string.repeat_all); else -> stringResource(R.string.repeat_off) } +
                    if (state.shuffle) stringResource(R.string.shuffle_on_suffix) else "",
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                var speedMenu by remember { mutableStateOf(false) }
                var sleepMenu by remember { mutableStateOf(false) }
                androidx.compose.foundation.layout.Box {
                    androidx.compose.material3.TextButton({ speedMenu = true }) {
                        Icon(Icons.Default.Speed, null, Modifier.size(18.dp)); Text("  ${state.speed}x")
                    }
                    androidx.compose.material3.DropdownMenu(speedMenu, { speedMenu = false }) {
                        listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                            androidx.compose.material3.DropdownMenuItem({ Text("${s}x", color = if (s == state.speed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }, { controller.setSpeed(s); speedMenu = false })
                        }
                    }
                }
                androidx.compose.foundation.layout.Box {
                    androidx.compose.material3.TextButton({ sleepMenu = true }) {
                        Icon(Icons.Default.Bedtime, null, Modifier.size(18.dp))
                        val left = if (state.sleepEndsAt > 0) ((state.sleepEndsAt - System.currentTimeMillis()) / 60_000 + 1).toInt() else 0
                        Text("  " + if (left > 0) stringResource(R.string.sleep_stops_at, left) else stringResource(R.string.sleep_timer))
                    }
                    androidx.compose.material3.DropdownMenu(sleepMenu, { sleepMenu = false }) {
                        androidx.compose.material3.DropdownMenuItem({ Text(stringResource(R.string.sleep_off)) }, { controller.setSleepTimer(0); sleepMenu = false })
                        listOf(15, 30, 45, 60, 90).forEach { m ->
                            androidx.compose.material3.DropdownMenuItem({ Text(stringResource(R.string.sleep_minutes, m)) }, { controller.setSleepTimer(m); sleepMenu = false })
                        }
                    }
                }
            }
        }
    }
    if (showQueue) ModalBottomSheet({ showQueue = false }) {
        Text(stringResource(R.string.queue_count, state.queue.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
        LazyColumn {
            itemsIndexed(state.queue, key = { i, q -> "$i-${q.mediaId}" }) { i, q ->
                ListItem(
                    modifier = Modifier.clickable { controller.skipTo(i) },
                    leadingContent = { Artwork(q.artworkUrl, 40.dp) },
                    headlineContent = {
                        Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (i == state.currentIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    },
                    supportingContent = { Text(q.artist, maxLines = 1) },
                    trailingContent = { IconButton({ controller.removeFromQueue(i) }) { Icon(Icons.Default.Close, stringResource(R.string.remove)) } },
                )
            }
        }
    }
}
