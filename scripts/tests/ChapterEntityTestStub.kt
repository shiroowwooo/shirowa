package app.shirowa.data

data class ChapterEntity(
    val id: String,
    val mangaId: String,
    val name: String,
    val pagePaths: String
) {
    fun pages(): List<String> = pagePaths.split('\n').filter { it.isNotBlank() }
}
