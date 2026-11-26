package app.shirowa.data

/** Normalized catalog models shared by every native source adapter. */
data class MangaItem(
    val id: String,
    val title: String,
    val description: String,
    val coverUrl: String?,
    val sourceId: String,
    val sourceName: String,
    val language: String? = null,
    val chapterCount: Int? = null,
    val sourceUrl: String? = null,
    val status: String? = null,
    val authors: List<String> = emptyList(),
    val genres: List<String> = emptyList()
)

data class ChapterItem(
    val id: String,
    val name: String,
    val number: Float?,
    val language: String? = null,
    val pageCount: Int? = null,
    val url: String? = null
)

data class PageItem(val url: String, val index: Int, val referer: String? = null)

// Compatibility aliases for existing UI and provider call sites during migration.
typealias SourceTitle = MangaItem
typealias SourceChapter = ChapterItem

/** Implementations must use public endpoints/pages and must not bypass login, DRM, or paywalls. */
interface SourceProvider {
    val id: String
    val displayName: String
    suspend fun search(query: String): List<MangaItem>
    suspend fun details(manga: MangaItem): MangaItem = manga
    suspend fun chapters(titleId: String): List<ChapterItem>
    suspend fun pages(chapterId: String): List<PageItem>
}

enum class SourceCategory { OFFICIAL, COMMUNITY, SCANLATION }
enum class SourceMode { NATIVE_API, NATIVE_PARSER, UNAVAILABLE }

data class SourceEntry(
    val id: String,
    val name: String,
    val url: String,
    val category: SourceCategory,
    val mode: SourceMode,
    val note: String = ""
)
