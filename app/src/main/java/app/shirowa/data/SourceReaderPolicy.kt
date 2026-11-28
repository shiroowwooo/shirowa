package app.shirowa.data

import java.net.URI

/**
 * Pure policy for the native, in-app chapter reader.
 *
 * It deliberately has no Android dependencies so routing and URL rules can be
 * exercised by the JVM smoke suite. There is no external-browser or WebView
 * branch: a chapter is either handed to Shirowa's native page reader or shown
 * as unavailable with a clear reason.
 */
object SourceReaderPolicy {
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36 Shirowa/1.9"
    const val IMAGE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    const val ACCEPT_LANGUAGE = "en-US,en;q=0.9"
    const val IMAGE_ACCEPT = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

    /** Reader selection for one chapter on a native adapter. */
    enum class Mode { NATIVE, NONE }

    /**
     * Native reading requires a registered adapter with both chapter-list and
     * chapter-page capability, and an HTTPS chapter URL on the configured host.
     * Catalog-only sources are never opened in an embedded or external browser.
     */
    fun mode(
        entry: SourceEntry?,
        providerAvailable: Boolean,
        chapterUrl: String?,
        sourceUrl: String?
    ): Mode {
        val safeUrl = inAppUrl(chapterUrl, sourceUrl) ?: return Mode.NONE
        if (!providerAvailable || safeUrl.isBlank()) return Mode.NONE
        if (entry == null || entry.mode == SourceMode.UNAVAILABLE) return Mode.NONE
        if (SourceCapability.CHAPTER_LIST !in entry.capabilities) return Mode.NONE
        if (SourceCapability.CHAPTER_PAGES !in entry.capabilities) return Mode.NONE
        return Mode.NATIVE
    }

    /**
     * Returns a normalized HTTPS chapter URL that may be resolved by a native
     * adapter. Navigation is restricted to the configured source host (or its
     * subdomains), which prevents a hijacked chapter link from redirecting the
     * reader to an unrelated site.
     */
    fun inAppUrl(chapterUrl: String?, sourceUrl: String?): String? {
        val source = normalize(sourceUrl) ?: return null
        val raw = chapterUrl?.trim().takeUnless { it.isNullOrBlank() } ?: return null
        val parsed = runCatching { URI(raw) }.getOrNull()
        // A relative href is resolved against the configured source, never against a
        // scheme supplied by the page (javascript:, intent:, file: are rejected).
        val candidate = runCatching {
            if (parsed?.scheme == null) URI(source).resolve(raw).toString() else raw
        }.getOrNull() ?: return null
        val url = normalize(candidate) ?: return null
        val urlHost = URI(url).host?.lowercase()?.removePrefix("www.") ?: return null
        val sourceHost = URI(source).host?.lowercase()?.removePrefix("www.") ?: return null
        if (urlHost != sourceHost && !urlHost.endsWith(".$sourceHost")) return null
        return url
    }

    /** Schemes that must never be handed to a reader or an external intent. */
    fun isBlockedUrl(raw: String?): Boolean {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return true
        val scheme = runCatching { URI(value).scheme?.lowercase() }.getOrNull() ?: return true
        return scheme !in setOf("https", "http")
    }

    private fun normalize(raw: String?): String? = runCatching {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = URI(value)
        if (!"https".equals(uri.scheme, ignoreCase = true)) return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (uri.userInfo != null) return null
        uri.normalize().toASCIIString()
    }.getOrNull()
}
