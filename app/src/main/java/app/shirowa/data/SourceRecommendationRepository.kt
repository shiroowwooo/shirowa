package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Produces a non-empty Recommended Manhwa feed for every registered source.
 *
 * Order of attempts: the adapter's own popular/trending endpoint, one canonical
 * popular-title search, then the curated list from [SourceRecommendationPolicy].
 */
object SourceRecommendationRepository {
    private const val FEED_TIMEOUT_MS = 12_000L

    suspend fun load(
        entry: SourceEntry,
        provider: SourceProvider?,
        forceRefresh: Boolean = false
    ): RecommendedFeed = withContext(Dispatchers.IO) {
        if (!forceRefresh) SourceRecommendationCache.get(entry.id)?.let { return@withContext it }

        // A slow or blocking source must not leave the user staring at a spinner;
        // time out and fall back to search/curated cards instead.
        val live = withTimeoutOrNull(FEED_TIMEOUT_MS) {
            runCatching { provider?.recommended().orEmpty() }.getOrDefault(emptyList())
        }.orEmpty().let { SourceRecommendationPolicy.validate(it, entry) }
        if (live.isNotEmpty()) {
            return@withContext store(entry, RecommendedFeed(live, RecommendationOrigin.LIVE))
        }

        if (provider != null) {
            val query = withTimeoutOrNull(FEED_TIMEOUT_MS) {
                runCatching { provider.search(SourceRecommendationPolicy.searchSeed) }.getOrDefault(emptyList())
            }.orEmpty().let { SourceRecommendationPolicy.validate(it, entry) }
            if (query.isNotEmpty()) {
                return@withContext store(
                    entry,
                    RecommendedFeed(
                        query,
                        RecommendationOrigin.SEARCH_FALLBACK,
                        SourceRecommendationPolicy.searchFallbackNote()
                    )
                )
            }
        }

        store(
            entry,
            RecommendedFeed(
                SourceRecommendationPolicy.curatedFor(entry),
                RecommendationOrigin.CURATED,
                SourceRecommendationPolicy.curatedNote(entry)
            )
        )
    }

    private fun store(entry: SourceEntry, feed: RecommendedFeed): RecommendedFeed {
        SourceRecommendationCache.put(entry.id, feed)
        return feed
    }
}
