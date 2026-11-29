package app.shirowa.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun get(id: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Query("UPDATE downloads SET status = :status, errorMessage = :error, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setStatus(id: String, status: String, error: String = "", updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET status = 'PAUSED', errorMessage = 'Paused. Resume to continue.', updatedAt = :updatedAt WHERE id = :id AND status IN ('QUEUED', 'RUNNING')")
    suspend fun pauseIfActive(id: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET completedPages = :completed, totalPages = :total, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateProgress(id: String, completed: Int, total: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT * FROM downloads WHERE mangaId = :mangaId AND chapterName = :chapterName AND status IN ('QUEUED','RUNNING') LIMIT 1")
    suspend fun findActive(mangaId: String, chapterName: String): DownloadEntity?

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM downloads WHERE mangaId = :mangaId")
    suspend fun deleteForManga(mangaId: String)
}
