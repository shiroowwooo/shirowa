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

typealias SourceTitle = MangaItem
typealias SourceChapter = ChapterItem

/** Capabilities are independent: catalog access never implies chapter-reading support. */
enum class SourceCapability {
    SEARCH, CATALOG, MANGA_DETAILS, CHAPTER_LIST, CHAPTER_PAGES, READING, UNIFIED_CHAPTER_SEARCH
}

enum class SourceImplementationStatus {
    DEDICATED_API,
    TESTED_NATIVE_PARSER,
    PARSER_UNVERIFIED,
    CATALOG_ONLY,
    UNAVAILABLE
}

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
    val note: String = "",
    val status: SourceImplementationStatus = when (mode) {
        SourceMode.NATIVE_API -> SourceImplementationStatus.DEDICATED_API
        SourceMode.NATIVE_PARSER -> SourceImplementationStatus.PARSER_UNVERIFIED
        SourceMode.UNAVAILABLE -> SourceImplementationStatus.UNAVAILABLE
    },
    val capabilities: Set<SourceCapability> = when (mode) {
        SourceMode.NATIVE_API, SourceMode.NATIVE_PARSER -> setOf(
            SourceCapability.SEARCH, SourceCapability.CATALOG,
            SourceCapability.MANGA_DETAILS, SourceCapability.CHAPTER_LIST
        )
        SourceMode.UNAVAILABLE -> emptySet()
    },
    /** True only after source-specific chapter/page behavior has been verified. */
    val readingVerified: Boolean = false
) {
    val canSearch: Boolean get() = SourceCapability.SEARCH in capabilities
    val canReadChapters: Boolean get() = readingVerified &&
        SourceCapability.CHAPTER_LIST in capabilities &&
        SourceCapability.CHAPTER_PAGES in capabilities &&
        SourceCapability.READING in capabilities
    val canUseUnifiedChapterSearch: Boolean get() = canReadChapters &&
        SourceCapability.UNIFIED_CHAPTER_SEARCH in capabilities

    val statusLabel: String get() = when (status) {
        SourceImplementationStatus.DEDICATED_API -> "Dedicated API integration"
        SourceImplementationStatus.TESTED_NATIVE_PARSER -> "Tested native parser"
        SourceImplementationStatus.PARSER_UNVERIFIED -> "Parser implemented · compatibility not verified"
        SourceImplementationStatus.CATALOG_ONLY -> "Catalog information · no chapter reader"
        SourceImplementationStatus.UNAVAILABLE -> "Unavailable · no native integration"
    }
}

/** Policy helpers used by Browse and unified search. */
object SourceCapabilityPolicy {
    fun searchable(entries: List<SourceEntry>): List<SourceEntry> = entries.filter { it.canSearch }
    fun readable(entries: List<SourceEntry>): List<SourceEntry> = entries.filter { it.canReadChapters }
    fun unifiedChapterSearch(entries: List<SourceEntry>): List<SourceEntry> =
        entries.filter { it.canUseUnifiedChapterSearch }
}
