package app.shirowa.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "downloads",
    indices = [Index("mangaId"), Index("status")]
)
data class DownloadEntity(
    @PrimaryKey val id: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterName: String,
    /** Newline-delimited HTTPS image URLs supplied by the user. */
    val pageUrls: String,
    val completedPages: Int = 0,
    val totalPages: Int = 0,
    val status: String = DownloadStatus.QUEUED,
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun urls(): List<String> = pageUrls.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
}

object DownloadStatus {
    const val QUEUED = "QUEUED"
    const val RUNNING = "RUNNING"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
    const val PAUSED = "PAUSED"
}
