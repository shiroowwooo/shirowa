package app.shirowa.data

import java.net.URI

fun main() {
    // Every configured source, including catalog-only and official entries, gets a non-empty feed.
    check(SourceDirectory.entries.isNotEmpty())
    SourceDirectory.entries.forEach { entry ->
        val feed = SourceRecommendationPolicy.curatedFor(entry)
        check(feed.isNotEmpty()) { "No curated recommendations for ${entry.id}" }
        check(feed.all { it.isCuratedFallback }) { "Curated flag missing for ${entry.id}" }
        check(feed.distinctBy { it.id }.size == feed.size) { "Duplicate curated IDs for ${entry.id}" }
        feed.forEach { item ->
            val url = SourceReaderPolicy.inAppUrl(item.sourceUrl, entry.url)
            check(url != null) { "Unsafe curated URL for ${entry.id}: ${item.sourceUrl}" }
            check(URI(url!!).scheme.equals("https", true))
            check(item.title.isNotBlank())
        }
    }

    val entry = SourceEntry(
        "test-source", "Test Source", "https://manga.example.org/", SourceCategory.COMMUNITY,
        SourceMode.NATIVE_PARSER
    )
    val valid = MangaItem("a", "Valid", "", "https://cdn.example.org/a.jpg", "wrong-id", "Wrong", sourceUrl = "https://manga.example.org/title/a")
    val crossHost = valid.copy(id = "b", title = "Cross host", sourceUrl = "https://evil.test/title/b")
    val insecure = valid.copy(id = "c", title = "Insecure", sourceUrl = "http://manga.example.org/title/c")
    val duplicate = valid.copy(id = "d", title = "Duplicate")
    val cleaned = SourceRecommendationPolicy.validate(listOf(valid, crossHost, insecure, duplicate), entry)
    check(cleaned.size == 1) { "Validation kept ${cleaned.size} items" }
    check(cleaned.single().sourceId == entry.id && cleaned.single().sourceName == entry.name)
    check(!cleaned.single().isCuratedFallback)
    check(cleaned.single().sourceUrl == "https://manga.example.org/title/a")

    val many = (1..60).map { index -> valid.copy(id = "$index", sourceUrl = "https://manga.example.org/title/$index") }
    check(SourceRecommendationPolicy.validate(many, entry).size == SourceRecommendationPolicy.FEED_LIMIT)

    check(SourceRecommendationPolicy.sourceSearchUrl(entry, "Solo Leveling").contains("post_type=wp-manga"))
    check(
        SourceRecommendationPolicy.sourceSearchUrl(
            entry.copy(url = "https://mangadex.org/"), "Solo Leveling"
        ) == "https://mangadex.org/search?q=Solo%20Leveling"
    )
    check(
        SourceRecommendationPolicy.sourceSearchUrl(
            entry.copy(url = "https://asurascans.com/"), "Solo Leveling"
        ) == "https://asurascans.com/?s=Solo%20Leveling"
    )

    SourceRecommendationCache.clear()
    val live = RecommendedFeed(listOf(valid), RecommendationOrigin.LIVE)
    check(SourceRecommendationCache.get(entry.id) == null)
    SourceRecommendationCache.put(entry.id, live, now = 1_000L)
    check(SourceRecommendationCache.get(entry.id, now = 2_000L) === live)
    check(SourceRecommendationCache.get(entry.id, now = 1_000L + SourceRecommendationCache.TTL_MS + 1L) == null)
    SourceRecommendationCache.put(entry.id, live, now = 1_000L)
    SourceRecommendationCache.invalidate(entry.id)
    check(SourceRecommendationCache.get(entry.id, now = 2_000L) == null)
    SourceRecommendationCache.put(entry.id, RecommendedFeed(emptyList(), RecommendationOrigin.LIVE), now = 3_000L)
    check(SourceRecommendationCache.get(entry.id, now = 4_000L) == null)

    println("Source recommendation policy smoke checks passed (${SourceDirectory.entries.size} sources).")
}
