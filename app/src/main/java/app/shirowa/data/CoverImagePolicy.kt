package app.shirowa.data

import java.net.URI

/**
 * Deterministic cover/icon URL rules shared by the native UI.
 *
 * Nothing here fetches content: it only normalizes provider-supplied URLs and adds
 * safe, well-known candidates so the image composable can retry before showing a
 * local letter placeholder. No cover URL is invented for a series that the source
 * did not identify.
 */
object CoverImagePolicy {
    private val mangadexSize = Regex("""^(https://uploads\.mangadex\.org/covers/[^/]+/[^/]+)\.\d+\.jpg$""")

    fun normalize(raw: String?, base: String?): String? =
        raw?.takeIf { it.isNotBlank() }?.let { SourceParsing.normalizeHttpsUrl(it, base ?: "https://mangadex.org/") }

    /** True for an app-local cover file (imported page / downloaded chapter page). */
    fun isLocalFile(raw: String?): Boolean {
        val value = raw?.trim().orEmpty()
        return value.startsWith("/") || value.startsWith("file://", ignoreCase = true)
    }

    /** Prefer a larger MangaDex thumbnail, but keep the adapter's URL as the final fallback. */
    fun mangaCandidates(raw: String?, sourceUrl: String?): List<String> {
        // Local covers (imported pages, downloaded chapters) are not remote; pass through untouched.
        if (isLocalFile(raw)) return listOf(raw!!.trim().removePrefix("file://").let { "file://$it" })
        val normalized = normalize(raw, sourceUrl) ?: return emptyList()
        val expanded = mangadexSize.matchEntire(normalized)?.let { match ->
            listOf("${match.groupValues[1]}.512.jpg", "${match.groupValues[1]}.256.jpg")
        }.orEmpty()
        return (expanded + normalized).distinct()
    }

    /** Source avatars use the site's own favicon; a local letter is shown if none load. */
    fun sourceIconCandidates(entry: SourceEntry): List<String> {
        val root = normalize(entry.url, null)?.let { URI(it).resolve("/").toString().trimEnd('/') + "/" }
            ?: return emptyList()
        return listOf("${root}favicon.ico", "${root}favicon.png", "${root}apple-touch-icon.png").distinct()
    }

    fun initial(label: String): String = label.trim().take(1).uppercase().ifBlank { "?" }
}
