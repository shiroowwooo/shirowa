package app.shirowa.data
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.ValueFlow

data class LibraryItem(
    val id: String, val title: String, val description: String = "", val coverUrl: String = "",
    val sourceName: String = "Local", val sourceId: String = "", val sourceMangaId: String = "", val sourceUrl: String = "", val latestChapter: String = "", val lastReadChapter: String = "",
    val lastReadChapterId: String = "", val lastReadAt: Long = 0L, val isFavorite: Boolean = false,
    val addedAt: Long = 0L
)
data class ChapterEntity(val id: String, val mangaId: String, val name: String, val pagePaths: String, val currentPage: Int = 0, val importedAt: Long = 0L) {
    fun pages() = pagePaths.split('\n').filter { it.isNotBlank() }
}
class LibraryRepository {
    var items: List<LibraryItem> = emptyList()
    var chapters: List<ChapterEntity> = emptyList()
    suspend fun backupSnapshot(): Pair<List<LibraryItem>, List<ChapterEntity>> = items to chapters
    suspend fun restoreBackup(items: List<LibraryItem>, chapters: List<ChapterEntity>) {
        this.items += items
        this.chapters += chapters
    }
}
