package app.shirowa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import coil.request.ImageRequest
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceBrowseScreen(
    repository: LibraryRepository,
    modifier: Modifier = Modifier,
    onReadChapter: (LibraryItem, String) -> Unit,
    onOpenWebChapter: (WebReaderTarget) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { SourceSettings(context) }
    val directory = remember { SourceDirectory.entries }
    val custom = remember { mutableStateListOf<SourceEntry>().apply { addAll(settings.customSources()) } }
    var verificationRevision by remember { mutableIntStateOf(0) }
    val allEntries = remember(custom.size, verificationRevision) {
        (directory + custom).map(settings::applyVerification)
    }
    val providers = remember(allEntries) { SourceProviderRegistry.providers(allEntries) }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var directoryQuery by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var capabilityFilter by remember { mutableStateOf("All") }
    var showingDirectory by remember { mutableStateOf(true) }
    var selectedProvider by remember { mutableStateOf<SourceProvider?>(null) }
    var selectedEntry by remember { mutableStateOf<SourceEntry?>(null) }
    var recommended by remember { mutableStateOf<RecommendedFeed?>(null) }
    var feedLoading by remember { mutableStateOf(false) }
    var selectedManga by remember { mutableStateOf<MangaItem?>(null) }
    var detail by remember { mutableStateOf<MangaItem?>(null) }
    var chapters by remember { mutableStateOf<List<ChapterItem>>(emptyList()) }
    var results by remember { mutableStateOf<List<MangaItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun recordStage(sourceId: String, stage: SourceVerificationStage, passed: Boolean, note: String? = null) {
        settings.recordVerificationStage(sourceId, stage, passed, note)
        verificationRevision++
    }

    fun loadRecommended(entry: SourceEntry, force: Boolean = false) {
        if (!force) {
            SourceRecommendationCache.get(entry.id)?.let {
                recommended = it
                return
            }
        }
        feedLoading = true
        scope.launch {
            try {
                recommended = SourceRecommendationRepository.load(
                    entry, providers.firstOrNull { it.id == entry.id }, force
                )
            } catch (failure: Exception) {
                recommended = RecommendedFeed(
                    emptyList(), RecommendationOrigin.CURATED,
                    failure.message ?: "Could not load recommendations for ${entry.name}."
                )
            } finally {
                feedLoading = false
            }
        }
    }

    fun returnToSearch() {
        selectedManga = null
        detail = null
        chapters = emptyList()
        message = null
    }

    fun openWebChapter(manga: MangaItem, chapter: ChapterItem, note: String? = null) {
        val sourceUrl = allEntries.firstOrNull { it.id == manga.sourceId }?.url ?: manga.sourceUrl.orEmpty()
        val address = SourceReaderPolicy.inAppUrl(chapter.url ?: chapter.id, sourceUrl)
        if (address == null) {
            message = "This chapter has no HTTPS URL that can be opened inside the app."
            return
        }
        recordStage(
            manga.sourceId, SourceVerificationStage.NATIVE_READER, false,
            "Opened in the in-app source reader (WebView fallback)"
        )
        onOpenWebChapter(WebReaderTarget("${manga.title} · ${chapter.name}", address, sourceUrl, manga.sourceName))
        note?.let { message = it }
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
            var detailsStageRecorded = false
            var chaptersStageRecorded = false
            try {
                detail = try {
                    provider.details(manga).also { loaded ->
                        val detailsOk = loaded.title.isNotBlank()
                        recordStage(manga.sourceId, SourceVerificationStage.DETAILS, detailsOk,
                            if (detailsOk) "Manga details loaded" else "Manga details were empty")
                        detailsStageRecorded = true
                    }
                } catch (detailsFailure: Exception) {
                    recordStage(manga.sourceId, SourceVerificationStage.DETAILS, false, detailsFailure.message)
                    detailsStageRecorded = true
                    message = detailsFailure.message ?: "Could not load manga details."
                    manga
                }
                // Details and chapter lookup are isolated so one malformed response does not
                // prevent the chapter panel from rendering a safe empty/error state.
                chapters = try {
                    provider.chapters(manga.id).filter { chapter ->
                        chapter.id.isNotBlank() && (chapter.url ?: chapter.id).startsWith("https://", true)
                    }.distinctBy { it.id }
                } catch (chapterFailure: Exception) {
                    recordStage(manga.sourceId, SourceVerificationStage.CHAPTERS, false, chapterFailure.message)
                    chaptersStageRecorded = true
                    message = chapterFailure.message ?: "Could not load chapters from this source."
                    emptyList()
                }
                if (chapters.isNotEmpty()) {
                    recordStage(manga.sourceId, SourceVerificationStage.CHAPTERS, true, "${chapters.size} chapters parsed")
                    chaptersStageRecorded = true
                    message = null
                } else if (message == null) {
                    // An empty list can be a legitimate unreleased/empty title, not a parser crash.
                    message = "No chapters available yet."
                }
            } catch (failure: Exception) {
                if (!detailsStageRecorded) recordStage(manga.sourceId, SourceVerificationStage.DETAILS, false, failure.message)
                if (!chaptersStageRecorded) recordStage(manga.sourceId, SourceVerificationStage.CHAPTERS, false, failure.message)
                message = failure.message ?: "Could not load manga details."
            } finally { busy = false }
        }
    }

    fun openRecommended(manga: MangaItem) {
        val sourceUrl = selectedEntry?.url ?: manga.sourceUrl.orEmpty()
        val hasAdapter = providers.any { it.id == manga.sourceId }
        if (manga.isCuratedFallback || !hasAdapter) {
            val address = SourceReaderPolicy.inAppUrl(manga.sourceUrl, sourceUrl)
            if (address == null) {
                message = "This title has no HTTPS source URL that Shirowa can open."
                return
            }
            onOpenWebChapter(WebReaderTarget(manga.title, address, sourceUrl, manga.sourceName))
            return
        }
        openManga(manga)
    }

    fun runSearch() {
        if (query.isBlank()) { message = "Enter a title to search."; return }
        val readableOrCatalogProviders = if (selectedProvider != null) listOf(selectedProvider!!) else
            providers.filter { provider ->
                settings.isEnabled(provider.id) && allEntries.any { it.id == provider.id && it.canSearch }
            }
        val active = readableOrCatalogProviders
        if (active.isEmpty()) { message = "Enable a native source in Directory first."; return }
        scope.launch {
            busy = true
            message = null
            results = emptyList()
            val failures = java.util.Collections.synchronizedList(mutableListOf<String>())
            try {
                val batches = active.chunked(4).flatMap { group ->
                    group.map { provider -> async {
                        try {
                            val found = provider.search(query)
                            recordStage(provider.id, SourceVerificationStage.ENDPOINT, true, "Search endpoint responded")
                            if (found.isNotEmpty()) {
                                recordStage(provider.id, SourceVerificationStage.SEARCH, true, "${found.size} search results parsed")
                            }
                            found
                        } catch (failure: Exception) {
                            recordStage(provider.id, SourceVerificationStage.ENDPOINT, false, failure.message)
                            recordStage(provider.id, SourceVerificationStage.SEARCH, false, failure.message)
                            failures += "${provider.displayName}: ${failure.message ?: "search failed"}"
                            emptyList()
                        }
                    } }.awaitAll()
                }
                results = batches.flatten().distinctBy { it.sourceId + ":" + it.id }
                    .sortedBy { it.title.lowercase(Locale.ROOT) }
                if (results.isEmpty()) {
                    val reason = failures.firstOrNull()
                    message = if (reason.isNullOrBlank())
                        "No native results. A source may use an unsupported template, be unavailable, or require authorization."
                    else "No native results. $reason"
                }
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
        val sourceEntry = allEntries.firstOrNull { it.id == manga.sourceId }
        val provider = providers.firstOrNull { it.id == manga.sourceId }
        val sourceUrl = sourceEntry?.url ?: manga.sourceUrl.orEmpty()
        val chapterAddress = chapter.url ?: chapter.id
        when (SourceReaderPolicy.mode(sourceEntry, provider != null, chapterAddress, sourceUrl)) {
            SourceReaderPolicy.Mode.WEB_VIEW -> {
                openWebChapter(manga, chapter, "Opened in the in-app source reader. Native page extraction is unavailable or unverified for ${manga.sourceName}.")
                return
            }
            SourceReaderPolicy.Mode.NONE -> {
                message = "This chapter has no safe HTTPS URL that Shirowa can open."
                return
            }
            SourceReaderPolicy.Mode.NATIVE -> Unit
        }
        scope.launch {
            busy = true
            message = "Loading chapter pages…"
            var pagesStageRecorded = false
            var imageFetchStageRecorded = false
            var nativeReaderStageRecorded = false
            try {
                val pageItems = provider!!.pages(chapter.id).filter {
                    it.url.isNotBlank() && it.url.startsWith("https://", ignoreCase = true)
                }
                recordStage(manga.sourceId, SourceVerificationStage.PAGES, pageItems.isNotEmpty(),
                    if (pageItems.isNotEmpty()) "${pageItems.size} HTTPS page URLs parsed" else "No valid HTTPS page URLs")
                pagesStageRecorded = true
                require(pageItems.isNotEmpty()) { "This chapter has no valid HTTPS reader pages. The source may use a different reader template." }
                val libraryItem = persistManga(manga)
                val localChapterId = stableId("chapter", manga.sourceId, chapter.id).take(72)
                val files = OfflinePageDownloader(context.filesDir).downloadChapter(localChapterId, pageItems)
                recordStage(manga.sourceId, SourceVerificationStage.IMAGE_FETCH, files.isNotEmpty(),
                    if (files.isNotEmpty()) "${files.size} page images downloaded" else "No page images downloaded")
                imageFetchStageRecorded = true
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
                onReadChapter(libraryItem, localChapterId)
                recordStage(manga.sourceId, SourceVerificationStage.NATIVE_READER, true, "Chapter handed to the native reader")
                nativeReaderStageRecorded = true
            } catch (failure: Exception) {
                if (!pagesStageRecorded) recordStage(manga.sourceId, SourceVerificationStage.PAGES, false, failure.message)
                if (!imageFetchStageRecorded) recordStage(manga.sourceId, SourceVerificationStage.IMAGE_FETCH, false, failure.message)
                if (!nativeReaderStageRecorded) recordStage(manga.sourceId, SourceVerificationStage.NATIVE_READER, false, failure.message)
                val reason = failure.message ?: "Could not open this chapter."
                if (SourceReaderPolicy.inAppUrl(chapterAddress, sourceUrl) != null) {
                    openWebChapter(manga, chapter, "Native page loading failed ($reason). Opened the chapter in the in-app source reader.")
                } else {
                    message = reason
                }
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
            else if (!showingDirectory) TextButton(onClick = {
                selectedProvider = null; selectedEntry = null; recommended = null
                showingDirectory = true; message = null
            }) { Text("Sources") }
        }

        when {
            selectedManga != null -> {
                val manga = detail ?: selectedManga!!
                val detailSource = allEntries.firstOrNull { it.id == manga.sourceId }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.Top) {
                    SourceCover(manga, detailSource?.url, Modifier.size(112.dp, 152.dp).clip(RoundedCornerShape(8.dp)))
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
                if (manga.description.isNotBlank()) Text(plainText(manga.description), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = BrowseMuted, maxLines = 6)
                if (detailSource?.canAttemptReading == true && !detailSource.canReadChapters) {
                    Text("Experimental native reader: this source has not passed all verification stages yet. Opening a chapter will test it safely; failures fall back to the in-app source reader.",
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = Color(0xFFE0B66D), style = MaterialTheme.typography.bodySmall)
                } else if (chapters.isNotEmpty()) {
                    Text("In-app source reader: this source renders its chapter inside Shirowa when native page extraction is unavailable.",
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = BrowseMuted, style = MaterialTheme.typography.bodySmall)
                }
                Text("Chapters (${chapters.size})", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontWeight = FontWeight.SemiBold)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!busy && chapters.isEmpty()) {
                    Text(
                        message ?: "No chapters available yet.",
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                        color = BrowseMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    val sourceHome = detailSource?.url?.takeIf { SourceReaderPolicy.inAppUrl(it, it) != null }
                    if (sourceHome != null) {
                        TextButton(onClick = {
                            onOpenWebChapter(WebReaderTarget(manga.title, sourceHome, sourceHome, manga.sourceName))
                            message = "Opened ${manga.sourceName} in the in-app source reader. Choose a chapter there to keep reading inside Shirowa."
                        }) { Icon(Icons.Default.Public, null); Spacer(Modifier.width(6.dp)); Text("Open source in reader") }
                    }
                }
                LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(chapters, key = { it.id }) { chapter ->
                        val sourceEntry = allEntries.firstOrNull { it.id == manga.sourceId }
                        val providerAvailable = providers.any { it.id == manga.sourceId }
                        val mode = SourceReaderPolicy.mode(
                            sourceEntry, providerAvailable, chapter.url ?: chapter.id,
                            sourceEntry?.url ?: manga.sourceUrl
                        )
                        Row(Modifier.fillMaxWidth().background(BrowsePanel, RoundedCornerShape(10.dp))
                            .clickable(enabled = !busy && mode != SourceReaderPolicy.Mode.NONE) {
                                if (mode == SourceReaderPolicy.Mode.NATIVE) readChapter(manga, chapter)
                                else openWebChapter(manga, chapter)
                            }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(chapter.name, fontWeight = FontWeight.Medium)
                                chapter.language?.takeIf { it.isNotBlank() }?.let { Text(it, color = BrowseMuted, style = MaterialTheme.typography.labelSmall) }
                            }
                            when {
                                mode == SourceReaderPolicy.Mode.NONE -> Icon(Icons.Default.Lock, "No in-app reader for this chapter", tint = BrowseMuted)
                                mode == SourceReaderPolicy.Mode.WEB_VIEW -> Icon(Icons.Default.Public, "Open in the in-app source reader", tint = BrowseAccent)
                                sourceEntry?.canReadChapters == true -> Icon(Icons.Default.PlayArrow, "Verified reader", tint = BrowseAccent)
                                else -> Icon(Icons.Default.PlayArrow, "Try experimental reader", tint = Color(0xFFE0B66D))
                            }
                        }
                    }
                }
            }
            else -> {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(showingDirectory, {
                        showingDirectory = true; selectedProvider = null; selectedEntry = null
                        recommended = null; message = null
                    }, label = { Text("Sources") })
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
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("All", "Reading", "Catalog", "Experimental", "API").forEach { item ->
                            FilterChip(capabilityFilter == item, { capabilityFilter = item }, label = { Text(item) })
                        }
                    }
                    val visible = allEntries.filter { entry ->
                        val categoryMatches = filter == "All" || when (filter) {
                            "Official" -> entry.category == SourceCategory.OFFICIAL
                            "Community" -> entry.category == SourceCategory.COMMUNITY
                            else -> entry.category == SourceCategory.SCANLATION
                        }
                        val capabilityMatches = when (capabilityFilter) {
                            "Reading" -> entry.canAttemptReading
                            "Catalog" -> entry.status == SourceImplementationStatus.CATALOG_ONLY
                            "Experimental" -> entry.status == SourceImplementationStatus.PARSER_UNVERIFIED
                            "API" -> entry.status == SourceImplementationStatus.DEDICATED_API
                            else -> true
                        }
                        categoryMatches && capabilityMatches &&
                            (directoryQuery.isBlank() || entry.name.contains(directoryQuery, true) || entry.url.contains(directoryQuery, true))
                    }
                    LazyColumn(contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(visible, key = { it.id }) { entry ->
                            val providerAvailable = providers.any { it.id == entry.id }
                            Row(Modifier.fillMaxWidth().background(BrowsePanel, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable {
                                    selectedProvider = providers.firstOrNull { it.id == entry.id }
                                    selectedEntry = entry
                                    recommended = null
                                    showingDirectory = false
                                    message = null
                                    loadRecommended(entry)
                                }.padding(vertical = 5.dp)) {
                                    Text(entry.name, fontWeight = FontWeight.Medium)
                                    Text(entry.statusLabel, color = when (entry.status) {
                                        SourceImplementationStatus.DEDICATED_API, SourceImplementationStatus.TESTED_NATIVE_PARSER -> BrowseAccent
                                        SourceImplementationStatus.PARSER_UNVERIFIED -> Color(0xFFE0B66D)
                                        else -> BrowseMuted
                                    }, style = MaterialTheme.typography.labelSmall)
                                    val capabilityLabels = entry.capabilities.mapNotNull { capability ->
                                        when (capability) {
                                            SourceCapability.SEARCH -> "Search"
                                            SourceCapability.CATALOG -> "Catalog"
                                            SourceCapability.MANGA_DETAILS -> "Details"
                                            SourceCapability.CHAPTER_LIST -> "Chapters"
                                            SourceCapability.CHAPTER_PAGES -> "Page URLs"
                                            SourceCapability.READING -> if (entry.canReadChapters) "Verified reading" else if (entry.canAttemptReading) "Experimental reading" else "Reading unavailable"
                                            SourceCapability.UNIFIED_CHAPTER_SEARCH -> if (entry.canUseUnifiedChapterSearch) "Unified search" else "Unified search locked"
                                        }
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 3.dp, bottom = 2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        capabilityLabels.ifEmpty { listOf("No active capabilities") }.forEach { capability ->
                                            Surface(color = Color(0xFF292B35), shape = RoundedCornerShape(50.dp)) {
                                                Text(capability, Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    color = BrowseMuted, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                    if (entry.note.isNotBlank()) Text(entry.note, color = BrowseMuted, maxLines = 2,
                                        style = MaterialTheme.typography.labelSmall)
                                    entry.lastCheckedAt?.let { checked ->
                                        Text("Last checked: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(checked))}",
                                            color = BrowseMuted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    entry.verificationNote?.takeIf { it.isNotBlank() }?.let { note ->
                                        Text(note, color = BrowseMuted, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                when {
                                    providerAvailable && entry.canSearch -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("Search", color = BrowseMuted, style = MaterialTheme.typography.labelSmall)
                                        Switch(checked = settings.isEnabled(entry.id), onCheckedChange = { settings.setEnabled(entry.id, it) })
                                    }
                                    SourceReaderPolicy.inAppUrl(entry.url, entry.url) != null -> IconButton(onClick = {
                                        onOpenWebChapter(WebReaderTarget(entry.name, entry.url, entry.url, entry.name))
                                        message = "Opened ${entry.name} in the in-app source reader. Choose a chapter there to keep reading inside Shirowa."
                                    }) { Icon(Icons.Default.Public, "Open source in the in-app reader", tint = BrowseAccent) }
                                    else -> Icon(Icons.Default.Lock, "No safe HTTPS source URL", tint = BrowseMuted)
                                }
                            }
                        }
                    }
                } else {
                    val feed = recommended
                    val feedEntry = selectedEntry
                    PullToRefreshBox(
                        isRefreshing = feedLoading && feed != null && feedEntry != null,
                        onRefresh = { feedEntry?.let { loadRecommended(it, force = true) } },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        LazyColumn(
                            contentPadding = PaddingValues(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (feedEntry != null) {
                                item(key = "source-name") {
                                    Text(
                                        selectedProvider?.displayName ?: feedEntry.name,
                                        color = BrowseAccent, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                                item(key = "recommended-title") {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Recommended Manhwa", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.weight(1f))
                                        TextButton(onClick = { loadRecommended(feedEntry, force = true) }) { Text("Refresh") }
                                    }
                                }
                                when {
                                    feed == null || (feedLoading && feed.items.isEmpty()) -> {
                                        items(4) { RecommendationSkeleton() }
                                    }
                                    feed.items.isEmpty() -> {
                                        item(key = "feed-error") {
                                            Text(feed.note ?: "No recommendations available.", color = BrowseMuted)
                                            TextButton(onClick = { loadRecommended(feedEntry, force = true) }) { Text("Retry") }
                                        }
                                    }
                                    else -> {
                                        item(key = "feed-note") {
                                            feed.note?.let { Text(it, color = BrowseMuted, style = MaterialTheme.typography.labelSmall) }
                                        }
                                        items(feed.items, key = { it.sourceId + ":" + it.id }) { manga ->
                                            RecommendedCard(manga, feedEntry.url) { openRecommended(manga) }
                                        }
                                    }
                                }
                            }
                            item(key = "search-field") {
                                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search manhwa") }, singleLine = true,
                                    trailingIcon = { IconButton(enabled = query.isNotBlank() && !busy, onClick = { runSearch() }) { Icon(Icons.Default.Search, "Search") } })
                            }
                            if (busy) item(key = "search-progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            message?.let { item(key = "message") { Text(it, color = BrowseMuted, style = MaterialTheme.typography.bodySmall) } }
                            items(results, key = { it.sourceId + it.id }) { manga ->
                                Row(Modifier.fillMaxWidth().background(BrowsePanel, RoundedCornerShape(12.dp)).clickable { openManga(manga) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    SourceCover(manga, feedEntry?.url, Modifier.size(64.dp, 84.dp).clip(RoundedCornerShape(8.dp)))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(manga.title, fontWeight = FontWeight.SemiBold)
                                        Text(manga.sourceName, color = BrowseAccent, style = MaterialTheme.typography.labelSmall)
                                        Text(plainText(manga.description), color = BrowseMuted, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Icon(Icons.Default.ChevronRight, null, tint = BrowseMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (busy && message != null) Text(message!!, Modifier.padding(12.dp), color = BrowseMuted, style = MaterialTheme.typography.labelSmall)
    }
}

/** Cover requests carry browser-like headers because several CDNs reject bare image loads. */
@Composable
private fun SourceCover(
    manga: MangaItem,
    referer: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val url = manga.coverUrl
    if (url.isNullOrBlank()) {
        Box(modifier.background(BrowsePanel, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Text(manga.title.take(1).uppercase(), color = BrowseAccent, fontWeight = FontWeight.Bold)
        }
        return
    }
    val request = remember<ImageRequest>(context, url, referer) {
        ImageRequest.Builder(context)
            .data(url)
            .setHeader("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT)
            .setHeader("Accept", SourceReaderPolicy.IMAGE_ACCEPT)
            .setHeader("Accept-Language", SourceReaderPolicy.ACCEPT_LANGUAGE)
            .apply { referer?.takeIf { it.isNotBlank() }?.let { setHeader("Referer", it) } }
            .crossfade(true)
            .build()
    }
    AsyncImage(model = request, contentDescription = "${manga.title} cover", modifier = modifier, contentScale = contentScale)
}

@Composable
private fun RecommendedCard(manga: MangaItem, sourceUrl: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(BrowsePanel, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SourceCover(manga, sourceUrl, Modifier.size(64.dp, 84.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(manga.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
            val metadata = listOfNotNull(
                manga.latestChapter,
                manga.rating?.let { "★ $it" },
                manga.chapterCount?.let { "$it chapters" }
            ).joinToString(" · ")
            if (metadata.isNotBlank()) Text(metadata, color = BrowseAccent, style = MaterialTheme.typography.labelSmall)
            Text(manga.sourceName, color = BrowseMuted, style = MaterialTheme.typography.labelSmall)
            Text(plainText(manga.description), color = BrowseMuted, maxLines = 2, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.Default.ChevronRight, null, tint = BrowseMuted)
    }
}

@Composable
private fun RecommendationSkeleton() {
    Row(
        Modifier.fillMaxWidth().background(BrowsePanel, RoundedCornerShape(12.dp)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(64.dp, 84.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF363945)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth(0.7f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF363945)))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(0.45f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF363945)))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(0.9f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF363945)))
        }
    }
}

private fun plainText(raw: String): String = raw
    .replace(Regex("<[^>]+>"), " ")
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace(Regex("\\s+"), " ")
    .trim()

private fun stableId(kind: String, source: String, remoteId: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest("$source|$remoteId".toByteArray())
    val hash = bytes.take(16).joinToString("") { "%02x".format(it) }
    return "${kind}_${source.take(24).replace(Regex("[^A-Za-z0-9_-]"), "_")}_$hash"
}
