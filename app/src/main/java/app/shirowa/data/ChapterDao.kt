package app.shirowa.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId ORDER BY importedAt ASC")
    fun observeForManga(mangaId: String): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE mangaId = :mangaId ORDER BY importedAt ASC")
    suspend fun getForManga(mangaId: String): List<ChapterEntity>


    @Query("SELECT * FROM chapters ORDER BY importedAt ASC")
    suspend fun snapshotAll(): List<ChapterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chapter: ChapterEntity)


    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chapters: List<ChapterEntity>)

    @Query("UPDATE chapters SET currentPage = :page WHERE id = :chapterId")
    suspend fun updatePage(chapterId: String, page: Int)

    @Query("DELETE FROM chapters WHERE id = :chapterId")
    suspend fun delete(chapterId: String)

    @Query("DELETE FROM chapters WHERE mangaId = :mangaId")
    suspend fun deleteForManga(mangaId: String)
}
