package app.shirowa.data

import android.content.Context
import android.content.SharedPreferences
import java.net.URI

class SourceSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("source_directory", Context.MODE_PRIVATE)
    fun isEnabled(id: String): Boolean = prefs.getBoolean("enabled:$id", id == "mangadex")
    fun setEnabled(id: String, enabled: Boolean) { prefs.edit().putBoolean("enabled:$id", enabled).apply() }
    fun customSources(): List<SourceEntry> = prefs.getStringSet("custom_sources", emptySet()).orEmpty().mapNotNull { raw ->
        val parts = raw.split('|', limit = 2); if (parts.size != 2) null else SourceEntry("custom-${parts[0]}", parts[1], parts[0], SourceCategory.COMMUNITY, SourceMode.NATIVE_PARSER,
            "Generic HTML parser implemented; source-specific compatibility is unverified.",
            status = SourceImplementationStatus.PARSER_UNVERIFIED,
            capabilities = setOf(SourceCapability.SEARCH, SourceCapability.CATALOG, SourceCapability.MANGA_DETAILS,
                SourceCapability.CHAPTER_LIST, SourceCapability.CHAPTER_PAGES),
            readingVerified = false)
    }
    fun addCustom(raw: String): Boolean {
        val normalized = raw.trim().let { if (it.startsWith("https://", true)) it else "https://$it" }
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return false
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return false
        val url = "https://${uri.host}${uri.rawPath.orEmpty().takeIf { it.isNotBlank() } ?: "/"}"
        val host = uri.host.lowercase()
        val set = prefs.getStringSet("custom_sources", emptySet()).orEmpty().toMutableSet()
        if (set.any { it.substringBefore('|').equals(url, true) }) return true
        set.add("$url|${host}")
        prefs.edit().putStringSet("custom_sources", set).apply()
        return true
    }
}
