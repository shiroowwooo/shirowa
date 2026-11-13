package app.shirowa.data

import kotlinx.coroutines.flow.Flow

class LibraryRepository(
    private val dao: LibraryDao,
    private val chapters: ChapterDao
) {
    fun library(): Flow<List<LibraryItem>> = dao.observeAll()
    fun favorites(): Flow<List<LibraryItem>> = dao.observeFavorites()
    fun search(query: String): Flow<List<LibraryItem>> = dao.search(query)
    fun chapters(mangaId: String): Flow<List<ChapterEntity>> = chapters.observeForManga(mangaId)
    suspend fun getChapters(mangaId: String) = chapters.getForManga(mangaId)
    suspend fun add(item: LibraryItem) = dao.upsert(item)
    suspend fun addChapter(chapter: ChapterEntity) = chapters.upsert(chapter)
    suspend fun remove(item: LibraryItem) = dao.delete(item)
    suspend fun favorite(id: String, value: Boolean) = dao.setFavorite(id, value)
    suspend fun progress(id: String, chapter: String) = dao.updateProgress(id, chapter)
    suspend fun page(chapterId: String, page: Int) = chapters.updatePage(chapterId, page)
}
