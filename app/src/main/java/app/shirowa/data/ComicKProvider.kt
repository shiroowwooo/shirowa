package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * ComicK (comick.io) JSON API adapter.
 *
 * ComicK exposes a public REST API for search, manga details, chapter list, and chapter pages.
 * This adapter uses those endpoints directly instead of parsing HTML.
 */
class ComicKProvider : SourceProvider {
    override val id = "comick"
    override val displayName = "ComicK"

    private val api = "https://api.comick.io"
    private val site = "https://comick.io"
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
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$api/v1.0/search?query=$encoded&page=$page&limit=20"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val results = json.optJSONArray("data") ?: return@withContext emptyList()
            jsonArrayToList(results).mapNotNull { item ->
                try {
                    val hid = item.optString("hid", "")
                    val title = item.optString("title", "")
                    val slug = item.optString("slug", "")
                    val desc = item.optString("description", "")
                    val cover = item.optString("cover", "")
                    val status = item.optString("status", "")
                    val year = item.optInt("year", 0)
                    val authors = jsonArrayToList(item.optJSONArray("authors") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
                    val artist = jsonArrayToList(item.optJSONArray("artists") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
                    val genres = jsonArrayToList(item.optJSONArray("genres") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
                    val altTitles = jsonArrayToList(item.optJSONArray("alt_titles") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
                    if (hid.isBlank() || title.isBlank()) return@mapNotNull null
                    val sourceUrl = "$site/comic/$hid"
                    val coverUrl = if (cover.isNotBlank()) "https://meo.comick.pictures/$cover" else null
                    MangaItem(
                        id = hid,
                        title = title,
                        description = desc,
                        coverUrl = coverUrl,
                        sourceId = id,
                        sourceName = displayName,
                        language = "en",
                        sourceUrl = sourceUrl,
                        status = status,
                        authors = authors,
                        artist = artist,
                        altTitles = altTitles,
                        genres = genres,
                        chapterCount = item.optInt("chapter_count", 0)
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    override suspend fun details(manga: MangaItem): MangaItem = withContext(Dispatchers.IO) {
        val url = "$api/v1.0/comic/${manga.id}"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext manga
            val json = JSONObject(response.body?.string() ?: "{}")
            val item = json.optJSONObject("data") ?: return@withContext manga
            val hid = item.optString("hid", manga.id)
            val title = item.optString("title", manga.title)
            val slug = item.optString("slug", "")
            val desc = item.optString("description", manga.description)
            val cover = item.optString("cover", "")
            val status = item.optString("status", manga.status)
            val authors = jsonArrayToList(item.optJSONArray("authors") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
            val artist = jsonArrayToList(item.optJSONArray("artists") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
            val genres = jsonArrayToList(item.optJSONArray("genres") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
            val altTitles = jsonArrayToList(item.optJSONArray("alt_titles") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
            val coverUrl = if (cover.isNotBlank()) "https://meo.comick.pictures/$cover" else manga.coverUrl
            manga.copy(
                id = hid,
                title = title,
                description = desc,
                coverUrl = coverUrl,
                status = status,
                authors = authors,
                artist = artist,
                genres = genres,
                altTitles = altTitles,
                chapterCount = item.optInt("chapter_count", manga.chapterCount ?: 0)
            )
        }
    }

    override suspend fun chapters(titleId: String): List<ChapterItem> = withContext(Dispatchers.IO) {
        val url = "$api/v1.0/comic/$titleId/chapters?lang=en&limit=500"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val results = json.optJSONArray("chapters") ?: return@withContext emptyList()
            jsonArrayToList(results).mapNotNull { item ->
                try {
                    val chapHid = item.optString("hid", "")
                    val chapTitle = item.optString("title", "")
                    val chapNum = item.optString("chap", "0").toFloatOrNull()
                    val lang = item.optString("lang_code", "en")
                    val vol = item.optString("vol", "")
                    val name = if (chapTitle.isNotBlank()) "Ch. $chapNum: $chapTitle" else if (vol.isNotBlank()) "Vol. $vol Ch. $chapNum" else "Chapter $chapNum"
                    val chapterUrl = "$site/comic/$titleId/chapter/$chapHid"
                    if (chapHid.isBlank()) return@mapNotNull null
                    ChapterItem(
                        id = chapHid,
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
        // ComicK chapter pages need the chapter hid, we need to extract the parent manga id
        // The chapterId format is expected to be the chapter hid
        // We need to fetch the chapter info first to get the images
        val url = "$api/v1.0/chapter/$chapterId"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val chapter = json.optJSONObject("chapter") ?: return@withContext emptyList()
            val md5 = chapter.optString("md5", "")
            val images = jsonArrayToList(chapter.optJSONArray("images") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
            if (md5.isBlank() || images.isEmpty()) return@withContext emptyList()
            images.mapIndexed { index, filename ->
                val pageUrl = "https://meo.comick.pictures/$md5/$filename"
                PageItem(pageUrl, index + 1, referer = site)
            }
        }
    }

    override suspend fun recommended(page: Int): List<MangaItem> = withContext(Dispatchers.IO) {
        val url = "$api/v1.0/home?page=$page&limit=20"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val results = json.optJSONArray("data") ?: return@withContext emptyList()
            jsonArrayToList(results).mapNotNull { item ->
                try {
                    val hid = item.optString("hid", "")
                    val title = item.optString("title", "")
                    val desc = item.optString("description", "")
                    val cover = item.optString("cover", "")
                    val status = item.optString("status", "")
                    val authors = jsonArrayToList(item.optJSONArray("authors") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
                    val artist = jsonArrayToList(item.optJSONArray("artists") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
                    val genres = jsonArrayToList(item.optJSONArray("genres") ?: JSONArray()).mapNotNull { it.optString("name", "") }.filter { it.isNotBlank() }
                    val altTitles = jsonArrayToList(item.optJSONArray("alt_titles") ?: JSONArray()).mapNotNull { it.optString("", "") }.filter { it.isNotBlank() }
                    if (hid.isBlank() || title.isBlank()) return@mapNotNull null
                    val sourceUrl = "$site/comic/$hid"
                    val coverUrl = if (cover.isNotBlank()) "https://meo.comick.pictures/$cover" else null
                    MangaItem(
                        id = hid,
                        title = title,
                        description = desc,
                        coverUrl = coverUrl,
                        sourceId = id,
                        sourceName = displayName,
                        language = "en",
                        sourceUrl = sourceUrl,
                        status = status,
                        authors = authors,
                        artist = artist,
                        altTitles = altTitles,
                        genres = genres,
                        chapterCount = item.optInt("chapter_count", 0)
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }
}