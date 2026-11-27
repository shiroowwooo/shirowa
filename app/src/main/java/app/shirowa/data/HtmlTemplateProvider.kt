package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Native HTML adapter for common Madara and Themesia/MangaStream-derived templates.
 * It parses server-rendered HTML only; it never embeds or launches a website.
 * Selectors are intentionally centralized so site-specific overrides can be added later.
 */
class HtmlTemplateProvider(private val entry: SourceEntry) : SourceProvider {
    override val id: String = entry.id
    override val displayName: String = entry.name
    private val root = entry.url.trimEnd('/')
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun search(query: String): List<MangaItem> = withContext(Dispatchers.IO) {
        require(query.isNotBlank()) { "Enter a title to search." }
        val encoded = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        val candidates = listOf(
            "$root/?s=$encoded&post_type=wp-manga",
            "$root/search/$encoded/",
            "$root/?s=$encoded"
        ).distinct()
        var lastFailure: Exception? = null
        for (address in candidates) {
            try {
                val doc = getDocument(address)
                val cards = doc.select(
                    ".c-tabs-item__content, .page-item-detail, .manga, .manga-card, .manga-item, .series-card, .list-truyen-item-wrap, .story_item, .bs, .bsx, .utao, .unit, .post-item, .item-thumb, .item"
                )
                val parsed = cards.mapNotNull { card -> parseCard(card) }.distinctBy { it.id }
                if (parsed.isNotEmpty()) return@withContext parsed.take(60)
            } catch (failure: Exception) { lastFailure = failure }
        }
        throw IllegalStateException(
            "${entry.name} did not match the supported Madara/Themesia HTML templates, or the catalog is unavailable.",
            lastFailure
        )
    }

    override suspend fun details(manga: MangaItem): MangaItem = withContext(Dispatchers.IO) {
        val address = manga.sourceUrl ?: manga.id
        val doc = getDocument(address)
        val synopsis = firstText(doc, ".summary__content", ".description-summary", ".description", ".summary", ".entry-content")
        val cover = firstImage(doc, address, ".summary_image img", ".summary_image a img", ".thumb img", ".manga-img img", ".info_image img") ?: manga.coverUrl
        val status = firstText(doc, ".post-status .summary-content", ".status", ".manga-status")
        val authors = doc.select(".author-content a, .author a, .author").map { it.text().trim() }.filter(String::isNotBlank).distinct()
        val genres = doc.select(".genres-content a, .genres a, .manga-genres a").map { it.text().trim() }.filter(String::isNotBlank).distinct()
        manga.copy(description = synopsis.ifBlank { manga.description }, coverUrl = cover, status = status.ifBlank { manga.status }, authors = authors, genres = genres)
    }

    override suspend fun chapters(titleId: String): List<ChapterItem> = withContext(Dispatchers.IO) {
        val doc = getDocument(titleId)
        val links = doc.select(
            ".wp-manga-chapter a, li.wp-manga-chapter a, .chapter-list a, #chapterlist a, .listing-chapters_wrap a, .eplister a, .chapters a, .chapter-item a, .chapter-link, .wp-manga-chapter a[href]"
        )
        links.mapNotNull { link ->
            val href = absolute(link.attr("href"), titleId) ?: return@mapNotNull null
            if (href == titleId || !href.startsWith("https://")) return@mapNotNull null
            val label = link.text().trim().ifBlank { link.attr("title").trim() }.ifBlank { "Chapter" }
            val number = Regex("(?i)(?:chapter|ch\\.?|episode)\\s*([0-9]+(?:\\.[0-9]+)?)").find(label)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            ChapterItem(id = href, name = label, number = number, url = href)
        }.distinctBy { it.id }.sortedWith(compareBy<ChapterItem> { it.number ?: Float.MAX_VALUE }.thenBy { it.name })
    }

    override suspend fun pages(chapterId: String): List<PageItem> = withContext(Dispatchers.IO) {
        val doc = getDocument(chapterId)
        val images = doc.select(
            ".reading-content img, #readerarea img, .container-chapter-reader img, .vung-doc img, .chapter-content img, .reader-area img, .chapter-images img, .page-break img, .reader img"
        )
        val urls = images.mapNotNull { image ->
            val raw = listOf("data-src", "data-lazy-src", "data-original", "data-cfsrc", "data-url", "src")
                .asSequence().map { image.attr(it).trim() }
                .firstOrNull { it.isNotBlank() && !it.startsWith("data:") }
                ?: listOf("data-srcset", "data-lazy-srcset", "srcset").asSequence()
                    .map { image.attr(it).substringBefore(',').trim().substringBefore(' ').trim() }
                    .firstOrNull { it.isNotBlank() && !it.startsWith("data:") }
                ?: return@mapNotNull null
            absolute(raw, chapterId)?.takeIf { it.startsWith("https://") && !it.contains("placeholder", true) }
        }.distinct()
        require(urls.isNotEmpty()) { "No chapter images were found. The source may use a different reader template or require authorization." }
        urls.mapIndexed { index, url -> PageItem(url, index, chapterId) }
    }

    private fun parseCard(card: Element): MangaItem? {
        val anchor = card.selectFirst(".post-title a, .manga-name a, .series-title a, .manga-title a, .bsx a, .item-title a, h3 a, h4 a, a[href]") ?: return null
        val url = absolute(anchor.attr("href"), root) ?: return null
        if (!url.startsWith("https://")) return null
        val title = anchor.text().trim().ifBlank { anchor.attr("title").trim() }
        if (title.isBlank()) return null
        val image = firstImage(card, root, "img")
        val summary = firstText(card, ".summary", ".excerpt", ".post-content_item", ".chapter-item")
        return MangaItem(
            id = url, title = title, description = summary, coverUrl = image,
            sourceId = id, sourceName = displayName, sourceUrl = url
        )
    }

    private fun getDocument(address: String): Document {
        val uri = URI(address)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()) { "Only HTTPS source pages are supported." }
        val request = Request.Builder().url(address).header("User-Agent", "Shirowa/1.6 (Android; native catalog parser)")
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "en-US,en;q=0.8").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("${entry.name} returned HTTP ${response.code}.")
            require(response.request.url.isHttps) { "${entry.name} redirected to a non-HTTPS page." }
            val body = response.body?.string().orEmpty()
            require(body.isNotBlank()) { "${entry.name} returned an empty page." }
            return Jsoup.parse(body, response.request.url.toString())
        }
    }

    private fun firstText(doc: Element, vararg selectors: String): String =
        selectors.asSequence().mapNotNull { doc.selectFirst(it)?.text()?.trim() }.firstOrNull(String::isNotBlank).orEmpty()

    private fun firstImage(node: Element, base: String, vararg selectors: String): String? = selectors.asSequence()
        .mapNotNull { selector -> node.selectFirst(selector)?.let { image ->
            listOf("data-src", "data-lazy-src", "data-original", "data-cfsrc", "data-url", "src").asSequence()
                .map { image.attr(it).trim() }.firstOrNull(String::isNotBlank)?.let { absolute(it, base) }
        } }.firstOrNull { it?.startsWith("https://") == true }

    private fun absolute(raw: String, base: String): String? = runCatching {
        val resolved = URI(base).resolve(raw.trim()).normalize()
        if (resolved.scheme.equals("https", true) && resolved.host != null) resolved.toString() else null
    }.getOrNull()
}

/** Registry only advertises native parsers for non-official community/group catalogs. */
object SourceProviderRegistry {
    fun providers(entries: List<SourceEntry> = SourceDirectory.entries): List<SourceProvider> = buildList {
        add(MangaDexProvider())
        entries.filter {
            it.mode == SourceMode.NATIVE_PARSER && it.canSearch
        }.forEach { entry -> add(HtmlTemplateProvider(entry)) }
    }.distinctBy { it.id }
}
