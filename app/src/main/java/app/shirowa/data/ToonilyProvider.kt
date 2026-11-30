package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.concurrent.TimeUnit

/**
 * Toonily (toonily.com) HTML template adapter.
 *
 * Toonily uses a WordPress Madara-like template. This adapter uses the generic HTML parser
 * with Toonily-specific selectors.
 */
class ToonilyProvider : SourceProvider {
    override val id = "toonily"
    override val displayName = "Toonily"

    private val site = "https://toonily.com"
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .build()

    override suspend fun search(query: String, page: Int): List<MangaItem> = withContext(Dispatchers.IO) {
        val encoded = query.replace(" ", "+")
        val url = "$site/search/$encoded/page/$page"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val html = response.body?.string() ?: return@withContext emptyList()
            val doc = Jsoup.parse(html)
            val items = doc.select("div.c-tabs-item__content")
            items.mapNotNull { element ->
                try {
                    val link = element.selectFirst("a.c-tabs-item__title") ?: return@mapNotNull null
                    val href = link.attr("href")
                    val title = link.text().trim()
                    val id = href.substringAfterLast("/").trim()
                    if (id.isBlank() || title.isBlank()) return@mapNotNull null
                    
                    val coverEl = element.selectFirst("img")
                    val coverUrl = coverEl?.attr("data-src")?.takeIf { it.isNotBlank() } 
                        ?: coverEl?.attr("src")?.takeIf { it.isNotBlank() }
                    
                    val sourceUrl = if (href.startsWith("http")) href else "$site$href"
                    
                    MangaItem(
                        id = id,
                        title = title,
                        description = "",
                        coverUrl = coverUrl,
                        sourceId = id,
                        sourceName = displayName,
                        language = "en",
                        sourceUrl = sourceUrl,
                        status = "",
                        authors = emptyList(),
                        genres = emptyList()
                    )
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    override suspend fun details(manga: MangaItem): MangaItem = withContext(Dispatchers.IO) {
        val url = manga.sourceUrl ?: return@withContext manga
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext manga
            val html = response.body?.string() ?: return@withContext manga
            val doc = Jsoup.parse(html)
            
            val coverEl = doc.selectFirst("div.summary_image img")
            val coverUrl = coverEl?.attr("data-src")?.takeIf { it.isNotBlank() } 
                ?: coverEl?.attr("src")?.takeIf { it.isNotBlank() }
            
            val descEl = doc.selectFirst("div.description-summary .summary__content")
            val description = descEl?.text()?.trim() ?: ""
            
            val statusEl = doc.selectFirst("div.post-status div.summary-content")
            val status = statusEl?.text()?.trim() ?: ""
            
            val authorElements = doc.select("div.author-content a")
            val authors = authorElements.map { it.text().trim() }.filter { it.isNotBlank() }
            
            val genreElements = doc.select("div.genres-content a")
            val genres = genreElements.map { it.text().trim() }.filter { it.isNotBlank() }
            
            val altTitleEl = doc.selectFirst("div.alternative-content .summary-content")
            val altTitles = altTitleEl?.text()?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
            
            manga.copy(
                coverUrl = coverUrl ?: manga.coverUrl,
                description = description,
                status = status,
                authors = authors,
                genres = genres,
                altTitles = altTitles
            )
        }
    }

    override suspend fun chapters(titleId: String): List<ChapterItem> = withContext(Dispatchers.IO) {
        // Toonily chapter list is on the manga page
        val mangaUrl = "$site/$titleId"
        val request = Request.Builder().url(mangaUrl).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val html = response.body?.string() ?: return@withContext emptyList()
            val doc = Jsoup.parse(html)
            val chapterLinks = doc.select("li.wp-manga-chapter a")
            chapterLinks.mapNotNull { link ->
                try {
                    val href = link.attr("href")
                    val title = link.text().trim()
                    val id = href.substringAfterLast("/").trim()
                    if (id.isBlank() || title.isBlank()) return@mapNotNull null
                    val chapterUrl = if (href.startsWith("http")) href else "$site$href"
                    val number = extractChapterNumber(title)
                    ChapterItem(
                        id = id,
                        name = title,
                        number = number,
                        language = "en",
                        url = chapterUrl
                    )
                } catch (e: Exception) {
                    null
                }
            }.distinctBy { it.id }.sortedByDescending { it.number ?: 0f }
        }
    }

    override suspend fun pages(chapterId: String): List<PageItem> = withContext(Dispatchers.IO) {
        val url = "$site/$chapterId"
        val request = Request.Builder().url(url).header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val html = response.body?.string() ?: return@withContext emptyList()
            val doc = Jsoup.parse(html)
            val images = doc.select("div.reading-content img, .page-break img, #chapter-content img")
            images.mapIndexed { index, img ->
                val src = img.attr("data-src").takeIf { it.isNotBlank() } 
                    ?: img.attr("src").takeIf { it.isNotBlank() }
                    ?: img.attr("data-lazy-src").takeIf { it.isNotBlank() }
                if (src.isNullOrBlank()) return@mapIndexed null
                PageItem(src, index + 1, referer = site)
            }.filterNotNull()
        }
    }
    
    private fun extractChapterNumber(title: String): Float? {
        // Extract chapter number from titles like "Chapter 123" or "Ch. 123.5"
        val patterns = listOf(
            Regex("(?i)chapter\\s*#?\\s*([0-9]+(?:\\.[0-9]+)?)"),
            Regex("(?i)ch\\.?\\s*#?\\s*([0-9]+(?:\\.[0-9]+)?)"),
            Regex("(?i)episode\\s*#?\\s*([0-9]+(?:\\.[0-9]+)?)"),
            Regex("(?i)ep\\.?\\s*#?\\s*([0-9]+(?:\\.[0-9]+)?)")
        )
        for (pattern in patterns) {
            val match = pattern.find(title)
            match?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { return it }
        }
        return null
    }
}