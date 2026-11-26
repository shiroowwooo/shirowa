package app.shirowa.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [LibraryItem::class, ChapterEntity::class, DownloadEntity::class],
    version = 6,
    exportSchema = false
)
abstract class ShirowaDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun chapterDao(): ChapterDao
    abstract fun downloadDao(): DownloadDao
}
