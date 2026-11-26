package app.shirowa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import app.shirowa.data.*
import app.shirowa.importer.OfflinePageDownloader
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.Locale

private val BrowseInk = Color(0xFF101116)
private val BrowsePanel = Color(0xFF1A1C24)
private val BrowseAccent = Color(0xFFB69CFF)
private val BrowseMuted = Color(0xFF9A9BA8)

@Composable
fun SourceBrowseScreen(
    repository: LibraryRepository,
    modifier: Modifier = Modifier,
    onReadChapter: (LibraryItem, String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { SourceSettings(context) }
    val directory = remember { SourceDirectory.entries }
    val custom = remember { mutableStateListOf<SourceEntry>().apply { addAll(settings.customSources()) } }
    val allEntries = directory + custom
    val providers = remember(allEntries) { SourceProviderRegistry.providers(allEntries) }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var directoryQuery by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var showingDirectory by remember { mutableStateOf(true) }
    var selectedProvider by remember { mutableStateOf<SourceProvider?>(null) }
    var selectedManga by remember { mutableStateOf<MangaItem?>(null) }
    var detail by remember { mutableStateOf<MangaItem?>(null) }
    var chapters by remember { mutableStateOf<List<ChapterItem>>(emptyList()) }
    var results by remember { mutableStateOf<List<MangaItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun returnToSearch() {
        selectedManga = null
        detail = null
        chapters = emptyList()
        message = null
    }

    fun openManga(manga: MangaItem) {
        val provider = providers.firstOrNull { it.id == manga.sourceId } ?: run {
            message = "No native adapter is registered for ${manga.sourceName}."
            return
        }
        selectedManga = manga
        detail = manga
        scope.launch {
            busy = true
            message = null
            try {
                detail = provider.details(manga)
                chapters = provider.chapters(manga.id)
                if (chapters.isEmpty()) message = "No chapters were returned by this source."
            } catch (failure: Exception) {
                message = failure.message ?: "Could not load manga details."
            } finally { busy = false }
        }
    }

    fun runSearch() {
        if (query.isBlank()) { message = "Enter a title to search."; return }
        val active = if (selectedProvider != null) listOf(selectedProvider!!) else providers.filter { settings.isEnabled(it.id) }
        if (active.isEmpty()) { message = "Enable a native source in Directory first."; return }
        scope.launch {
            busy = true
            message = null
            results = emptyList()
            try {
                val batches = active.chunked(4).flatMap { group ->
                    group.map { provider -> async { runCatching { provider.search(query) }.getOrElse { emptyList() } } }.awaitAll()
                }
                results = batches.flatten().distinctBy { it.sourceId + ":" + it.id }
                    .sortedBy { it.title.lowercase(Locale.ROOT) }
                if (results.isEmpty()) message = "No native results. A source may use an unsupported template, be unavailable, or require authorization."
            } finally { busy = false }
        }
    }

    fun saveToLibrary(manga: MangaItem): LibraryItem {
        val stableId = stableId("manga", manga.sourceId, manga.id)
        return LibraryItem(
            id = stableId,
            title = manga.title,
            description = manga.description,
            coverUrl = manga.coverUrl.orEmpty(),
            sourceName = manga.sourceName,
            sourceId = manga.sourceId,
            sourceMangaId = manga.id,
            sourceUrl = manga.sourceUrl.orEmpty()
        )
    }

    suspend fun persistManga(manga: MangaItem): LibraryItem {
        val candidate = saveToLibrary(manga)
        val existing = repository.getLibraryItem(candidate.id)
        val saved = if (existing == null) candidate else existing.copy(
            title = candidate.title,
            description = candidate.description,
            coverUrl = candidate.coverUrl,
            sourceName = candidate.sourceName,
            sourceId = candidate.sourceId,
            sourceMangaId = candidate.sourceMangaId,
            sourceUrl = candidate.sourceUrl
        )
        repository.add(saved)
        return saved
    }

    fun readChapter(manga: MangaItem, chapter: ChapterItem) {
        val provider = providers.firstOrNull { it.id == manga.sourceId } ?: return
        scope.launch {
            busy = true
            message = "Loading chapter pages…"
            try {
                val pageItems = provider.pages(chapter.id)
                require(pageItems.isNotEmpty()) { "This chapter has no readable pages." }
                val libraryItem = persistManga(manga)
                val localChapterId = stableId("chapter", manga.sourceId, chapter.id).take(72)
                val files = OfflinePageDownloader(context.filesDir).downloadChapter(
                    localChapterId,
                    pageItems.map { it.url },
                    referer = chapter.url ?: manga.sourceUrl
                )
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
                onReadChapter(libraryItem, localChapterId)
            } catch (failure: Exception) {
                message = failure.message ?: "Could not open this chapter."
            } finally { busy = false }
        }
    }

    Column(modifier.fillMaxSize().background(BrowseInk)) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Browse", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Native catalogs · ${providers.size} adapters registered", color = BrowseMuted)
            }
            if (selectedManga != null) TextButton(onClick = { returnToSearch() }) { Text("Back") }
            else if (!showingDirectory) TextButton(onClick = { selectedProvider = null; showingDirectory = true; message = null }) { Text("Sources") }
        }

        when {
            selectedManga != null -> {
                val manga = detail ?: selectedManga!!
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.Top) {
                    AsyncImage(manga.coverUrl, "${manga.title} cover", Modifier.size(112.dp, 152.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(manga.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(manga.sourceName, color = BrowseAccent)
                        if (!manga.status.isNullOrBlank()) Text(manga.status, color = BrowseMuted)
                        if (manga.authors.isNotEmpty()) Text(manga.authors.joinToString(), color = BrowseMuted, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { scope.launch { persistManga(manga); message = "Added to Library." } }, modifier = Modifier.padding(top = 8.dp)) {
                            Icon(Icons.Default.BookmarkAdd, null); Spacer(Modifier.width(6.dp)); Text("Add to Library")
                        }
                    }
                }
                if (manga.genres.isNotEmpty()) Text(manga.genres.joinToString(" · "), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = BrowseAccent, style = MaterialTheme.typography.labelSmall)
                if (manga.description.isNotBlank()) Text(manga.description, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = BrowseMuted, maxLines = 6)
                Text("Chapters (${chapters.size})", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontWeight = FontWeight.SemiBold)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(chapters, key = { it.id }) { chapter ->
                        Row(Modifier.fillMaxWidth().background(BrowsePanel, RoundedCornerShape(10.dp)).clickable(enabled = !busy) {
                            readChapter(manga, chapter)
                        }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(chapter.name, fontWeight = FontWeight.Medium)
                                chapter.language?.takeIf { it.isNotBlank() }?.let { Text(it, color = BrowseMuted, style = MaterialTheme.typography.labelSmall) }
                            }
                            Icon(Icons.Default.PlayArrow, "Read chapter", tint = BrowseAccent)
                        }
                    }
                }
            }
            else -> {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(showingDirectory, { showingDirectory = true; selectedProvider = null }, label = { Text("Sources") })
                    FilterChip(!showingDirectory, { showingDirectory = false }, label = { Text("Search") })
                }
                if (showingDirectory) {
                    OutlinedTextField(directoryQuery, { directoryQuery = it }, Modifier.fillMaxWidth().padding(12.dp), label = { Text("Find a source") }, singleLine = true)
                    Row(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("All", "Official", "Community", "Scanlation").forEach { category ->
                            FilterChip(filter == category, { filter = category }, label = { Text(category) })
                        }
                    }
                    OutlinedTextField(customUrl, { customUrl = it }, Modifier.fillMaxWidth().padding(12.dp), label = { Text("Add custom HTTPS source") }, singleLine = true,
                        trailingIcon = { IconButton(onClick = {
                            if (settings.addCustom(customUrl)) {
                                custom.clear(); custom.addAll(settings.customSources()); customUrl = ""; message = "Custom source added. Its HTML template must be compatible."
                            } else message = "Enter a valid HTTPS URL."
                        }) { Icon(Icons.Default.Add, "Add source") } })
                    val visible = allEntries.filter { entry ->
                        (filter == "All" || when (filter) {
                            "Official" -> entry.category == SourceCategory.OFFICIAL
                            "Community" -> entry.category == SourceCategory.COMMUNITY
                            else -> entry.category == SourceCategory.SCANLATION
                        }) && (directoryQuery.isBlank() || entry.name.contains(directoryQuery, true) || entry.url.contains(directoryQuery, true))
                    }
                    LazyColumn(contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(visible, key = { it.id }) { entry ->
                            val providerAvailable = providers.any { it.id == entry.id }
                            Row(Modifier.fillMaxWidth().background(BrowsePanel, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable(enabled = providerAvailable) {
                                    selectedProvider = providers.firstOrNull { it.id == entry.id }
                                    showingDirectory = false
                                    message = "Search ${entry.name} using its native adapter."
                                }.padding(vertical = 5.dp)) {
                                    Text(entry.name, fontWeight = FontWeight.Medium)
                                    Text(when (entry.mode) {
                                        SourceMode.NATIVE_API -> "Native API"
                                        SourceMode.NATIVE_PARSER -> "Native HTML parser · compatibility varies"
                                        SourceMode.UNAVAILABLE -> "No native adapter yet"
                                    }, color = if (providerAvailable) BrowseAccent else BrowseMuted, style = MaterialTheme.typography.labelSmall)
                                }
                                if (entry.mode != SourceMode.UNAVAILABLE) {
                                    Switch(checked = settings.isEnabled(entry.id), onCheckedChange = { settings.setEnabled(entry.id, it) })
                                } else Icon(Icons.Default.Lock, "Unavailable natively", tint = BrowseMuted)
                            }
                        }
                    }
                } else {
                    val selectedName = selectedProvider?.displayName ?: "All enabled sources"
                    Text(selectedName, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = BrowseAccent)
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), label = { Text("Search manhwa") }, singleLine = true,
                        trailingIcon = { IconButton(enabled = query.isNotBlank() && !busy, onClick = { runSearch() }) { Icon(Icons.Default.Search, "Search") } })
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    message?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = BrowseMuted) }
                    LazyColumn(contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(results, key = { it.sourceId + it.id }) { manga ->
                            Row(Modifier.fillMaxWidth().background(BrowsePanel, RoundedCornerShape(12.dp)).clickable { openManga(manga) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(manga.coverUrl, "${manga.title} cover", Modifier.size(64.dp, 84.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(manga.title, fontWeight = FontWeight.SemiBold)
                                    Text(manga.sourceName, color = BrowseAccent, style = MaterialTheme.typography.labelSmall)
                                    Text(manga.description, color = BrowseMuted, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                                }
                                Icon(Icons.Default.ChevronRight, null, tint = BrowseMuted)
                            }
                        }
                    }
                }
            }
        }
        if (busy && message != null) Text(message!!, Modifier.padding(12.dp), color = BrowseMuted, style = MaterialTheme.typography.labelSmall)
    }
}

private fun stableId(kind: String, source: String, remoteId: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest("$source|$remoteId".toByteArray())
    val hash = bytes.take(16).joinToString("") { "%02x".format(it) }
    return "${kind}_${source.take(24).replace(Regex("[^A-Za-z0-9_-]"), "_")}_$hash"
}
