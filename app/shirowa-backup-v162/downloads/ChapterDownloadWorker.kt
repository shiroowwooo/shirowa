package app.shirowa.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.room.Room
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.shirowa.data.ChapterEntity
import app.shirowa.data.DownloadStatus
import app.shirowa.data.MIGRATION_1_2
import app.shirowa.data.MIGRATION_2_3
import app.shirowa.data.MIGRATION_3_4
import app.shirowa.data.MIGRATION_4_5
import app.shirowa.data.MIGRATION_5_6
import app.shirowa.data.ShirowaDatabase
import app.shirowa.importer.OfflinePageDownloader
import app.shirowa.storage.DownloadStorageLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException

class ChapterDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val downloadId = inputData.getString(KEY_DOWNLOAD_ID) ?: return Result.failure()
        val db = Room.databaseBuilder(applicationContext, ShirowaDatabase::class.java, "shirowa.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            .build()
        try {
            val task = db.downloadDao().get(downloadId) ?: return Result.failure()
            if (task.status == DownloadStatus.COMPLETED) return Result.success()
            val urls = task.urls()
            if (urls.isEmpty()) {
                db.downloadDao().setStatus(downloadId, DownloadStatus.FAILED, "No page URLs were saved.")
                return Result.failure()
            }

            db.downloadDao().setStatus(downloadId, DownloadStatus.RUNNING)
            setForeground(foregroundInfo(task.id, task.mangaTitle, task.chapterName, 0, urls.size))

            // Prune only stale temporary response files before resuming this chapter.
            DownloadStorageLifecycle.pruneStalePartFiles(applicationContext.filesDir, System.currentTimeMillis())
            val pages = OfflinePageDownloader(applicationContext.filesDir).downloadChapter(
                chapterId = downloadId,
                pageUrls = urls
            ) { completed, total ->
                db.downloadDao().updateProgress(downloadId, completed, total)
                setProgress(workDataOf(KEY_COMPLETED to completed, KEY_TOTAL to total))
                setForeground(foregroundInfo(task.id, task.mangaTitle, task.chapterName, completed, total))
            }

            db.withTransaction {
                db.chapterDao().upsert(
                    ChapterEntity(
                        id = downloadId,
                        mangaId = task.mangaId,
                        name = task.chapterName,
                        pagePaths = pages.joinToString("\n") { it.absolutePath }
                    )
                )
                db.libraryDao().updateLatestChapter(task.mangaId, task.chapterName)
                db.downloadDao().updateProgress(downloadId, pages.size, pages.size)
                db.downloadDao().setStatus(downloadId, DownloadStatus.COMPLETED)
            }
            return Result.success()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                db.downloadDao().setStatus(downloadId, DownloadStatus.PAUSED, "Paused. Resume to continue.")
            }
            throw cancelled
        } catch (io: IOException) {
            val message = io.message ?: "Network error. Will retry automatically."
            return if (runAttemptCount < MAX_RETRIES) {
                db.downloadDao().setStatus(downloadId, DownloadStatus.QUEUED, message)
                Result.retry()
            } else {
                db.downloadDao().setStatus(downloadId, DownloadStatus.FAILED, message)
                Result.failure()
            }
        } catch (failure: Exception) {
            db.downloadDao().setStatus(
                downloadId,
                DownloadStatus.FAILED,
                failure.message ?: "Download failed."
            )
            return Result.failure()
        } finally {
            db.close()
        }
    }

    private fun foregroundInfo(downloadId: String, title: String, chapter: String, completed: Int, total: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Chapter downloads", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading $title")
            .setContentText("$chapter · $completed of $total pages")
            .setProgress(total, completed, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        val notificationId = downloadId.hashCode().and(0x7fffffff).let { if (it == 0) 1 else it }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        const val KEY_COMPLETED = "completed_pages"
        const val KEY_TOTAL = "total_pages"
        private const val CHANNEL_ID = "shirowa_chapter_downloads"
        private const val MAX_RETRIES = 4
    }
}
