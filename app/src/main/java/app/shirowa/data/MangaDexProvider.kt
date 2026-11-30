package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/** MangaDex public API adapter. Uses official API endpoints; no HTML scraping or auth bypass. */
class MangaDexProvider : SourceProvider {
    override val id = "mangadex"
    override val displayName = "MangaDex"
    private val api = "https://api.mangadex.org"
    private val coverBase = "https://uploads.mangadex.org/covers"

    override suspend fun search(query: String, page: Int): List<SourceTitle> = withContext(Dispatchers.IO) {
        require(query.isNotBlank()) { "Enter a title to search." }
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val safePage = page.coerceAtLeast(1)
        val offset = (safePage - 1) * SEARCH_PAGE_SIZE
        // MangaDex content-rating filter is explicit: never query mature/erotica/pornographic titles.
        val json = getJson("$api/manga?title=$q&limit=$SEARCH_PAGE_SIZE&offset=$offset&contentRating[]=safe&includes[]=cover_art&order[relevance]=desc")
        parseFeed(json)
    }

    /** Followed-count ordering is MangaDex's public popularity feed, safe-filtered like search. */
    override suspend fun recommended(page: Int): List<SourceTitle> = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val offset = (safePage - 1) * FEED_PAGE_SIZE
        val json = getJson("$api/manga?limit=$FEED_PAGE_SIZE&offset=$offset&contentRating[]=safe&includes[]=cover_art&order[followedCount]=desc")
        parseFeed(json)
    }

    private fun parseFeed(json: JSONObject): List<SourceTitle> {
        val data = json.optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val attrs = item.optJSONObject("attributes") ?: continue
                if (!attrs.optString("contentRating").equals("safe", ignoreCase = true)) continue
                val id = item.optString("id").takeIf { it.matches(Regex("[0-9a-fA-F-]{36}")) } ?: continue
                val titles = attrs.optJSONObject("title")
                val title = titles?.optString("en")?.takeIf { it.isNotBlank() }
                    ?: titles?.keys()?.asSequence()?.mapNotNull { titles.optString(it).takeIf(String::isNotBlank) }?.firstOrNull()
                    ?: "Untitled"
                val descriptionObj = attrs.optJSONObject("description")
                val description = descriptionObj?.optString("en")?.takeIf { it.isNotBlank() } ?: ""
                val rels = item.optJSONArray("relationships")
                var coverFile: String? = null
                if (rels != null) for (r in 0 until rels.length()) {
                    val rel = rels.optJSONObject(r) ?: continue
                    if (rel.optString("type") == "cover_art") {
                        coverFile = rel.optJSONObject("attributes")?.optString("fileName")
                        break
                    }
                }
                if (title.isBlank()) continue
                val altTitles = collectAltTitles(attrs, title)
                val (authors, artist) = collectContributors(item)
                add(SourceTitle(
                    id, title, description,
                    coverFile?.takeIf { it.isNotBlank() }?.let { buildCoverUrl(id, it, 256) },
                    sourceId = this@MangaDexProvider.id, sourceName = displayName,
                    sourceUrl = "https://mangadex.org/title/$id",
                    authors = authors,
                    artist = artist,
                    altTitles = altTitles,
                    chapterCount = attrs.optInt("lastChapter").takeIf { it > 0 },
                    latestChapter = attrs.optString("lastChapter").takeIf { it.isNotBlank() }
                ))
            }
        }
    }


    override suspend fun details(manga: MangaItem): MangaItem = withContext(Dispatchers.IO) {
        val titleId = manga.id
        require(titleId.matches(Regex("[0-9a-fA-F-]{36}"))) { "Invalid MangaDex title ID." }
        val json = getJson("$api/manga/$titleId?includes[]=cover_art&includes[]=author&includes[]=artist")
        val item = json.optJSONObject("data") ?: error("MangaDex returned no manga details.")
        val attrs = item.optJSONObject("attributes") ?: error("MangaDex returned incomplete manga details.")
        val contentRating = attrs.optString("contentRating")
        require(contentRating.equals("safe", ignoreCase = true)) {
            "This title is not marked safe by MangaDex and cannot be opened in Shirowa's reader."
        }
        val titles = attrs.optJSONObject("title")
        val title = titles?.optString("en")?.takeIf { it.isNotBlank() }
            ?: titles?.keys()?.asSequence()?.mapNotNull { titles.optString(it).takeIf(String::isNotBlank) }?.firstOrNull()
            ?: manga.title
        val descriptionObject = attrs.optJSONObject("description")
        val description = descriptionObject?.optString("en")?.takeIf { it.isNotBlank() } ?: manga.description
        val relationships = item.optJSONArray("relationships")
        val authors = mutableListOf<String>()
        val artists = mutableListOf<String>()
        var coverFile: String? = null
        if (relationships != null) for (index in 0 until relationships.length()) {
            val relation = relationships.optJSONObject(index) ?: continue
            when (relation.optString("type")) {
                "author" -> relation.optJSONObject("attributes")?.optString("name")
                    ?.takeIf { it.isNotBlank() }?.let(authors::add)
                "artist" -> relation.optJSONObject("attributes")?.optString("name")
                    ?.takeIf { it.isNotBlank() }?.let(artists::add)
                "cover_art" -> coverFile = relation.optJSONObject("attributes")?.optString("fileName")
                    ?.takeIf { it.isNotBlank() }
            }
        }
        manga.copy(
            title = title,
            description = description,
            coverUrl = coverFile?.let { buildCoverUrl(titleId, it, 512) } ?: manga.coverUrl,
            status = attrs.optString("status").takeIf { it.isNotBlank() } ?: manga.status,
            authors = authors.distinct(),
            artist = artists.distinct(),
            altTitles = collectAltTitles(attrs, title)
        )
    }

    override suspend fun chapters(titleId: String): List<SourceChapter> = withContext(Dispatchers.IO) {
        require(titleId.matches(Regex("[0-9a-fA-F-]{36}"))) { "Invalid MangaDex title ID." }
        val all = mutableListOf<SourceChapter>()
        var offset = 0
        var total = Int.MAX_VALUE
        val pageSize = 500
        // Bound pagination so malformed totals or API changes cannot create an unbounded request loop.
        while (offset < total && offset < 5_000) {
            val json = getJson("$api/manga/$titleId/feed?limit=$pageSize&offset=$offset&translatedLanguage[]=en&contentRating[]=safe&order[chapter]=asc&includes[]=scanlation_group")
            val data = json.optJSONArray("data") ?: break
            total = json.optInt("total", offset + data.length()).coerceAtLeast(offset + data.length())
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val attrs = item.optJSONObject("attributes") ?: continue
                val chapterId = item.optString("id").takeIf { it.matches(Regex("[0-9a-fA-F-]{36}")) } ?: continue
                val number = attrs.optString("chapter").toFloatOrNull()
                val name = attrs.optString("title").takeIf { it.isNotBlank() }
                    ?: number?.let { "Chapter $it" } ?: "Chapter"
                all += ChapterItem(
                    chapterId, name, number,
                    attrs.optString("translatedLanguage").takeIf { it.isNotBlank() },
                    attrs.optInt("pages").takeIf { it > 0 },
                    "https://mangadex.org/chapter/$chapterId"
                )
            }
            if (data.length() < pageSize) break
            offset += data.length()
        }
        all.distinctBy { it.id }
    }

    /** Returns provider page URLs. These can be browsed only where source terms permit; caller must not bypass access controls. */
    override suspend fun pages(chapterId: String): List<PageItem> = withContext(Dispatchers.IO) {
        require(chapterId.matches(Regex("[0-9a-fA-F-]{36}"))) { "Invalid MangaDex chapter ID." }
        val json = getJson("https://api.mangadex.org/at-home/server/$chapterId")
        val base = json.optString("baseUrl")
        val chapter = json.optJSONObject("chapter") ?: error("MangaDex returned no chapter data.")
        val hash = chapter.optString("hash")
        // Prefer full-quality panels; fall back to the API's data-saver list when the
        // full list is absent or empty. Both are native image URLs fetched with headers.
        val fullFiles = chapter.optJSONArray("data")
        val saverFiles = chapter.optJSONArray("dataSaver")
        val (files, qualityPath) = when {
            fullFiles != null && fullFiles.length() > 0 -> fullFiles to "data"
            saverFiles != null && saverFiles.length() > 0 -> saverFiles to "data-saver"
            else -> error("MangaDex returned no page list.")
        }
        require(base.startsWith("https://") && hash.isNotBlank() && files.length() > 0) { "Invalid or empty MangaDex page response." }
        val pages = buildList { for (i in 0 until files.length()) {
            val file = files.optString(i)
            if (file.isNotBlank() && !file.contains("..") && !file.contains('/') && !file.contains(92.toChar())) {
                val url = "$base/$qualityPath/$hash/$file"
                if (runCatching { URL(url).protocol == "https" && URL(url).host.isNotBlank() }.getOrDefault(false)) {
                    add(PageItem(url, i, "https://mangadex.org/"))
                }
            }
        } }
        require(pages.isNotEmpty()) { "MangaDex returned no valid page image URLs." }
        pages
    }

    private fun getJson(address: String): JSONObject {
        var lastFailure: Exception? = null
        // Respond to rate limiting responsibly: honor Retry-After, bounded retries only.
        repeat(MAX_RETRIES + 1) { attempt ->
            val connection = (URL(address).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 20_000
                // MangaDex redirects browser-like UAs to a challenge page; its API requires
                // an explicit client UA. Referer/language still mirror a normal browser.
                setRequestProperty("User-Agent", "Shirowa/1.6 (Android native source adapter)")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Accept-Language", SourceReaderPolicy.ACCEPT_LANGUAGE)
                setRequestProperty("Referer", "https://mangadex.org/")
            }
            try {
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code == 429 || code in 500..599) {
                    lastFailure = IllegalStateException("MangaDex API returned HTTP $code")
                    if (attempt < MAX_RETRIES) {
                        val retryAfter = connection.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1, 8) ?: (attempt + 1L)
                        Thread.sleep(retryAfter * 1000L)
                        return@repeat
                    }
                    error("MangaDex API returned HTTP $code")
                }
                if (code !in 200..299) error("MangaDex API returned HTTP $code")
                require(body.isNotBlank()) { "MangaDex API returned an empty response." }
                return JSONObject(body)
            } catch (failure: Exception) {
                lastFailure = failure
                if (attempt >= MAX_RETRIES) throw failure
            } finally { connection.disconnect() }
        }
        throw lastFailure ?: IllegalStateException("MangaDex API request failed.")
    }


    private fun collectAltTitles(attrs: org.json.JSONObject, primaryTitle: String): List<String> {
        val alt = attrs.optJSONArray("altTitles") ?: return emptyList()
        val primary = primaryTitle.trim()
        return buildList {
            for (i in 0 until alt.length()) {
                val obj = alt.optJSONObject(i) ?: continue
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val v = obj.optString(keys.next()).trim()
                    if (v.isNotBlank() && v != primary && v !in this) add(v)
                }
            }
        }
    }

    private fun collectContributors(item: org.json.JSONObject): Pair<List<String>, List<String>> {
        val rels = item.optJSONArray("relationships") ?: return emptyList<String>() to emptyList()
        val authors = mutableListOf<String>(); val artists = mutableListOf<String>()
        for (i in 0 until rels.length()) {
            val rel = rels.optJSONObject(i) ?: continue
            val name = rel.optJSONObject("attributes")?.optString("name")?.trim().orEmpty()
            if (name.isBlank()) continue
            when (rel.optString("type")) { "author" -> authors += name; "artist" -> artists += name }
        }
        return authors.distinct() to artists.distinct()
    }

    private companion object {
        const val MAX_RETRIES = 2
        const val SEARCH_PAGE_SIZE = 30
        const val FEED_PAGE_SIZE = 40
    }

    private fun buildCoverUrl(mangaId: String, coverFile: String, size: Int): String {
        // coverFile from MangaDex includes extension (e.g., "abc123.jpg")
        // Correct format: https://uploads.mangadex.org/covers/{mangaId}/{coverFileWithoutExt}.{size}.jpg
        val nameWithoutExt = coverFile.substringBeforeLast('.', coverFile)
        return "$coverBase/$mangaId/$nameWithoutExt.$size.jpg"
    }
}
