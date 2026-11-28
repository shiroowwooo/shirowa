package app.shirowa.data

import java.net.URI

/** Small, deterministic helpers shared by native HTML source adapters. */
object SourceParsing {
    fun normalizeHttpsUrl(raw: String?, base: String): String? = runCatching {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("data:", true) } ?: return null
        val resolved = URI(base).resolve(value).normalize()
        val scheme = resolved.scheme ?: return null
        val host = resolved.host ?: return null
        if (!scheme.equals("https", true) || host.isBlank() || resolved.userInfo != null) return null
        resolved.toASCIIString()
    }.getOrNull()

    fun chapterNumber(label: String): Float? = runCatching {
        Regex("(?i)(?:chapter|ch\\.?|episode|ep\\.?|vol(?:ume)?\\.?\\s*\\d*\\s*[-:]?\\s*chapter)\\s*#?\\s*([0-9]+(?:\\.[0-9]+)?)")
            .find(label)?.groupValues?.getOrNull(1)?.toFloatOrNull()
    }.getOrNull()

    /**
     * Picks the largest declared srcset candidate. Many themes list small images last,
     * so choosing the final entry silently downloads thumbnails instead of pages.
     */
    fun bestSrcsetCandidate(value: String): String? = value.split(',')
        .map { it.trim() }
        .mapNotNull { candidate ->
            val parts = candidate.split(Regex("\\s+"), limit = 2)
            val url = parts.firstOrNull()?.takeIf { it.isNotBlank() && !it.startsWith("data:", true) }
                ?: return@mapNotNull null
            val descriptor = parts.getOrNull(1)?.trim()?.removeSuffix("w")?.removeSuffix("x")?.toFloatOrNull() ?: 0f
            url to descriptor
        }
        .maxByOrNull { it.second }?.first

    fun looksLikeChapterLabel(value: String): Boolean =
        Regex("(?i)\\b(chapter|ch\\.?|episode|ep\\.?)\\s*#?\\d+").containsMatchIn(value)
}
