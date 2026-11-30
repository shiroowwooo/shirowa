package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * MangaFire (mangafire.to) GraphQL/JSON API adapter.
 *
 * MangaFire uses a GraphQL API for search, manga details, and chapter data.
 * This adapter uses the public endpoints.
 */
class MangaFireProvider : SourceProvider {
    override val id = "mangafire"
    override val displayName = "MangaFire"

    private val api = "https://mangafire.to/api"
    private val site = "https://mangafire.to"
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .build()

    private fun jsonArrayToList(array: JSONArray): List<JSONObject> {
        val list = mutableListOf<JSONObject>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            if (obj != null) list.add(obj)
        }
        return list
    }

    override suspend fun search(query: String, page: Int): List<MangaItem> = withContext(Dispatchers.IO) {
        val encoded = query.replace(" ", "%20")
        val url = "$api/manga/search?keyword=$encoded&page=$page&limit=20"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val results = json.optJSONArray("results") ?: return@withContext emptyList()
            jsonArrayToList(results).mapNotNull { item ->
                try {
                    val id = item.optString("id", "")
                    val title = item.optString("title", "")
                    val slug = item.optString("slug", "")
                    val desc = item.optString("description", "")
                    val cover = item.optString("poster", "")
                    val status = item.optString("status", "")
                    val authors = jsonArrayToList(item.optJSONArray("authors") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
                    val genres = jsonArrayToList(item.optJSONArray("genres") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
                    if (id.isBlank() || title.isBlank()) return@mapNotNull null
                    val sourceUrl = "$site/manga/$slug"
                    val coverUrl = if (cover.isNotBlank()) cover else null
                    MangaItem(
                        id = id,
                        title = title,
                        description = desc,
                        coverUrl = coverUrl,
                        sourceId = id,
                        sourceName = displayName,
                        language = "en",
                        sourceUrl = sourceUrl,
                        status = status,
                        authors = authors,
                        genres = genres,
                        chapterCount = item.optInt("totalChapters", 0)
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    override suspend fun details(manga: MangaItem): MangaItem = withContext(Dispatchers.IO) {
        val url = "$api/manga/${manga.id}/info"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext manga
            val json = JSONObject(response.body?.string() ?: "{}")
            val item = json.optJSONObject("result") ?: return@withContext manga
            val id = item.optString("id", manga.id)
            val title = item.optString("title", manga.title)
            val slug = item.optString("slug", "")
            val desc = item.optString("description", manga.description)
            val cover = item.optString("poster", "")
            val status = item.optString("status", manga.status)
            val authors = jsonArrayToList(item.optJSONArray("authors") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
            val artist = jsonArrayToList(item.optJSONArray("artists") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
            val genres = jsonArrayToList(item.optJSONArray("genres") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
            val altTitles = jsonArrayToList(item.optJSONArray("alternativeTitles") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
            val coverUrl = if (cover.isNotBlank()) cover else manga.coverUrl
            manga.copy(
                id = id,
                title = title,
                description = desc,
                coverUrl = coverUrl,
                status = status,
                authors = authors,
                artist = artist,
                genres = genres,
                altTitles = altTitles,
                chapterCount = item.optInt("totalChapters", manga.chapterCount ?: 0)
            )
        }
    }

    override suspend fun chapters(titleId: String): List<ChapterItem> = withContext(Dispatchers.IO) {
        val url = "$api/manga/$titleId/chapters?page=1&limit=500"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val results = json.optJSONArray("results") ?: return@withContext emptyList()
            jsonArrayToList(results).mapNotNull { item ->
                try {
                    val chapId = item.optString("id", "")
                    val chapTitle = item.optString("title", "")
                    val chapNum = item.optString("chapter", "0").toFloatOrNull()
                    val lang = item.optString("language", "en")
                    val name = if (chapTitle.isNotBlank()) "Ch. $chapNum: $chapTitle" else "Chapter $chapNum"
                    val chapterUrl = "$site/read/$titleId/$chapId"
                    if (chapId.isBlank()) return@mapNotNull null
                    ChapterItem(
                        id = chapId,
                        name = name,
                        number = chapNum,
                        language = lang,
                        url = chapterUrl
                    )
                } catch (e: Exception) {
                    null
                }
            }.sortedByDescending { it.number ?: 0f }
        }
    }

    override suspend fun pages(chapterId: String): List<PageItem> = withContext(Dispatchers.IO) {
        // MangaFire chapter pages - chapterId is the chapter ID
        val url = "$api/chapter/$chapterId/pages"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val results = json.optJSONArray("results") ?: return@withContext emptyList()
            jsonArrayToList(results).mapIndexed { index, item ->
                try {
                    val pageUrl = item.optString("url", "")
                    if (pageUrl.isBlank()) return@mapIndexed null
                    PageItem(pageUrl, index + 1, referer = site)
                } catch (e: Exception) {
                    null
                }
            }.filterNotNull()
        }
    }

    override suspend fun recommended(page: Int): List<MangaItem> = withContext(Dispatchers.IO) {
        val url = "$api/home?page=$page&limit=20"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val results = json.optJSONArray("results") ?: return@withContext emptyList()
            jsonArrayToList(results).mapNotNull { item ->
                try {
                    val id = item.optString("id", "")
                    val title = item.optString("title", "")
                    val slug = item.optString("slug", "")
                    val desc = item.optString("description", "")
                    val cover = item.optString("poster", "")
                    val status = item.optString("status", "")
                    val authors = jsonArrayToList(item.optJSONArray("authors") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
                    val genres = jsonArrayToList(item.optJSONArray("genres") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
                    if (id.isBlank() || title.isBlank()) return@mapNotNull null
                    val sourceUrl = "$site/manga/$slug"
                    val coverUrl = if (cover.isNotBlank()) cover else null
                    MangaItem(
                        id = id,
                        title = title,
                        description = desc,
                        coverUrl = coverUrl,
                        sourceId = id,
                        sourceName = displayName,
                        language = "en",
                        sourceUrl = sourceUrl,
                        status = status,
                        authors = authors,
                        genres = genres,
                        chapterCount = item.optInt("totalChapters", 0)
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }
}