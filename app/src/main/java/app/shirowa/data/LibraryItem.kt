package app.shirowa.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "library")
data class LibraryItem(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val coverUrl: String = "",
    val sourceName: String = "Local",
    val latestChapter: String = "",
    val lastReadChapter: String = "",
    val isFavorite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)
