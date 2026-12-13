package com.blacktube.app

import android.app.Application
import androidx.room.Room
import com.blacktube.app.data.AppDatabase
import com.blacktube.app.data.MediaRepository
import com.blacktube.app.data.SettingsRepository
import com.blacktube.app.download.DownloadScheduler
import com.blacktube.app.download.YtDlpEngine
import com.blacktube.app.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppContainer(val app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db = Room.databaseBuilder(app, AppDatabase::class.java, "blacktube.db").addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5).build()
    val settings = SettingsRepository(app)
    val repository = MediaRepository(app, db)
    val downloads = DownloadScheduler(app, settings)
    val player = PlayerController(app) { repository.resumePosition(it) }
    val ytDlp = YtDlpEngine(app)
    val storage = com.blacktube.app.download.DownloadStorage(app, settings)
    val scSync = com.blacktube.app.download.SoundCloudSync(settings, repository, ytDlp, downloads)
}

class BlackTubeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.appScope.launch { runCatching { container.ytDlp.warmUp() } }
        container.appScope.launch {
            if (container.settings.autoUpdateYtDlp.first()) com.blacktube.app.download.YtDlpUpdateWorker.schedule(this@BlackTubeApp)
            withContext(Dispatchers.IO) { cleanStaleDownloadCache() }
        }
        container.appScope.launch {
            runCatching {
                if (container.settings.soundCloudAutoSync.first() && container.settings.soundCloudUser.first().isNotBlank()) container.scSync.sync()
            }
        }
        container.appScope.launch {
            val blocker = com.blacktube.app.ui.screens.AdBlocker
            blocker.load(this@BlackTubeApp)
            if (blocker.isStale(this@BlackTubeApp)) {
                val url = container.settings.adblockRulesUrl.first()
                runCatching { blocker.update(this@BlackTubeApp, url) }.onFailure { android.util.Log.w("AdBlocker", "Rules update failed", it) }
            }
        }
    }
}

/** Stops every download and the background player, then closes the app and its process. */
fun AppContainer.exitApp(activity: android.app.Activity) {
    appScope.launch {
        runCatching { withContext(Dispatchers.IO) { downloads.cancelAll() } }
        runCatching { withContext(Dispatchers.Main) { player.shutdown() } }
        runCatching { app.getSystemService(android.app.NotificationManager::class.java)?.cancelAll() }
        withContext(Dispatchers.Main) { activity.finishAndRemoveTask() }
        kotlinx.coroutines.delay(600)
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}

/** Partial downloads are kept so they can resume; drop the ones nobody came back to. */
private fun BlackTubeApp.cleanStaleDownloadCache(maxAgeMs: Long = 3 * 86_400_000L) {
    java.io.File(cacheDir, "dl").listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > maxAgeMs }?.forEach { it.deleteRecursively() }
}

val android.content.Context.container: AppContainer
    get() = (applicationContext as BlackTubeApp).container
