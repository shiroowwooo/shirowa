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

    fun bestSrcsetCandidate(value: String): String? = value.split(',')
        .map { it.trim().substringBefore(' ').trim() }
        .lastOrNull { it.isNotBlank() && !it.startsWith("data:", true) }

    fun looksLikeChapterLabel(value: String): Boolean =
        Regex("(?i)\\b(chapter|ch\\.?|episode|ep\\.?)\\s*#?\\d+").containsMatchIn(value)
}
