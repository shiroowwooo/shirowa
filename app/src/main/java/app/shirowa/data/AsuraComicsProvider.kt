package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Dedicated Asura Scans JSON API adapter.
 *
 * The public site is JavaScript-rendered, so the generic HTML template parser cannot
 * see its chapter list or reader images. The site's own public JSON endpoints expose
 * both, so this adapter uses those instead of guessing CSS selectors. It never touches
 * login, premium gates, or access controls; locked chapters produce a clear error instead
 * of silently routing to another renderer.
 */
class AsuraComicsProvider : SourceProvider {
    override val id = "asura-scans"
    override val displayName = "Asura Scans"

    private val api = "https://api.asurascans.com/api"
    private val site = "https://asurascans.com"
    private val slugPattern = Regex("[A-Za-z0-9._-]{1,120}")
    private val publicPathPattern = Regex("/comics/[A-Za-z0-9._-]{1,160}")
    private val adultPattern = Regex("(?i)\\b(hentai|porn(?:ographic)?|adult|nsfw|18\\+)\\b")

    override suspend fun search(query: String, page: Int): List<MangaItem> = withContext(Dispatchers.IO) {
        require(query.isNotBlank()) { "Enter a title to search." }
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val safePage = page.coerceAtLeast(1)
        parseSeries(getJson("$api/search?q=$encoded&page=$safePage"))
    }

    /** The site's own popular ranking; fit for the Recommended Manhwa landing feed. */
    override suspend fun recommended(page: Int): List<MangaItem> = withContext(Dispatchers.IO) {
        parseSeries(getJson("$api/series?sort=popular&page=${page.coerceAtLeast(1)}"))
    }

    private fun parseSeries(json: JSONObject): List<MangaItem> {
        val data = json.optJSONArray("data") ?: return emptyList()
        return buildList {
            for (index in 0 until data.length()) {
                val item = data.optJSONObject(index) ?: continue
                if (isExplicitAdult(item)) continue
                val slug = item.optString("slug").takeIf { slugPattern.matches(it) } ?: continue
                val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                val cover = item.optString("cover").takeIf { it.startsWith("https://", true) }
                val latest = item.optJSONArray("latest_chapters")?.optJSONObject(0)
                val latestNumber = latest?.optString("number")?.takeIf { it.isNotBlank() }
                add(MangaItem(
                    id = slug,
                    title = title,
                    description = item.optString("description"),
                    coverUrl = cover,
                    sourceId = id,
                    sourceName = displayName,
                    chapterCount = item.optInt("chapter_count").takeIf { it > 0 },
                    sourceUrl = sourceUrl(item, slug),
                    status = item.optString("status").takeIf { it.isNotBlank() },
                    authors = listOfNotNull(optText(item.opt("author"))),
                    genres = textList(item.optJSONArray("genres")),
                    latestChapter = latestNumber?.let { "Chapter $it" },
                    rating = item.optDouble("rating", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
                        ?.let { "%.1f".format(it) }
                ))
            }
        }
    }

    override suspend fun details(manga: MangaItem): MangaItem = withContext(Dispatchers.IO) {
        val slug = requireSlug(manga.id)
        val item = getJson("$api/series/$slug").optJSONObject("series")
            ?: error("$displayName returned no series details.")
        if (isExplicitAdult(item)) {
            throw IllegalArgumentException("This title is marked mature by $displayName and cannot be opened in Shirowa's reader.")
        }
        val title = item.optString("title").takeIf { it.isNotBlank() } ?: manga.title
        manga.copy(
            id = slug,
            title = title,
            description = item.optString("description").takeIf { it.isNotBlank() } ?: manga.description,
            coverUrl = item.optString("cover").takeIf { it.startsWith("https://", true) } ?: manga.coverUrl,
            chapterCount = item.optInt("chapter_count").takeIf { it > 0 } ?: manga.chapterCount,
            sourceUrl = sourceUrl(item, slug),
            status = item.optString("status").takeIf { it.isNotBlank() } ?: manga.status,
            authors = listOfNotNull(optText(item.opt("author"))).ifEmpty { manga.authors },
            genres = textList(item.optJSONArray("genres")).ifEmpty { manga.genres }
        )
    }

    override suspend fun chapters(titleId: String): List<SourceChapter> = withContext(Dispatchers.IO) {
        val slug = requireSlug(titleId)
        val series = getJson("$api/series/$slug").optJSONObject("series") ?: error("$displayName returned no series details.")
        if (isExplicitAdult(series)) {
            throw IllegalArgumentException("This title is marked mature by $displayName and cannot be opened in Shirowa's reader.")
        }
        val publicPath = sourceUrl(series, slug).removePrefix(site)
        val data = getJson("$api/series/$slug/chapters").optJSONArray("data")
            ?: error("$displayName returned no chapter list.")
        buildList {
            for (index in 0 until data.length()) {
                val item = data.optJSONObject(index) ?: continue
                val chapterSlug = item.optString("slug").takeIf { slugPattern.matches(it) } ?: continue
                val number = item.optString("number").toFloatOrNull()
                    ?: item.optInt("number").takeIf { it > 0 }?.toFloat()
                val label = number?.let { "Chapter ${formatNumber(it)}" }
                    ?: "Chapter ${chapterSlug.take(12)}"
                add(SourceChapter(
                    id = "$slug|$chapterSlug",
                    name = label,
                    number = number,
                    pageCount = item.optInt("page_count").takeIf { it > 0 },
                    url = "$site$publicPath/chapter/${item.optString("number").ifBlank { chapterSlug }}"
                ))
            }
        }.sortedByDescending { it.number ?: 0f }
    }

    override suspend fun pages(chapterId: String): List<PageItem> = withContext(Dispatchers.IO) {
        val parts = chapterId.split('|', limit = 2)
        require(parts.size == 2) { "Invalid $displayName chapter identifier." }
        val slug = requireSlug(parts[0])
        val chapterSlug = requireSlug(parts[1])
        val data = getJson("$api/series/$slug/chapters/$chapterSlug").optJSONObject("data")
            ?: error("$displayName returned no chapter data.")
        val chapter = data.optJSONObject("chapter")
        val earlyAccess = chapter?.optString("early_access_until").orEmpty()
        val earlyAccessActive = runCatching {
            earlyAccess.isNotBlank() && java.time.Instant.parse(earlyAccess).isAfter(java.time.Instant.now())
        }.getOrDefault(false)
        val gated = data.optString("access_gate").isNotBlank() || data.optBoolean("is_locked") ||
            chapter?.optBoolean("is_premium") == true || earlyAccessActive
        require(!gated) {
            "This chapter is gated on $displayName. Shirowa does not bypass access controls; use the in-app source reader if you have access."
        }
        val images = chapter?.optJSONArray("pages")
            ?: error("$displayName returned no page list for this chapter.")
        val pages = buildList {
            for (index in 0 until images.length()) {
                val url = images.optJSONObject(index)?.optString("url")?.takeIf { it.isNotBlank() }
                    ?: images.optString(index).takeIf { it.isNotBlank() }
                    ?: continue
                val normalized = SourceParsing.normalizeHttpsUrl(url, site) ?: continue
                add(PageItem(normalized, index, "$site/"))
            }
        }
        require(pages.isNotEmpty()) { "$displayName returned no valid page image URLs." }
        pages
    }

    private fun requireSlug(raw: String): String {
        require(slugPattern.matches(raw)) { "Invalid $displayName identifier." }
        return raw
    }

    private fun sourceUrl(item: JSONObject, slug: String): String {
        val path = item.optString("public_url").takeIf { publicPathPattern.matches(it) }
            ?: "/comics/$slug"
        return "$site$path"
    }

    private fun isExplicitAdult(item: JSONObject): Boolean {
        if (item.optBoolean("is_nsfw") || item.optBoolean("nsfw")) return true
        val values = buildList {
            item.optString("type").takeIf { it.isNotBlank() }?.let(::add)
            addAll(textList(item.optJSONArray("genres")))
        }
        return values.any { adultPattern.containsMatchIn(it) }
    }

    private fun textList(array: JSONArray?): List<String> = buildList {
        if (array == null) return@buildList
        for (index in 0 until array.length()) {
            optText(array.opt(index))?.let(::add)
        }
    }.distinct()

    private fun optText(value: Any?): String? = when (value) {
        is String -> value.trim().takeIf { it.isNotBlank() }
        is JSONObject -> value.optString("name").trim().takeIf { it.isNotBlank() }
        else -> null
    }

    private fun formatNumber(value: Float): String =
        if (value % 1f == 0f) value.toInt().toString() else value.toString()

    private fun getJson(address: String): JSONObject {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Language", SourceReaderPolicy.ACCEPT_LANGUAGE)
            setRequestProperty("Origin", site)
            setRequestProperty("Referer", "$site/")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("$displayName API returned HTTP $code")
            require(body.isNotBlank()) { "$displayName API returned an empty response." }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }
}
