package app.shirowa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shirowa.data.*
import app.shirowa.importer.OfflinePageDownloader
import kotlinx.coroutines.launch
import java.util.Locale

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1A1C24)
private val Accent = Color(0xFFB69CFF)
private val Muted = Color(0xFF9A9BA8)
private val Error = Color(0xFFE06D6D)

/**
 * Detail screen for a manga discovered online (not yet in library).
 * Shows cover, metadata, chapter list, and actions to add to library or start reading.
 */
@Composable
fun OnlineMangaDetailScreen(
    manga: MangaItem,
    repository: LibraryRepository,
    providers: List<SourceProvider>,
    entries: List<SourceEntry>,
    onBack: () -> Unit,
    onOpenReader: (LibraryItem, String) -> Unit,
    onAddToLibrary: (LibraryItem) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val context = LocalContext.current
    var detail by remember { mutableStateOf<MangaItem>(manga) }
    var chapters by remember { mutableStateOf<List<ChapterItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showingChapters by remember { mutableStateOf(true) }
    var addToLibraryConfirm by remember { mutableStateOf(false) }
    val sourceEntry = entries.firstOrNull { it.id == manga.sourceId }
    val provider = providers.firstOrNull { it.id == manga.sourceId }

    fun loadDetailsAndChapters() {
        if (provider == null) {
            message = "No native adapter for ${manga.sourceName}."
            return
        }
        scope.launch {
            busy = true
            message = null
            try {
                val loaded = provider.details(manga)
                detail = loaded
                val chapterList = provider.chapters(manga.id)
                chapters = chapterList
                    .filter { it.id.isNotBlank() && (it.url ?: it.id).startsWith("https://", true) }
                    .distinctBy { it.id }
                if (chapters.isEmpty()) {
                    message = "No chapters available yet."
                }
            } catch (e: Exception) {
                message = e.message ?: "Could not load manga details."
            } finally {
                busy = false
            }
        }
    }

    fun handleAddToLibrary() {
        val libraryItem = LibraryItem(
            id = stableId("manga", manga.sourceId, manga.id),
            title = detail.title,
            description = detail.description,
            coverUrl = detail.coverUrl.orEmpty(),
            sourceName = detail.sourceName,
            sourceId = detail.sourceId,
            sourceMangaId = detail.id,
            sourceUrl = detail.sourceUrl.orEmpty()
        )
        scope.launch {
            val existing = repository.getLibraryItem(libraryItem.id)
            val saved = if (existing == null) libraryItem else existing.copy(
                title = libraryItem.title,
                description = libraryItem.description,
                coverUrl = libraryItem.coverUrl,
                sourceName = libraryItem.sourceName,
                sourceId = libraryItem.sourceId,
                sourceMangaId = libraryItem.sourceMangaId,
                sourceUrl = libraryItem.sourceUrl
            )
            repository.add(saved)
            onAddToLibrary(saved)
            addToLibraryConfirm = true
        }
    }

    // Load details and chapters when screen opens
    LaunchedEffect(Unit) {
        loadDetailsAndChapters()
    }

    fun handleReadChapter(chapter: ChapterItem) {
        if (provider == null) {
            message = "No native adapter for ${manga.sourceName}."
            return
        }
        val sourceUrl = sourceEntry?.url ?: manga.sourceUrl.orEmpty()
        val chapterAddress = chapter.url ?: chapter.id
        if (SourceReaderPolicy.mode(sourceEntry, true, chapterAddress, sourceUrl) != SourceReaderPolicy.Mode.NATIVE) {
            message = "No native chapter-page adapter is available for ${manga.sourceName}."
            return
        }
        scope.launch {
            busy = true
            message = "Loading chapter pages…"
            try {
                val pageItems = provider.pages(chapter.id).filter {
                    it.url.isNotBlank() && it.url.startsWith("https://", ignoreCase = true)
                }
                require(pageItems.isNotEmpty()) { "This chapter has no valid HTTPS reader pages." }

                // Create library item if not exists, then add chapter
                val libraryItem = LibraryItem(
                    id = stableId("manga", manga.sourceId, manga.id),
                    title = detail.title,
                    description = detail.description,
                    coverUrl = detail.coverUrl.orEmpty(),
                    sourceName = detail.sourceName,
                    sourceId = detail.sourceId,
                    sourceMangaId = detail.id,
                    sourceUrl = detail.sourceUrl.orEmpty()
                )
                val existing = repository.getLibraryItem(libraryItem.id)
                val saved = if (existing == null) {
                    repository.add(libraryItem)
                    libraryItem
                } else existing.copy(
                    title = libraryItem.title,
                    description = libraryItem.description,
                    coverUrl = libraryItem.coverUrl,
                    sourceName = libraryItem.sourceName,
                    sourceId = libraryItem.sourceId,
                    sourceMangaId = libraryItem.sourceMangaId,
                    sourceUrl = libraryItem.sourceUrl
                )

                // Download chapter pages for native reader (same as SourceBrowseScreen.readChapter)
                val localChapterId = stableId("chapter", manga.sourceId, chapter.id).take(72)
                val files = OfflinePageDownloader(context.filesDir).downloadChapter(localChapterId, pageItems)
                require(files.isNotEmpty()) { "No chapter pages could be downloaded. The source may block image requests or use an unsupported page host." }

                val previousChapter = repository.getChapters(libraryItem.id).firstOrNull { it.id == localChapterId }
                val chapterRow = ChapterEntity(
                    id = localChapterId,
                    mangaId = libraryItem.id,
                    name = chapter.name,
                    pagePaths = files.joinToString("\n") { it.absolutePath },
                    currentPage = previousChapter?.currentPage ?: 0,
                    importedAt = previousChapter?.importedAt ?: System.currentTimeMillis()
                )
                repository.addChapterToManga(chapterRow)
                message = null
                onOpenReader(saved, localChapterId)
            } catch (e: Exception) {
                message = e.message ?: "Could not open this chapter."
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Ink)) {
        // Header
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("MANGA DETAILS", color = Muted, style = MaterialTheme.typography.labelLarge)
        }

        // Cover and metadata
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
            MangaCover(detail, sourceEntry?.url, Modifier.size(112.dp, 152.dp).clip(RoundedCornerShape(8.dp)))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(detail.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(detail.sourceName, color = Accent)
                detail.status?.let { if (it.isNotBlank()) Text(it, color = Muted) }
                if (detail.authors.isNotEmpty()) Text(detail.authors.joinToString(", "), color = Muted, style = MaterialTheme.typography.bodySmall)
                if (detail.artist.isNotEmpty()) Text("Artist: ${detail.artist.joinToString(", ")}", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (detail.altTitles.isNotEmpty()) Text("Also known as: ${detail.altTitles.joinToString(", ")}", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (detail.genres.isNotEmpty()) Text(detail.genres.joinToString(" · "), color = Accent, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { handleAddToLibrary() }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.BookmarkAdd, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add to Library")
                    }
                    OutlinedButton(onClick = { showingChapters = !showingChapters }, modifier = Modifier.weight(1f)) {
                        Text(if (showingChapters) "Hide Chapters" else "Show Chapters (${chapters.size})")
                    }
                }
            }
        }

        if (detail.description.isNotBlank()) {
            Text(plainText(detail.description), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = Muted, maxLines = 8)
        }

        // Warning for experimental sources
        if (sourceEntry?.canAttemptReading == true && !sourceEntry.canReadChapters) {
            Text(
                "Experimental native reader: this adapter can fetch chapter images, but the source has not passed every verification stage. Failures stay in Shirowa and show a clear message.",
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = Color(0xFFE0B66D),
                style = MaterialTheme.typography.bodySmall
            )
        } else if (chapters.isNotEmpty() && sourceEntry?.canReadChapters == true) {
            Text(
                "Chapters are fetched by Shirowa's native adapter and rendered in the native reader.",
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = Muted,
                style = MaterialTheme.typography.bodySmall
            )
        }

        // Loading indicator
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))

        // Message
        message?.let {
            Text(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
        }

        // Chapters list
        if (showingChapters) {
            Text("Chapters (${chapters.size})", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontWeight = FontWeight.SemiBold)
            if (!busy && chapters.isEmpty() && message == null) {
                Text(
                    "No chapters available yet.",
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                    color = Muted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(chapters, key = { it.id }) { chapter ->
                    val mode = SourceReaderPolicy.mode(sourceEntry, provider != null, chapter.url ?: chapter.id, sourceEntry?.url ?: manga.sourceUrl)
                    Row(
                        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp))
                            .clickable(enabled = !busy && mode == SourceReaderPolicy.Mode.NATIVE) { handleReadChapter(chapter) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(chapter.name, fontWeight = FontWeight.Medium)
                            chapter.language?.takeIf { it.isNotBlank() }?.let { Text(it, color = Muted, style = MaterialTheme.typography.labelSmall) }
                        }
                        when {
                            mode == SourceReaderPolicy.Mode.NONE -> Icon(Icons.Default.Lock, "No native reader for this chapter", tint = Muted)
                            sourceEntry?.canReadChapters == true -> Icon(Icons.Default.PlayArrow, "Verified native reader", tint = Accent)
                            else -> Icon(Icons.Default.PlayArrow, "Try experimental native reader", tint = Color(0xFFE0B66D))
                        }
                    }
                }
            }
        }
    }

    // Add to library confirmation
    if (addToLibraryConfirm) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                .clickable { addToLibraryConfirm = false }
        ) {
            Card(
                Modifier.align(Alignment.Center).padding(24.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text("Added to Library", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Text("\"${detail.title}\" has been added to your library. You can now find it in the Library tab.", color = Muted)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { addToLibraryConfirm = false }) {
                            Text("OK")
                        }
                    }
                }
            }
        }
    }
}

private fun plainText(raw: String): String = raw
    .replace(Regex("<[^>]+>"), " ")
    .replace("&nbsp;", " ")
    .replace("&", "&")
    .replace(Regex("\\s+"), " ")
    .trim()

private fun stableId(kind: String, source: String, remoteId: String): String {
    val bytes = java.security.MessageDigest.getInstance("SHA-256").digest("$source|$remoteId".toByteArray())
    val hash = bytes.take(16).joinToString("") { "%02x".format(it) }
    return "${kind}_${source.take(24).replace(Regex("[^A-Za-z0-9_-]"), "_")}_$hash"
}