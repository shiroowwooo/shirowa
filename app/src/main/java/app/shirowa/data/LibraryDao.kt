package app.shirowa.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LibraryItem?

    @Query("SELECT * FROM library ORDER BY addedAt DESC")
    suspend fun snapshotAll(): List<LibraryItem>

    @Query("SELECT * FROM library WHERE isFavorite = 1 ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library WHERE lastReadChapterId != '' OR lastReadChapter != '' ORDER BY lastReadAt DESC, addedAt DESC")
    fun observeHistory(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library WHERE title LIKE '%' || :query || '%' ORDER BY title")
    fun search(query: String): Flow<List<LibraryItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LibraryItem)


    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LibraryItem>)

    @Delete
    suspend fun delete(item: LibraryItem)

    @Query("UPDATE library SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE library SET lastReadChapter = :chapterName, lastReadChapterId = :chapterId, lastReadAt = :readAt WHERE id = :id")
    suspend fun updateProgress(id: String, chapterId: String, chapterName: String, readAt: Long)

    @Query("UPDATE library SET latestChapter = :chapter WHERE id = :id")
    suspend fun updateLatestChapter(id: String, chapter: String)

    @Query("UPDATE library SET lastReadChapter = '', lastReadChapterId = '', lastReadAt = 0 WHERE id = :mangaId AND (lastReadChapterId = :chapterId OR (lastReadChapterId = '' AND lastReadChapter = :chapterName))")
    suspend fun clearProgressIfChapter(mangaId: String, chapterId: String, chapterName: String)
}
