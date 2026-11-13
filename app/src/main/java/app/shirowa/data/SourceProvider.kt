package app.shirowa.data

/**
 * Adapter boundary for content sources.
 *
 * Implementations should use sources the user is authorized to access and must
 * respect each provider's terms, rate limits, and access controls.
 */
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
    val coverUrl: String?
)

data class SourceChapter(
    val id: String,
    val name: String,
    val number: Float?
)
