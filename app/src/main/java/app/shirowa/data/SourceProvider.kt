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
    val artist: List<String> = emptyList(),
    val altTitles: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val latestChapter: String? = null,
    val rating: String? = null,
    /** Curated cards point at a source search page instead of a native series ID. */
    val isCuratedFallback: Boolean = false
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

    /** Online catalog search; independent of the local Library. [page] is 1-based. */
    suspend fun search(query: String, page: Int = 1): List<MangaItem>
    suspend fun details(manga: MangaItem): MangaItem = manga
    suspend fun chapters(titleId: String): List<ChapterItem>
    suspend fun pages(chapterId: String): List<PageItem>

    /**
     * Popular/trending/featured catalog shown as soon as a source is selected. [page] is 1-based.
     * Adapters without a dedicated feed leave the default empty; the repository
     * then runs a canonical query and finally falls back to curated cards.
     */
    suspend fun recommended(page: Int = 1): List<MangaItem> = emptyList()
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
    /** True only after a successful end-to-end chapter-to-native-reader check. */
    val readingVerified: Boolean = false,
    /** Reading is only offered when the adapter enforces a safe-content filter. */
    val safeContentAccess: Boolean = false,
    val lastCheckedAt: Long? = null,
    val verificationNote: String? = null
) {
    val canSearch: Boolean get() = SourceCapability.SEARCH in capabilities
    /** Allows an explicit, guarded trial of an implemented parser without claiming it is verified. */
    val canAttemptReading: Boolean get() = safeContentAccess && mode != SourceMode.UNAVAILABLE &&
        SourceCapability.CHAPTER_LIST in capabilities && SourceCapability.CHAPTER_PAGES in capabilities
    val canReadChapters: Boolean get() = safeContentAccess && readingVerified &&
        SourceCapability.CHAPTER_LIST in capabilities &&
        SourceCapability.CHAPTER_PAGES in capabilities &&
        SourceCapability.READING in capabilities
    val canUseUnifiedChapterSearch: Boolean get() = canReadChapters &&
        SourceCapability.UNIFIED_CHAPTER_SEARCH in capabilities

    val statusLabel: String get() = when (status) {
        SourceImplementationStatus.DEDICATED_API -> if (readingVerified) "Dedicated API · reading verified" else "Dedicated API integration · reader test pending"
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


/** Stages recorded from real in-app operations; all are required before promotion. */
enum class SourceVerificationStage {
    ENDPOINT, SEARCH, DETAILS, CHAPTERS, PAGES, IMAGE_FETCH, NATIVE_READER
}

data class SourceVerificationSnapshot(
    val passedStages: Set<SourceVerificationStage> = emptySet(),
    val lastCheckedAt: Long? = null,
    val note: String? = null
) {
    val isReadingVerified: Boolean get() = SourceVerificationStage.entries.all { it in passedStages }
}

object SourceVerificationPolicy {
    fun isVerified(snapshot: SourceVerificationSnapshot): Boolean = snapshot.isReadingVerified
    fun canAttempt(entry: SourceEntry): Boolean = entry.canAttemptReading
    fun canPromote(entry: SourceEntry, snapshot: SourceVerificationSnapshot): Boolean =
        entry.safeContentAccess && SourceVerificationStage.entries.all { it in snapshot.passedStages }
}
