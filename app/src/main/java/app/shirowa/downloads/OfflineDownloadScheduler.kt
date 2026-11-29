package app.shirowa.downloads

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

object OfflineDownloadScheduler {
    private fun uniqueName(downloadId: String) = "shirowa-download-$downloadId"

    fun enqueue(context: Context, downloadId: String) = enqueueWithPolicy(context, downloadId, ExistingWorkPolicy.KEEP)

    /** Replaces a cancelled/stale unique request when the user explicitly resumes a task. */
    fun resume(context: Context, downloadId: String) = enqueueWithPolicy(context, downloadId, ExistingWorkPolicy.REPLACE)

    private fun enqueueWithPolicy(context: Context, downloadId: String, policy: ExistingWorkPolicy) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<ChapterDownloadWorker>()
            .setInputData(workDataOf(ChapterDownloadWorker.KEY_DOWNLOAD_ID to downloadId))
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(uniqueName(downloadId), policy, request)
    }

    fun pause(context: Context, downloadId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueName(downloadId))
    }

    /** Stops work without resuming later; status is recorded as CANCELLED by the caller. */
    fun cancel(context: Context, downloadId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueName(downloadId))
    }
}
