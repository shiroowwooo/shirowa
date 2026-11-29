package app.shirowa.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow

class LibraryRepository(private val database: ShirowaDatabase) {
    private val libraryDao get() = database.libraryDao()
    private val chapterDao get() = database.chapterDao()
    private val downloadDao get() = database.downloadDao()

    fun library(): Flow<List<LibraryItem>> = libraryDao.observeAll()
    fun favorites(): Flow<List<LibraryItem>> = libraryDao.observeFavorites()
    fun history(): Flow<List<LibraryItem>> = libraryDao.observeHistory()
    fun search(query: String): Flow<List<LibraryItem>> = libraryDao.search(query)
    fun chapters(mangaId: String): Flow<List<ChapterEntity>> = chapterDao.observeForManga(mangaId)
    suspend fun getChapters(mangaId: String) = chapterDao.getForManga(mangaId)
    suspend fun backupSnapshot() = libraryDao.snapshotAll() to chapterDao.snapshotAll()

    suspend fun add(item: LibraryItem) = libraryDao.upsert(item)
    suspend fun getLibraryItem(id: String) = libraryDao.getById(id)
    suspend fun addChapter(chapter: ChapterEntity) = chapterDao.upsert(chapter)

    /** Keeps a newly imported title and its first chapter in one Room transaction. */
    suspend fun restoreBackup(items: List<LibraryItem>, chapters: List<ChapterEntity>) {
        database.withTransaction {
            libraryDao.upsertAll(items)
            chapterDao.upsertAll(chapters)
        }
    }

    suspend fun addImported(item: LibraryItem, chapter: ChapterEntity) {
        database.withTransaction {
            libraryDao.upsert(item)
            chapterDao.upsert(chapter)
        }
    }

    /** Keeps the chapter row and title's latest-chapter label consistent. */
    suspend fun addChapterToManga(chapter: ChapterEntity) {
        database.withTransaction {
            chapterDao.upsert(chapter)
            libraryDao.updateLatestChapter(chapter.mangaId, chapter.name)
        }
    }

    suspend fun remove(item: LibraryItem) = libraryDao.delete(item)

    /** Deletes a title, all of its chapters, and any download records in one transaction. */
    suspend fun deleteManga(item: LibraryItem) {
        database.withTransaction {
            for (chapter in chapterDao.getForManga(item.id)) {
                downloadDao.delete(chapter.id)
            }
            chapterDao.deleteForManga(item.id)
            downloadDao.deleteForManga(item.id)
            libraryDao.delete(item)
        }
    }
    suspend fun favorite(id: String, value: Boolean) = libraryDao.setFavorite(id, value)
    /** Atomically persists the chapter page and updates the title's most-recent reading time. */
    suspend fun recordReadingProgress(id: String, chapterId: String, chapterName: String, page: Int) {
        database.withTransaction {
            chapterDao.updatePage(chapterId, page.coerceAtLeast(0))
            libraryDao.updateProgress(id, chapterId, chapterName, System.currentTimeMillis())
        }
    }
    fun downloads(): Flow<List<DownloadEntity>> = downloadDao.observeAll()
    suspend fun addDownload(download: DownloadEntity) = downloadDao.upsert(download)
    suspend fun findActiveDownload(mangaId: String, chapterName: String) = downloadDao.findActive(mangaId, chapterName)
    suspend fun getDownload(id: String) = downloadDao.get(id)
    suspend fun setDownloadStatus(id: String, status: String, error: String = "") = downloadDao.setStatus(id, status, error)
    suspend fun pauseDownload(id: String) = downloadDao.pauseIfActive(id)
    suspend fun cancelDownload(id: String) = downloadDao.setStatus(id, DownloadStatus.CANCELLED, "Cancelled.", System.currentTimeMillis())
    suspend fun downloadProgress(id: String, completed: Int, total: Int) = downloadDao.updateProgress(id, completed, total)
    suspend fun deleteDownload(id: String) = downloadDao.delete(id)
    suspend fun deleteChapterAndUpdateManga(mangaId: String, chapterId: String, chapterName: String) {
        database.withTransaction {
            chapterDao.delete(chapterId)
            val remaining = chapterDao.getForManga(mangaId)
            libraryDao.updateLatestChapter(mangaId, remaining.maxByOrNull { it.importedAt }?.name.orEmpty())
            libraryDao.clearProgressIfChapter(mangaId, chapterId, chapterName)
        }
    }
}
