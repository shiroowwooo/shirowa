package app.shirowa.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library WHERE isFavorite = 1 ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM library WHERE title LIKE '%' || :query || '%' ORDER BY title")
    fun search(query: String): Flow<List<LibraryItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LibraryItem)

    @Delete
    suspend fun delete(item: LibraryItem)

    @Query("UPDATE library SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE library SET lastReadChapter = :chapter WHERE id = :id")
    suspend fun updateProgress(id: String, chapter: String)
}
