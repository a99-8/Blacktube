package com.blacktube.app.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.blacktube.app.container
import kotlinx.coroutines.guava.await
import java.util.concurrent.TimeUnit

/** Refreshes the bundled yt-dlp binary in the background (weekly, on an unmetered connection). */
class YtDlpUpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val busy = WorkManager.getInstance(applicationContext).getWorkInfosByTag(DownloadScheduler.TAG).await().any { it.state == WorkInfo.State.RUNNING }
        if (busy) return Result.retry()
        return runCatching { applicationContext.container.ytDlp.updateBinary() }
            .fold({ Result.success() }, { android.util.Log.w("YtDlpUpdateWorker", "Update failed", it); if (runAttemptCount < 3) Result.retry() else Result.failure() })
    }

    companion object {
        private const val NAME = "ytdlp_auto_update"

        fun cancel(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(NAME) }

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<YtDlpUpdateWorker>(7, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
