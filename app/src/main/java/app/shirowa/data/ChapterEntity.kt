package app.shirowa.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "chapters", indices = [Index("mangaId")])
data class ChapterEntity(
    @PrimaryKey val id: String,
    val mangaId: String,
    val name: String,
    /** Newline-delimited absolute paths inside Shirowa's private files directory. */
    val pagePaths: String,
    val currentPage: Int = 0,
    val importedAt: Long = System.currentTimeMillis()
) {
    fun pages(): List<String> = pagePaths.split('\n').filter { it.isNotBlank() }
}
