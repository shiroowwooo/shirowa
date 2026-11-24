package app.shirowa.data

/** A source adapter may expose only capabilities permitted by that source's terms/API. */
interface SourceProvider {
    val id: String
    val displayName: String
    suspend fun search(query: String): List<SourceTitle>
    suspend fun chapters(titleId: String): List<SourceChapter>
    suspend fun pages(chapterId: String): List<String>
}

data class SourceTitle(
    val id: String,
    val title: String,
    val description: String,
    val coverUrl: String?,
    val sourceId: String = "",
    val sourceName: String = "",
    val language: String? = null,
    val chapterCount: Int? = null,
    val sourceUrl: String? = null
)

data class SourceChapter(
    val id: String,
    val name: String,
    val number: Float?,
    val language: String? = null,
    val pageCount: Int? = null
)

enum class SourceCategory { OFFICIAL, COMMUNITY, SCANLATION }
enum class SourceMode { NATIVE_API, WEB_ONLY }

data class SourceEntry(
    val id: String,
    val name: String,
    val url: String,
    val category: SourceCategory,
    val mode: SourceMode,
    val note: String = ""
)
