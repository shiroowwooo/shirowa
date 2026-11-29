package app.shirowa.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.net.URI

class SourceSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("source_directory", Context.MODE_PRIVATE)
    fun isEnabled(id: String): Boolean = prefs.getBoolean("enabled:$id", id == "mangadex")
    fun setEnabled(id: String, enabled: Boolean) { prefs.edit { putBoolean("enabled:$id", enabled) } }

    fun recordVerificationStage(id: String, stage: SourceVerificationStage, passed: Boolean, note: String? = null) {
        prefs.edit {
            putBoolean("verification:$id:${stage.name}", passed)
            putLong("verification:$id:last_checked", System.currentTimeMillis())
            putString("verification:$id:note", note?.take(240).orEmpty())
        }
    }

    fun verificationSnapshot(id: String): SourceVerificationSnapshot {
        val passed = SourceVerificationStage.entries.filterTo(mutableSetOf()) { stage ->
            prefs.getBoolean("verification:$id:${stage.name}", false)
        }
        val checked = prefs.getLong("verification:$id:last_checked", 0L).takeIf { it > 0L }
        val note = prefs.getString("verification:$id:note", null)?.takeIf { it.isNotBlank() }
        return SourceVerificationSnapshot(passed, checked, note)
    }

    fun applyVerification(entry: SourceEntry): SourceEntry {
        val snapshot = verificationSnapshot(entry.id)
        val verified = entry.safeContentAccess && (entry.readingVerified || SourceVerificationPolicy.canPromote(entry, snapshot))
        val capabilities = if (verified) entry.capabilities + setOf(
            SourceCapability.READING, SourceCapability.UNIFIED_CHAPTER_SEARCH
        ) else entry.capabilities
        val status = if (verified && entry.mode == SourceMode.NATIVE_PARSER)
            SourceImplementationStatus.TESTED_NATIVE_PARSER else entry.status
        return entry.copy(
            status = status,
            capabilities = capabilities,
            readingVerified = verified,
            lastCheckedAt = snapshot.lastCheckedAt,
            verificationNote = snapshot.note
        )
    }
    fun customSources(): List<SourceEntry> = prefs.getStringSet("custom_sources", emptySet()).orEmpty().mapNotNull { raw ->
        val parts = raw.split('|', limit = 2); if (parts.size != 2) null else SourceEntry("custom-${parts[0]}", parts[1], parts[0], SourceCategory.COMMUNITY, SourceMode.NATIVE_PARSER,
            "Generic HTML parser implemented; source-specific compatibility is unverified.",
            status = SourceImplementationStatus.PARSER_UNVERIFIED,
            capabilities = setOf(SourceCapability.SEARCH, SourceCapability.CATALOG, SourceCapability.MANGA_DETAILS,
                SourceCapability.CHAPTER_LIST, SourceCapability.CHAPTER_PAGES,
                SourceCapability.READING, SourceCapability.UNIFIED_CHAPTER_SEARCH),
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
        prefs.edit { putStringSet("custom_sources", set) }
        return true
    }
}
