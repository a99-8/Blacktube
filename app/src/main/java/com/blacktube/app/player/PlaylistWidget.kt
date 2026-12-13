package com.blacktube.app.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.blacktube.app.R
import com.blacktube.app.container
import com.blacktube.app.ui.PlaylistIcons
import com.blacktube.app.ui.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 1x1 home-screen shortcut: shows the chosen playlist's icon and plays it from the first track when tapped. */
class PlaylistWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        scope.launch { ids.forEach { manager.updateAppWidget(it, build(context, it)) } }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        prefs(context).edit().apply { ids.forEach { remove(key(it)) } }.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_PLAY) return
        val playlistId = intent.getLongExtra(EXTRA_PLAYLIST, -1)
        if (playlistId < 0) return
        val pending = goAsync()
        scope.launch {
            try {
                val tracks = context.container.repository.playableTracks(playlistId)
                if (tracks.isNotEmpty()) kotlinx.coroutines.withContext(Dispatchers.Main) { context.container.player.playTracks(tracks, 0) }
            } finally {
                kotlinx.coroutines.delay(3000)
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_PLAY = "com.blacktube.app.widget.PLAY_PLAYLIST"
        private const val EXTRA_PLAYLIST = "playlist_id"
        private const val PREFS = "playlist_widgets"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        private fun key(widgetId: Int) = "widget_$widgetId"

        /** Binds [widgetId] to [playlistId] and renders it. */
        suspend fun bind(context: Context, widgetId: Int, playlistId: Long) {
            prefs(context).edit().putLong(key(widgetId), playlistId).apply()
            AppWidgetManager.getInstance(context).updateAppWidget(widgetId, build(context, widgetId))
        }

        /** Re-renders every placed playlist widget (after a playlist was edited or deleted). */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlaylistWidget::class.java))
            scope.launch { ids.forEach { manager.updateAppWidget(it, build(context, it)) } }
        }

        /** App-icon style tile: a filled circle with the playlist icon centred inside. */
        private fun tile(icon: androidx.compose.ui.graphics.vector.ImageVector, bg: Int, fg: Int): Bitmap {
            val size = 192
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
            val glyph = icon.toBitmap(112, fg)
            canvas.drawBitmap(glyph, (size - 112) / 2f, (size - 112) / 2f, null)
            return bitmap
        }

        private suspend fun build(context: Context, widgetId: Int): RemoteViews {
            val playlistId = prefs(context).getLong(key(widgetId), -1)
            val playlist = if (playlistId >= 0) context.container.repository.getPlaylist(playlistId) else null
            val bg = ContextCompat.getColor(context, R.color.widget_bg) or (0xFF shl 24)
            val fg = ContextCompat.getColor(context, R.color.widget_text)
            val tile = tile(PlaylistIcons.get(playlist?.icon), bg, fg)
            return RemoteViews(context.packageName, R.layout.widget_playlist).apply {
                setImageViewBitmap(R.id.widget_playlist_icon, tile)
                setTextViewText(R.id.widget_playlist_name, playlist?.name ?: context.getString(R.string.app_name))
                setContentDescription(R.id.widget_playlist_icon, playlist?.name ?: context.getString(R.string.app_name))
                if (playlist != null) {
                    val intent = Intent(context, PlaylistWidget::class.java).setAction(ACTION_PLAY).putExtra(EXTRA_PLAYLIST, playlist.id)
                    setOnClickPendingIntent(
                        R.id.widget_playlist_root,
                        PendingIntent.getBroadcast(context, widgetId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                    )
                }
            }
        }
    }
}
