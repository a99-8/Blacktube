package com.blacktube.app

import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.blacktube.app.ui.LibraryViewModel
import com.blacktube.app.ui.PlayerViewModel
import com.blacktube.app.ui.SettingsViewModel
import com.blacktube.app.ui.components.FullPlayer
import com.blacktube.app.ui.components.MiniPlayer
import com.blacktube.app.ui.factory
import com.blacktube.app.ui.playlistFactory
import com.blacktube.app.ui.PlaylistViewModel
import com.blacktube.app.ui.screens.BrowserHolder
import com.blacktube.app.ui.screens.BrowserScreen
import com.blacktube.app.ui.screens.LibraryScreen
import com.blacktube.app.ui.screens.PlaylistDetailScreen
import com.blacktube.app.ui.screens.PlaylistsScreen
import com.blacktube.app.ui.screens.DownloadSettingsScreen
import com.blacktube.app.ui.screens.GeneralSettingsScreen
import com.blacktube.app.ui.screens.SettingsScreen
import com.blacktube.app.ui.screens.SoundCloudSettingsScreen
import com.blacktube.app.ui.screens.SoundCloudWebScreen
import com.blacktube.app.ui.screens.LinkDownloadScreen
import com.blacktube.app.ui.screens.YouTubeSettingsScreen
import com.blacktube.app.ui.theme.BlackTubeTheme

private enum class Tab(val route: String, @androidx.annotation.StringRes val label: Int, val icon: ImageVector) {
    Browse("browse", R.string.tab_browse, Icons.Default.Home),
    Link("link", R.string.tab_link, Icons.Default.Link),
    Library("library", R.string.tab_library, Icons.Default.LibraryMusic),
    Playlists("playlists", R.string.tab_playlists, Icons.Default.QueueMusic),
    Settings("settings", R.string.tab_settings, Icons.Default.Settings),
}

class MainActivity : androidx.appcompat.app.AppCompatActivity() {
    private val sharedUrl = mutableStateOf<String?>(null)
    private val inPip = mutableStateOf(false)
    private var pipEligible: () -> Boolean = { false }
    private var pipShorts: () -> Boolean = { false }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= 26 && pipEligible()) {
            runCatching { enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(if (pipShorts()) android.util.Rational(9, 16) else android.util.Rational(16, 9)).build()) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
    }

    private fun handleIntent(intent: android.content.Intent?) {
        val text = when (intent?.action) {
            android.content.Intent.ACTION_SEND -> intent.getStringExtra(android.content.Intent.EXTRA_TEXT)
            android.content.Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        Regex("https?://(www\\.|m\\.)?(youtube\\.com|youtu\\.be|(on\\.)?soundcloud\\.com)/\\S+").find(text)?.value?.let { sharedUrl.value = it }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            val settings = applicationContext.container.settings
            val mode by settings.themeMode.collectAsState("system")
            val dynamic by settings.dynamicColor.collectAsState(true)
            BlackTubeTheme(mode, dynamic) { BlackTubeRoot(sharedUrl, inPip.value) { e, sh -> pipEligible = e; pipShorts = sh } }
        }
    }
}

@androidx.compose.runtime.Composable
private fun BlackTubeRoot(sharedUrl: androidx.compose.runtime.MutableState<String?>, pip: Boolean, registerPip: (() -> Boolean, () -> Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val container = ctx.container
    val factory = remember { factory(container) }
    val libraryVm: LibraryViewModel = viewModel(factory = factory)
    val settingsVm: SettingsViewModel = viewModel(factory = factory)
    val playerVm: PlayerViewModel = viewModel(factory = factory)
    val browser = remember { BrowserHolder(ctx) }
    var linkUrl by remember { mutableStateOf<String?>(null) }
    val playerState by playerVm.state.collectAsState()
    var fullPlayer by remember { mutableStateOf(false) }
    var floatingHidden by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    val remaining by container.downloads.remaining.collectAsState(0)
    val sessionDone by container.downloads.sessionCompleted.collectAsState()

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        container.player.connect()
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        val prefs = ctx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)
        if (!Battery.isUnrestricted(ctx) && !prefs.getBoolean("battery_asked", false)) {
            prefs.edit().putBoolean("battery_asked", true).apply()
            Battery.request(ctx)
        }
    }

    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route

    val playHeights by remember { kotlinx.coroutines.flow.combine(listOf(false, true).flatMap { s -> listOf(false, true).map { m -> container.settings.playHeightFlow(s, m) } }) { it } }.collectAsState(intArrayOf(0, 0, 0, 0).toTypedArray())
    LaunchedEffect(playHeights) { browser.setPlaybackHeights(playHeights.toIntArray()) }
    val browserUrl by browser.url.collectAsState()
    val inShorts = route == Tab.Browse.route && browserUrl.contains("/shorts/")
    val shortsAutoplay by settingsVm.shortsAutoplay.collectAsState()
    LaunchedEffect(shortsAutoplay) { browser.setShortsAutoplay(shortsAutoplay) }
    LaunchedEffect(pip) { browser.setPip(pip) }
    registerPip({ route == Tab.Browse.route && com.blacktube.app.ui.screens.isVideoUrl(browser.url.value) }, { browser.url.value.contains("/shorts/") })

    BackHandler(fullPlayer) { fullPlayer = false }

    val shared = sharedUrl.value
    LaunchedEffect(shared) {
        if (shared != null) {
            val tab = if (shared.contains("soundcloud.com")) { linkUrl = shared; Tab.Link } else { browser.load(shared); Tab.Browse }
            nav.navigate(tab.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
            sharedUrl.value = null
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { browser.destroy() } }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) { browser.onAppStopped() }
            else if (e == androidx.lifecycle.Lifecycle.Event.ON_START) { browser.onAppStarted() }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val ytCustomView by browser.customView.collectAsState()
    val customView = ytCustomView
    val activity = ctx as android.app.Activity
    LaunchedEffect(customView != null) {
        val controller = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (customView != null) {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            if (Build.VERSION.SDK_INT >= 28) activity.window.attributes = activity.window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            val shorts = browser.webView.url.orEmpty().contains("/shorts/")
            activity.requestedOrientation = if (shorts) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(activity.window, true)
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                if (!inShorts && !pip) Column {
                    if (!(floatingHidden && route == Tab.Browse.route)) MiniPlayer(playerState, playerVm.controller) { fullPlayer = true }
                    NavigationBar {
                        Tab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = route?.startsWith(tab.route) == true,
                                onClick = {
                                    nav.navigate(tab.route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    val count = if (remaining > 0) remaining else sessionDone
                                    if (tab == Tab.Library && count > 0) BadgedBox(badge = {
                                        Badge(containerColor = if (remaining > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary) { Text(if (count > 99) "99+" else "$count") }
                                    }) { Icon(tab.icon, androidx.compose.ui.res.stringResource(tab.label)) }
                                    else Icon(tab.icon, androidx.compose.ui.res.stringResource(tab.label))
                                },
                                label = { Text(androidx.compose.ui.res.stringResource(tab.label)) },
                            )
                        }
                    }
                }
            },
        ) { pad ->
            NavHost(
                nav, startDestination = Tab.Browse.route, modifier = Modifier.padding(pad),
                enterTransition = { androidx.compose.animation.fadeIn() },
                exitTransition = { androidx.compose.animation.fadeOut() },
            ) {
                composable(Tab.Browse.route) {
                    BrowserScreen(browser, floatingHidden, { floatingHidden = !floatingHidden }) { r -> playerVm.download(r.url, r.audioOnly, r.name, r.playlist, r.ids, r.playlistTitle, r.titles, r.saveAsPlaylist, r.limit) }
                }
                composable(Tab.Library.route) { LibraryScreen(libraryVm) }
                composable(Tab.Playlists.route) { PlaylistsScreen(libraryVm) { nav.navigate("playlist/$it") } }
                composable(Tab.Link.route) {
                    LinkDownloadScreen(linkUrl, { linkUrl = null }, { nav.navigate("soundcloud") }) { r -> playerVm.download(r.url, r.audioOnly, r.name, r.playlist, r.ids, r.playlistTitle, r.titles, r.saveAsPlaylist, r.limit) }
                }
                composable(Tab.Settings.route) { SettingsScreen { nav.navigate("settings/$it") } }
                composable("settings/general") { GeneralSettingsScreen(settingsVm) { nav.popBackStack() } }
                composable("settings/youtube") { YouTubeSettingsScreen(settingsVm) { nav.popBackStack() } }
                composable("settings/downloads") { DownloadSettingsScreen(settingsVm) { nav.popBackStack() } }
                composable("settings/soundcloud") { SoundCloudSettingsScreen(settingsVm) { nav.popBackStack() } }
                composable("soundcloud") { SoundCloudWebScreen({ nav.popBackStack() }) { r -> playerVm.download(r.url, r.audioOnly, r.name, r.playlist, r.ids, r.playlistTitle, r.titles, r.saveAsPlaylist, r.limit) } }
                composable("playlist/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    val id = entry.arguments!!.getLong("id")
                    val vm: PlaylistViewModel = viewModel(key = "playlist-$id", factory = playlistFactory(container, id))
                    PlaylistDetailScreen(vm) { nav.popBackStack() }
                }
            }
        }
        AnimatedVisibility(fullPlayer, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            FullPlayer(playerState, playerVm.controller) { fullPlayer = false }
        }
        customView?.let { v ->
            BackHandler { browser.exitFullscreen() }
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { (v.parent as? android.view.ViewGroup)?.removeView(v); v },
                modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black),
            )
        }
    }
}
