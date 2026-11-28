package app.shirowa.data

import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** Where the visible feed came from; shown in the UI so fallbacks are never disguised as live data. */
enum class RecommendationOrigin { LIVE, SEARCH_FALLBACK, CURATED }

data class RecommendedFeed(
    val items: List<MangaItem>,
    val origin: RecommendationOrigin,
    val note: String? = null
)

/** Small in-memory cache: switching sources back and forth should not re-fetch the same feed. */
object SourceRecommendationCache {
    private data class Entry(val feed: RecommendedFeed, val fetchedAt: Long)

    const val TTL_MS: Long = 10 * 60 * 1000L
    private val entries = ConcurrentHashMap<String, Entry>()

    fun get(sourceId: String, now: Long = System.currentTimeMillis()): RecommendedFeed? {
        val cached = entries[sourceId] ?: return null
        if (now - cached.fetchedAt !in 0..TTL_MS) {
            entries.remove(sourceId, cached)
            return null
        }
        return cached.feed.takeIf { it.items.isNotEmpty() }
    }

    fun put(sourceId: String, feed: RecommendedFeed, now: Long = System.currentTimeMillis()) {
        if (feed.items.isEmpty()) return
        entries[sourceId] = Entry(feed, now)
    }

    fun invalidate(sourceId: String) {
        entries.remove(sourceId)
    }

    fun clear() = entries.clear()
}

/**
 * Pure, JVM-testable rules for the Recommended Manhwa landing feed.
 *
 * Every registered source gets a curated list that points at that source's own
 * search page. Curated cards never invent a series ID: they open the source inside
 * Shirowa's embedded reader, so no source can open to a blank screen.
 */
object SourceRecommendationPolicy {
    const val FEED_LIMIT = 40

    private data class CuratedTitle(val title: String, val slug: String, val genre: String)

    private val curatedTitles = listOf(
        CuratedTitle("Solo Leveling", "solo-leveling", "Action"),
        CuratedTitle("The Beginning After the End", "the-beginning-after-the-end", "Fantasy"),
        CuratedTitle("Tower of God", "tower-of-god", "Adventure"),
        CuratedTitle("Omniscient Reader's Viewpoint", "omniscient-readers-viewpoint", "Fantasy"),
        CuratedTitle("Second Life Ranker", "second-life-ranker", "Action"),
        CuratedTitle("The Player Who Can't Level Up", "the-player-who-cant-level-up", "Comedy"),
        CuratedTitle("Nano Machine", "nano-machine", "Martial Arts"),
        CuratedTitle("Lookism", "lookism", "Drama"),
        CuratedTitle("Reaper", "reaper", "Action"),
        CuratedTitle("The World After the Fall", "the-world-after-the-fall", "Fantasy"),
        CuratedTitle("A Returner's Magic Should Be Special", "a-returners-magic-should-be-special", "Fantasy"),
        CuratedTitle("The Hollow", "the-hollow", "Supernatural")
    )

    val searchSeed: String get() = curatedTitles.first().title

    fun curatedFor(entry: SourceEntry): List<MangaItem> = curatedTitles.map { title ->
        MangaItem(
            id = "curated:${entry.id}:${title.slug}",
            title = title.title,
            description = "Curated recommendation · ${title.genre}",
            coverUrl = null,
            sourceId = entry.id,
            sourceName = entry.name,
            sourceUrl = sourceSearchUrl(entry, title.title),
            status = null,
            genres = listOf(title.genre),
            isCuratedFallback = true
        )
    }

    fun curatedNote(entry: SourceEntry): String =
        "${entry.name}'s popular feed is unavailable. Showing curated titles; tap to open them inside Shirowa."

    fun searchFallbackNote(): String =
        "Popular feed unavailable; showing search results for $searchSeed."

    /** Only keep items that resolve to an HTTPS URL on this source's own host. */
    fun validate(items: List<MangaItem>, entry: SourceEntry): List<MangaItem> = items.asSequence()
        .filter { it.title.isNotBlank() }
        .map { item ->
            val url = SourceReaderPolicy.inAppUrl(item.sourceUrl, entry.url)
            if (url == null) null else item.copy(
                sourceUrl = url,
                sourceId = entry.id,
                sourceName = entry.name,
                isCuratedFallback = false
            )
        }
        .filterNotNull()
        .distinctBy { it.sourceUrl }
        .take(FEED_LIMIT)
        .toList()

    /** Curated cards lead to the source's own search page, never to an invented series ID. */
    fun sourceSearchUrl(entry: SourceEntry, title: String): String {
        val root = entry.url.trimEnd('/')
        val encoded = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        val host = runCatching { URI(root).host?.lowercase()?.removePrefix("www.") }.getOrNull() ?: return root
        val path = when {
            "mangadex.org" in host -> "/search?q=$encoded"
            "asurascans.com" in host -> "/?s=$encoded"
            "webtoons.com" in host -> "/en/search?keyword=$encoded"
            "tapas.io" in host -> "/search?query=$encoded"
            "mangaupdates.com" in host -> "/series/search.html?search=$encoded"
            "anilist.co" in host -> "/search/manga/$encoded"
            "myanimelist.net" in host -> "/manga.php?q=$encoded"
            "kitsu.io" in host -> "/manga?text=$encoded"
            "novelupdates.com" in host -> "/?s=$encoded"
            else -> "/?s=$encoded&post_type=wp-manga"
        }
        return SourceParsing.normalizeHttpsUrl(root + path, root)
            ?.takeIf { URI(it).host?.lowercase()?.removePrefix("www.") == host }
            ?: root
    }
}
