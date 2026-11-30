package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Resilient native HTML adapter for common WordPress Madara, Themesia/MangaStream,
 * and similar server-rendered templates. A shared parser is not proof that every
 * host is compatible; source promotion still requires real end-to-end verification.
 */
class HtmlTemplateProvider(private val entry: SourceEntry) : SourceProvider {
    override val id: String = entry.id
    override val displayName: String = entry.name
    private val root = entry.url.trimEnd('/')
    private val rootHost = runCatching { URI(root).host?.lowercase() }.getOrNull()
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val cardSelector =
        ".c-tabs-item__content, .page-item-detail, .manga, .manga-card, .manga-item, .series-card, .list-truyen-item-wrap, .story_item, .bs, .bsx, .utao, .unit, .post-item, .item-thumb, .item, .search-item, .book-item, .series-item"

    override suspend fun search(query: String, page: Int): List<MangaItem> = withContext(Dispatchers.IO) {
        require(query.isNotBlank()) { "Enter a title to search." }
        val encoded = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        val safePage = page.coerceAtLeast(1)
        val pageSuffix = if (safePage > 1) "&paged=$safePage" else ""
        val candidates = listOf(
            "$root/?s=$encoded&post_type=wp-manga$pageSuffix",
            "$root/?s=$encoded$pageSuffix",
            "$root/search/$encoded/".let { if (safePage > 1) "$root/search/$encoded/page/$safePage/" else it },
            "$root/?s=$encoded&post_type=post$pageSuffix"
        ).distinct()
        var lastFailure: Exception? = null
        for (address in candidates) {
            try {
                val parsed = parseCards(getDocument(address, root))
                if (parsed.isNotEmpty()) return@withContext parsed.take(60)
            } catch (failure: Exception) {
                lastFailure = failure
            }
        }
        throw IllegalStateException(
            "${entry.name} could not return searchable catalog results. The site may be unavailable or use an unsupported template.",
            lastFailure
        )
    }

    /** Common server-rendered popular/trending paths across Madara and MangaStream themes. */
    override suspend fun recommended(page: Int): List<MangaItem> = withContext(Dispatchers.IO) {
        val paths = listOf(
            "/manga/?order=popular", "/manga/?order=views", "/manga-page/?order=popular",
            "/mangas/?order=popular", "/series/?order=popular", "/?order=popular",
            "/popular/", "/top-rated/"
        )
        var lastFailure: Exception? = null
        for (path in paths) {
            try {
                val parsed = parseCards(getDocument(root + path, root))
                if (parsed.isNotEmpty()) return@withContext parsed.take(40)
            } catch (failure: Exception) {
                lastFailure = failure
            }
        }
        throw IllegalStateException("${entry.name} has no readable popular/trending feed.", lastFailure)
    }

    private fun parseCards(doc: Document): List<MangaItem> {
        val parsed = doc.select(cardSelector).mapNotNull(::parseCard).distinctBy { it.id }
        if (parsed.isNotEmpty()) return parsed
        // Fallback for templates whose result cards do not use known wrapper classes.
        return doc.select("a[href]")
            .filter { anchor ->
                val label = anchor.text().trim().ifBlank { anchor.attr("title").trim() }
                label.length >= 2 && anchor.selectFirst("img") != null
            }
            .mapNotNull { anchor -> parseCard(anchor.parent() ?: anchor) }
            .distinctBy { it.id }
    }

    override suspend fun details(manga: MangaItem): MangaItem = withContext(Dispatchers.IO) {
        val address = SourceParsing.normalizeHttpsUrl(manga.sourceUrl ?: manga.id, root)
            ?: throw IllegalArgumentException("Invalid manga detail URL.")
        val doc = getDocument(address, root)
        val synopsis = firstText(doc, ".summary__content", ".description-summary", ".description", ".summary", ".entry-content", ".manga-summary")
        val cover = firstImage(doc, address, ".summary_image img", ".summary_image a img", ".thumb img", ".manga-img img", ".info_image img", ".book-cover img") ?: manga.coverUrl
        val status = firstText(doc, ".post-status .summary-content", ".status", ".manga-status", ".post-status")
        val authors = doc.select(".author-content a, .author a, .author, .manga-author a").map { it.text().trim() }.filter(String::isNotBlank).distinct()
        val genres = doc.select(".genres-content a, .genres a, .manga-genres a, .genre a").map { it.text().trim() }.filter(String::isNotBlank).distinct()
        manga.copy(
            title = firstText(doc, ".post-title h1", ".entry-title", "h1") .ifBlank { manga.title },
            description = synopsis.ifBlank { manga.description },
            coverUrl = cover,
            status = status.ifBlank { manga.status },
            authors = authors.ifEmpty { manga.authors },
            genres = genres.ifEmpty { manga.genres }
        )
    }

    override suspend fun chapters(titleId: String): List<ChapterItem> = withContext(Dispatchers.IO) {
        val address = SourceParsing.normalizeHttpsUrl(titleId, root)
            ?: throw IllegalArgumentException("Invalid manga URL for chapter lookup.")
        val doc = getDocument(address, root)
        val selectors = listOf(
            ".wp-manga-chapter a", "li.wp-manga-chapter a", ".chapter-list a", "#chapterlist a",
            ".listing-chapters_wrap a", ".eplister a", ".chapters a", ".chapter-item a",
            ".chapter-link", ".chapter-list-item a", ".wp-manga-chapter a[href]",
            ".list-chapter a", ".chapter-listing a", ".episode-list a", ".episodes a",
            ".chapter a", "a.chapter", "a[href*=/chapter]", "a[href*=/episode]"
        )
        val candidates = selectors.flatMap { selector -> runCatching { doc.select(selector).toList() }.getOrDefault(emptyList()) }
        val parsed = candidates.mapNotNull { link -> parseChapterLink(link, address) }
            .distinctBy { it.id }
        // Some themes put the chapter href on a data attribute or wrapper instead of an anchor.
        val dataLinks = doc.select("[data-chapter-url], [data-href], [data-url]").mapNotNull { element ->
            val raw = sequenceOf("data-chapter-url", "data-href", "data-url").map { element.attr(it) }.firstOrNull { it.isNotBlank() }
            val label = element.text().trim().ifBlank { element.attr("title").trim() }
            val url = SourceParsing.normalizeHttpsUrl(raw, address) ?: return@mapNotNull null
            if (!sameSourceHost(url) || url == address) return@mapNotNull null
            val context = "${element.attr("class")} ${element.attr("id")} $label $url"
            if (!SourceParsing.looksLikeChapterLabel(label) &&
                !context.contains("chapter", true) && !context.contains("episode", true)) return@mapNotNull null
            ChapterItem(url, label.ifBlank { "Chapter" }, SourceParsing.chapterNumber(label), url = url)
        }
        (parsed + dataLinks).distinctBy { it.id }
            .sortedWith(compareBy<ChapterItem> { it.number ?: Float.MAX_VALUE }.thenBy { it.name.lowercase() })
    }

    override suspend fun pages(chapterId: String): List<PageItem> = withContext(Dispatchers.IO) {
        val address = SourceParsing.normalizeHttpsUrl(chapterId, root)
            ?: throw IllegalArgumentException("Invalid chapter URL.")
        val doc = getDocument(address, root)
        val imageSelectors = listOf(
            ".reading-content img", "#readerarea img", ".container-chapter-reader img", ".vung-doc img",
            ".chapter-content img", ".reader-area img", ".chapter-images img", ".page-break img",
            ".reader img", ".reading-detail img", ".chapter-container img", ".comic-page img",
            "#chapter_imgs img", ".wp-manga-chapter-img", "picture source[srcset]", "source[srcset]", "img[data-src]"
        )
        val images = imageSelectors.flatMap { selector -> runCatching { doc.select(selector).toList() }.getOrDefault(emptyList()) }
            .distinctBy { it.outerHtml() }
        val urls = images.mapNotNull { image -> imageUrl(image, address) }.distinct()
        val scriptUrls = if (urls.isEmpty()) extractImageUrlsFromScripts(doc, address) else emptyList()
        val finalUrls = (urls + scriptUrls).distinct()
        finalUrls.mapIndexed { index, url -> PageItem(url, index, address) }
    }

    private fun parseChapterLink(link: Element, titleUrl: String): ChapterItem? {
        val raw = sequenceOf("href", "data-href", "data-url", "data-chapter-url").map { link.attr(it).trim() }.firstOrNull(String::isNotBlank)
            ?: return null
        val url = SourceParsing.normalizeHttpsUrl(raw, titleUrl) ?: return null
        if (url == titleUrl || !sameSourceHost(url)) return null
        val label = link.text().trim().ifBlank { link.attr("title").trim() }
            .ifBlank { link.attr("aria-label").trim() }
        if (label.isBlank() && !url.contains("chapter", true) && !url.contains("episode", true)) return null
        val safeLabel = label.ifBlank { url.substringAfterLast('/').ifBlank { "Chapter" } }
        return ChapterItem(url, safeLabel.take(160), SourceParsing.chapterNumber(safeLabel), url = url)
    }

    private fun imageUrl(image: Element, base: String): String? {
        val raw = sequenceOf(
            "data-src", "data-lazy-src", "data-original", "data-cfsrc", "data-url",
            "data-echo", "data-lazy", "src"
        ).map { image.attr(it).trim() }.firstOrNull { it.isNotBlank() && !it.startsWith("data:", true) }
            ?: sequenceOf("data-srcset", "data-lazy-srcset", "srcset")
                .mapNotNull { SourceParsing.bestSrcsetCandidate(image.attr(it)) }
                .firstOrNull()
            ?: return null
        return SourceParsing.normalizeHttpsUrl(raw, base)?.takeIf {
            !it.contains("placeholder", true) && !it.contains("spacer", true) && !it.endsWith(".svg", true)
        }
    }

    private fun extractImageUrlsFromScripts(doc: Document, base: String): List<String> {
        val pattern = Regex("""https?:\\?/\\?/[^"'\\s<>]+?\.(?:jpe?g|png|webp)(?:\?[^"'\\s<>]*)?""", RegexOption.IGNORE_CASE)
        return doc.select("script:not([src])").flatMap { script ->
            val decoded = Parser.unescapeEntities(script.data().ifBlank { script.html() }, false)
            pattern.findAll(decoded).mapNotNull { match ->
                val raw = match.value.replace("\\\\/", "/").replace("\\/", "/")
                SourceParsing.normalizeHttpsUrl(raw, base)
            }.toList()
        }.distinct().take(300)
    }

    private fun parseCard(card: Element): MangaItem? {
        val anchor = card.selectFirst(".post-title a, .manga-name a, .series-title a, .manga-title a, .bsx a, .item-title a, h3 a, h4 a, a[href]") ?: return null
        val url = SourceParsing.normalizeHttpsUrl(anchor.attr("href"), root) ?: return null
        if (!sameSourceHost(url)) return null
        val title = anchor.text().trim().ifBlank { anchor.attr("title").trim() }
        if (title.isBlank()) return null
        // Resolve relative cover paths against the card's own detail URL, not the site root.
        val image = firstImage(card, url, "img")
        val summary = firstText(card, ".summary", ".excerpt", ".post-content_item", ".chapter-item")
        return MangaItem(url, title, summary, image, id, displayName, sourceUrl = url)
    }

    private fun getDocument(address: String, referer: String? = null): Document {
        val normalized = SourceParsing.normalizeHttpsUrl(address, root)
            ?: throw IllegalArgumentException("Only valid HTTPS source URLs are supported.")
        var lastFailure: Exception? = null
        repeat(3) { attempt ->
            try {
                val request = Request.Builder().url(normalized)
                    .header("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", SourceReaderPolicy.ACCEPT_LANGUAGE)
                    .header("Cache-Control", "no-cache")
                    .apply { referer?.let { header("Referer", it) } }
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.code == 429 || response.code in 500..599) {
                        val retryAfter = response.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 4) ?: (attempt + 1L)
                        if (attempt < 2) {
                            Thread.sleep(retryAfter * 1000L)
                            return@use
                        }
                    }
                    if (!response.isSuccessful) throw IllegalStateException("${entry.name} returned HTTP ${response.code}.")
                    if (!response.request.url.isHttps) throw IllegalStateException("${entry.name} redirected to a non-HTTPS page.")
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) throw IllegalStateException("${entry.name} returned an empty response.")
                    return Jsoup.parse(body, response.request.url.toString())
                }
            } catch (failure: Exception) {
                lastFailure = failure
                if (attempt < 2) Thread.sleep((attempt + 1L) * 350L)
            }
        }
        throw IllegalStateException("${entry.name} could not fetch this page after safe retries.", lastFailure)
    }

    private fun sameSourceHost(address: String): Boolean {
        val host = runCatching { URI(address).host?.lowercase() }.getOrNull() ?: return false
        val canonicalRoot = rootHost?.removePrefix("www.") ?: return false
        val canonicalHost = host.removePrefix("www.")
        return canonicalHost == canonicalRoot || canonicalHost.endsWith(".$canonicalRoot")
    }

    private fun firstText(node: Element, vararg selectors: String): String = selectors.asSequence()
        .mapNotNull { selector -> runCatching { node.selectFirst(selector)?.text()?.trim() }.getOrNull() }
        .firstOrNull(String::isNotBlank).orEmpty()

    private fun firstImage(node: Element, base: String, vararg selectors: String): String? = selectors.asSequence()
        .mapNotNull { selector -> runCatching { node.selectFirst(selector)?.let { imageUrl(it, base) } }.getOrNull() }
        .firstOrNull()
}

/** Registry only advertises native parsers for non-official community/group catalogs. */
object SourceProviderRegistry {
    fun providers(entries: List<SourceEntry> = SourceDirectory.entries): List<SourceProvider> = buildList {
        add(MangaDexProvider())
        if (entries.any { it.id == "asura-scans" }) add(AsuraComicsProvider())
        if (entries.any { it.id == "comick" }) add(ComicKProvider())
        if (entries.any { it.id == "mangafire" }) add(MangaFireProvider())
        if (entries.any { it.id == "weebcentral" }) add(WeebCentralProvider())
        if (entries.any { it.id == "toonily" }) add(ToonilyProvider())
        if (entries.any { it.id == "flamecomics" }) add(FlameComicsProvider())
        if (entries.any { it.id == "reaperscans" }) add(ReaperScansProvider())
        if (entries.any { it.id == "luminousscans" }) add(LuminousScansProvider())
        if (entries.any { it.id == "voidscans" }) add(VoidScansProvider())
        if (entries.any { it.id == "manhuaplus" }) add(ManhuaPlusProvider())
        entries.filter { it.mode == SourceMode.NATIVE_PARSER && it.canSearch }
            .forEach { entry -> add(HtmlTemplateProvider(entry)) }
    }.distinctBy { it.id }
}
