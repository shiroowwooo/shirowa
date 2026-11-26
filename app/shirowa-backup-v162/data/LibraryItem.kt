package app.shirowa.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Index

@Entity(tableName = "library", indices = [Index(value = ["lastReadAt", "addedAt"])])
data class LibraryItem(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val coverUrl: String = "",
    val sourceName: String = "Local",
    @ColumnInfo(defaultValue = "''") val sourceId: String = "",
    @ColumnInfo(defaultValue = "''") val sourceMangaId: String = "",
    @ColumnInfo(defaultValue = "''") val sourceUrl: String = "",
    val latestChapter: String = "",
    val lastReadChapter: String = "",
    @ColumnInfo(defaultValue = "''") val lastReadChapterId: String = "",
    @ColumnInfo(defaultValue = "0") val lastReadAt: Long = 0L,
    val isFavorite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)
