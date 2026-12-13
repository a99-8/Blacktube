package com.blacktube.app.player

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import com.blacktube.app.R
import com.blacktube.app.container
import com.blacktube.app.ui.PlaylistIcons
import com.blacktube.app.ui.components.EmptyState
import com.blacktube.app.ui.components.ScreenTopBar
import com.blacktube.app.ui.theme.BlackTubeTheme
import kotlinx.coroutines.launch

/** Shown when a 1x1 playlist widget is placed: lets the user pick which playlist it plays. */
class PlaylistWidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        setContent {
            val settings = applicationContext.container.settings
            val mode by settings.themeMode.collectAsState("system")
            val dynamic by settings.dynamicColor.collectAsState(true)
            val playlists by applicationContext.container.repository.allPlaylists.collectAsState(emptyList())
            BlackTubeTheme(mode, dynamic) {
                Scaffold(topBar = { ScreenTopBar(stringResource(R.string.widget_choose_playlist)) }) { pad ->
                    LazyColumn(Modifier.fillMaxSize().padding(pad)) {
                        if (playlists.isEmpty()) item { EmptyState(PlaylistIcons.get(null), stringResource(R.string.playlists_empty)) }
                        items(playlists, key = { it.id }) { p ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    lifecycleScope.launch {
                                        PlaylistWidget.bind(applicationContext, widgetId, p.id)
                                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                                        finish()
                                    }
                                },
                                leadingContent = { Icon(PlaylistIcons.get(p.icon), null) },
                                headlineContent = { Text(p.name) },
                                supportingContent = { Text(stringResource(R.string.tracks_count, p.trackCount)) },
                            )
                        }
                    }
                }
            }
        }
    }
}
