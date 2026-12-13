package com.blacktube.app.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import android.os.Looper
import android.widget.RemoteViews
import com.blacktube.app.MainActivity
import com.blacktube.app.R
import com.blacktube.app.container

/** Home-screen widget with title/artist and previous / play-pause / next controls. */
class PlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, build(context)) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val player = context.container.player
        val handled = when (intent.action) {
            ACTION_PLAY_PAUSE -> { player.togglePlay(); true }
            ACTION_NEXT -> { player.next(); true }
            ACTION_PREVIOUS -> { player.previous(); true }
            else -> false
        }
        if (handled) {
            val pending = goAsync()
            Handler(Looper.getMainLooper()).postDelayed({ pending.finish() }, 3000)
        }
    }

    companion object {
        private const val ACTION_PLAY_PAUSE = "com.blacktube.app.widget.PLAY_PAUSE"
        private const val ACTION_NEXT = "com.blacktube.app.widget.NEXT"
        private const val ACTION_PREVIOUS = "com.blacktube.app.widget.PREVIOUS"
        private const val PREFS = "widget"

        /** Called from [PlaybackService] whenever the playing item or play state changes. */
        fun publish(context: Context, title: String?, artist: String?, playing: Boolean, artworkUrl: String? = null) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("title", title).putString("artist", artist).putBoolean("playing", playing).apply()
            if (artworkUrl == null) { art = null; artUrl = null }
            refresh(context)
            if (artworkUrl != null && artworkUrl != artUrl) {
                artUrl = artworkUrl
                scope.launch {
                    val result = ImageLoader(context).execute(ImageRequest.Builder(context).data(artworkUrl).size(160).allowHardware(false).build())
                    art = (result as? SuccessResult)?.drawable?.toBitmap()
                    refresh(context)
                }
            }
        }

        private var art: Bitmap? = null
        private var artUrl: String? = null
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        private fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java)).forEach { manager.updateAppWidget(it, build(context)) }
        }

        private fun build(context: Context): RemoteViews {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val playing = prefs.getBoolean("playing", false)
            return RemoteViews(context.packageName, R.layout.widget_player).apply {
                setTextViewText(R.id.widget_title, prefs.getString("title", null) ?: context.getString(R.string.widget_idle))
                setTextViewText(R.id.widget_artist, prefs.getString("artist", "").orEmpty())
                art?.let { setImageViewBitmap(R.id.widget_art, it) } ?: setImageViewResource(R.id.widget_art, R.mipmap.ic_launcher)
                setImageViewResource(R.id.widget_play, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
                setOnClickPendingIntent(R.id.widget_play, action(context, ACTION_PLAY_PAUSE))
                setOnClickPendingIntent(R.id.widget_next, action(context, ACTION_NEXT))
                setOnClickPendingIntent(R.id.widget_prev, action(context, ACTION_PREVIOUS))
                setOnClickPendingIntent(
                    R.id.widget_root,
                    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                )
            }
        }

        private fun action(context: Context, action: String) = PendingIntent.getBroadcast(
            context, action.hashCode(),
            Intent(context, PlayerWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
