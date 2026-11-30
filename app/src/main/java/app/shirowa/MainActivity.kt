package app.shirowa

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import app.shirowa.data.*
import app.shirowa.ui.MangaCover
import app.shirowa.ui.SourceBrowseScreen
import app.shirowa.downloads.DownloadCheckpoint
import app.shirowa.downloads.OfflineDownloadScheduler
import app.shirowa.importer.ArchiveImporter
import app.shirowa.importer.ArchiveEntrySafety
import app.shirowa.prefs.ReaderPreferences
import app.shirowa.prefs.ReaderSettings
import app.shirowa.reader.readerProgress
import app.shirowa.reader.ReaderImagePolicy
import app.shirowa.reader.TallImageBounds
import app.shirowa.reader.TallImageRegionDecoder
import app.shirowa.reader.TallImageTilePlan
import app.shirowa.reader.TallImageTileRegion
import app.shirowa.storage.ChapterFileStore
import app.shirowa.storage.StorageUsage
import app.shirowa.storage.StorageUsageSummary
import app.shirowa.storage.LibraryBackupService
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.util.UUID
import java.io.File
import java.net.URI

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1A1C24)
private val Accent = Color(0xFFB69CFF)
private val Muted = Color(0xFF9A9BA8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = ShirowaDatabaseProvider.getInstance(applicationContext)
        val repository = LibraryRepository(db)
        setContent { ShirowaApp(repository, ReaderPreferences(applicationContext)) }
    }
}

@Composable
fun ShirowaApp(repository: LibraryRepository, preferences: ReaderPreferences) {
    var tab by remember { mutableStateOf("Library") }
    var selected by remember { mutableStateOf<LibraryItem?>(null) }
    var reading by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var downloadTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var chapterImportTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var requestedChapterId by remember { mutableStateOf<String?>(null) }
    val library by repository.library().collectAsState(initial = emptyList())
    val history by repository.history().collectAsState(initial = emptyList())
    val downloads by repository.downloads().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val backupService = remember { LibraryBackupService(context.filesDir, context.contentResolver, repository, preferences) }
    val backupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            notice = "Exporting library backup…"
            try {
                val result = backupService.export(uri)
                notice = "Backup exported · ${result.titleCount} titles, ${result.chapterCount} chapters, ${result.pageCount} pages (${formatStorageBytes(result.pageBytes)})."
            } catch (failure: Exception) {
                notice = "Backup export failed: ${failure.message ?: "unknown error"}. The destination may contain a partial ZIP; delete it before retrying."
            }
        }
    }
    val backupRestoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            notice = "Restoring backup…"
            try {
                val result = backupService.restore(uri)
                notice = if (result.settingsRestored) {
                    "Backup restored · ${result.titleCount} titles, ${result.chapterCount} chapters, ${result.pageCount} pages (${formatStorageBytes(result.pageBytes)}). Existing library entries were kept."
                } else {
                    "Library restored (${result.titleCount} titles, ${result.chapterCount} chapters), but reader settings could not be saved. Existing entries were kept."
                }
            } catch (failure: Exception) {
                notice = "Restore failed: ${failure.message ?: "unknown error"}. If failure occurred after database commit, restored titles may already be in your library; check before retrying."
            }
        }
    }
    val importer = remember { ArchiveImporter(context.contentResolver, context.filesDir) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                val name = context.displayName(uri) ?: "Imported.cbz"
                val (manga, chapter) = importer.import(uri, name)
                try {
                    repository.addImported(manga, chapter)
                } catch (failure: Exception) {
                    importer.discard(chapter)
                    throw failure
                }
                notice = "Imported ${manga.title} · ${chapter.pages().size} pages"
            } catch (e: Exception) {
                notice = e.message ?: "Import failed"
            }
        }
    }
    val chapterPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val target = chapterImportTarget
        chapterImportTarget = null
        if (uri != null && target != null) scope.launch {
            try {
                val name = context.displayName(uri) ?: "Chapter.cbz"
                val chapter = importer.importChapter(uri, name, target.id)
                try {
                    repository.addChapterToManga(chapter)
                } catch (failure: Exception) {
                    importer.discard(chapter)
                    throw failure
                }
                selected = target.copy(latestChapter = chapter.name)
                notice = "Added ${chapter.name} · ${chapter.pages().size} pages to ${target.title}"
            } catch (e: Exception) {
                notice = e.message ?: "Chapter import failed"
            }
        }
    }

    androidx.activity.compose.BackHandler(enabled = reading || selected != null) {
        if (reading) reading = false
        else selected = null
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Ink, surface = Panel, primary = Accent,
        onBackground = Color.White, onSurface = Color.White,
        secondary = Color(0xFF8CD8C5)
    )) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            when {
                reading && selected != null -> ReaderScreen(
                    item = selected!!, initialChapterId = requestedChapterId,
                    repository = repository, preferences = preferences,
                    onBack = { reading = false },
                    onChapterChanged = { chapterId, chapterName -> selected = selected?.copy(lastReadChapter = chapterName, lastReadChapterId = chapterId) }
                )
                selected != null -> DetailScreen(
                    item = selected!!,
                    chapters = repository.chapters(selected!!.id).collectAsState(initial = emptyList()).value,
                    onBack = { selected = null },
                    onRead = { requestedChapterId = null; reading = true },
                    onReadChapter = { chapterId -> requestedChapterId = chapterId; reading = true },
                    onAddChapter = {
                        chapterImportTarget = selected
                        chapterPicker.launch(arrayOf("application/zip", "application/x-rar-compressed", "application/vnd.rar", "*/*"))
                    },
                    onDownload = { downloadTarget = selected },
                    onDeleteChapter = { chapter ->
                        val current = selected!!
                        scope.launch {
                            repository.deleteChapterAndUpdateManga(chapter.mangaId, chapter.id, chapter.name)
                            ChapterFileStore.delete(context.filesDir, chapter)
                            repository.getDownload(chapter.id)?.let { repository.deleteDownload(chapter.id) }
                            val remaining = repository.getChapters(current.id)
                            val clearedProgress = current.lastReadChapterId == chapter.id ||
                                (current.lastReadChapterId.isBlank() && current.lastReadChapter == chapter.name)
                            selected = current.copy(
                                latestChapter = remaining.maxByOrNull { it.importedAt }?.name.orEmpty(),
                                lastReadChapter = if (clearedProgress) "" else current.lastReadChapter,
                                lastReadChapterId = if (clearedProgress) "" else current.lastReadChapterId,
                                lastReadAt = if (clearedProgress) 0L else current.lastReadAt
                            )
                            notice = "Deleted ${chapter.name}"
                        }
                    },
                    onFavorite = {
                        val item = selected!!
                        scope.launch { repository.favorite(item.id, !item.isFavorite) }
                        selected = item.copy(isFavorite = !item.isFavorite)
                    },
                    onDeleteManga = {
                        val current = selected!!
                        scope.launch {
                            val chapters = repository.getChapters(current.id)
                            repository.deleteManga(current)
                            app.shirowa.storage.ChapterFileStore.deleteManga(context.filesDir, current.id)
                            // Clean any orphaned download payloads for this title.
                            downloads.filter { it.mangaId == current.id }.forEach { task ->
                                OfflineDownloadScheduler.cancel(context, task.id)
                                app.shirowa.storage.ChapterFileStore.deleteDownload(context.filesDir, task.id)
                            }
                            chapters.forEach { app.shirowa.storage.ChapterFileStore.delete(context.filesDir, it) }
                            selected = null
                            notice = "Deleted ${current.title}"
                        }
                    }
                )
                else -> Scaffold(
                    containerColor = Ink,
                    snackbarHost = { SnackbarHost(remember { SnackbarHostState() }) },
                    bottomBar = {
                        NavigationBar(containerColor = Panel) {
                            listOf("Library", "Browse", "History", "Downloads", "Settings").forEach { label ->
                                NavigationBarItem(
                                    selected = tab == label, onClick = { tab = label },
                                    icon = { Icon(when (label) {
                                        "Browse" -> Icons.Default.Explore
                                        "History" -> Icons.Default.History
                                        "Downloads" -> Icons.Default.Download
                                        "Settings" -> Icons.Default.Settings
                                        else -> Icons.Default.CollectionsBookmark
                                    }, contentDescription = label) }, label = { Text(label) }
                                )
                            }
                        }
                    }
                ) { padding ->
                    when (tab) {
                        "Library" -> LibraryScreen(library, Modifier.padding(padding),
                            onSelect = { selected = it }, onImport = { picker.launch(arrayOf("*/*")) })
                        "Browse" -> SourceBrowseScreen(
                            repository = repository,
                            modifier = Modifier.padding(padding),
                            onReadChapter = { item, chapterId ->
                                selected = item
                                requestedChapterId = chapterId
                                reading = true
                            },
                            onOpenOnlineReader = { item, chapterId ->
                                selected = item
                                requestedChapterId = chapterId
                                reading = true
                            }
                        )
                        "History" -> HistoryScreen(history, Modifier.padding(padding), onSelect = { selected = it })
                        "Downloads" -> DownloadsScreen(
                            downloads = downloads,
                            modifier = Modifier.padding(padding),
                            onPause = { id ->
                                OfflineDownloadScheduler.pause(context, id)
                                scope.launch { repository.pauseDownload(id) }
                            },
                            onCancel = { id ->
                                scope.launch {
                                    repository.cancelDownload(id)
                                    OfflineDownloadScheduler.cancel(context, id)
                                }
                            },
                            onRetry = { task ->
                                scope.launch {
                                    repository.setDownloadStatus(task.id, DownloadStatus.QUEUED)
                                    OfflineDownloadScheduler.resume(context, task.id)
                                }
                            },
                            onDelete = { task ->
                                OfflineDownloadScheduler.cancel(context, task.id)
                                scope.launch {
                                    repository.getChapters(task.mangaId).firstOrNull { it.id == task.id }?.let { chapter ->
                                        repository.deleteChapterAndUpdateManga(task.mangaId, chapter.id, chapter.name)
                                        ChapterFileStore.delete(context.filesDir, chapter)
                                    } ?: ChapterFileStore.deleteDownload(context.filesDir, task.id)
                                    repository.deleteDownload(task.id)
                                }
                            }
                        )
                        else -> SettingsScreen(
                            Modifier.padding(padding), preferences,
                            onExportBackup = { backupExportLauncher.launch("Shirowa-Backup.zip") },
                            onRestoreBackup = { backupRestoreLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
                        )
                    }
                }
            }
            if (downloadTarget != null) {
                DownloadDialog(
                    item = downloadTarget!!,
                    repository = repository,
                    onDismiss = { downloadTarget = null },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onQueued = { chapterName, pageCount ->
                        downloadTarget = null
                        notice = "Queued $chapterName · $pageCount pages. The download continues in the background."
                    }
                )
            }
            if (notice != null) {
                AlertDialog(onDismissRequest = { notice = null }, confirmButton = {
                    TextButton(onClick = { notice = null }) { Text("OK") }
                }, title = { Text("Shirowa") }, text = { Text(notice!!) })
            }
        }
    }
}

private fun Context.displayName(uri: Uri): String? = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun Header(title: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LibraryScreen(items: List<LibraryItem>, modifier: Modifier, onSelect: (LibraryItem) -> Unit, onImport: () -> Unit) {
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("shirowa", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("your reading space", color = Muted)
            }
            FilledTonalButton(onClick = onImport) { Icon(Icons.Default.FileOpen, null); Text("  Import") }
        }
        Text("YOUR LIBRARY  ·  ${items.size} TITLES", color = Muted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        if (items.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Default.AutoStories, null, tint = Accent, modifier = Modifier.size(54.dp))
                Spacer(Modifier.height(16.dp)); Text("Your library is waiting", fontWeight = FontWeight.SemiBold)
                Text("Import a CBZ or CBR archive to start reading.", color = Muted)
                Spacer(Modifier.height(18.dp)); Button(onClick = onImport) { Text("Import archive") }
            }
        } else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.id }) { LibraryRow(it) { onSelect(it) } }
        }
    }
}

@Composable
private fun LibraryRow(item: LibraryItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        MangaCover(
            coverUrl = item.coverUrl,
            title = item.title,
            sourceUrl = item.sourceUrl,
            modifier = Modifier.size(58.dp, 76.dp).clip(RoundedCornerShape(9.dp))
        )
        Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) {
            Text(item.title, fontWeight = FontWeight.SemiBold)
            Text(item.lastReadChapter.ifBlank { item.latestChapter.ifBlank { "No chapters added" } }, color = Muted, style = MaterialTheme.typography.bodySmall)
            Text(item.sourceName, color = Accent, style = MaterialTheme.typography.labelSmall)
        }
        Icon(Icons.Default.ChevronRight, null, tint = Muted)
    }
}

@Composable
private fun DetailScreen(
    item: LibraryItem,
    chapters: List<ChapterEntity>,
    onBack: () -> Unit,
    onRead: () -> Unit,
    onReadChapter: (String) -> Unit,
    onAddChapter: () -> Unit,
    onDownload: () -> Unit,
    onDeleteChapter: (ChapterEntity) -> Unit,
    onFavorite: () -> Unit,
    onDeleteManga: () -> Unit
) {
    var pendingDelete by remember(item.id) { mutableStateOf<ChapterEntity?>(null) }
    var confirmDeleteManga by remember(item.id) { mutableStateOf(false) }
    val orderedChapters = remember(chapters) {
        chapters.sortedWith { a, b -> ArchiveEntrySafety.compareNatural(a.name, b.name) }
    }
    val hasSavedProgress = orderedChapters.any { it.id == item.lastReadChapterId } ||
        (item.lastReadChapterId.isBlank() && item.lastReadChapter.isNotBlank() && orderedChapters.any { it.name == item.lastReadChapter })
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }; Text("TITLE DETAILS", color = Muted)
        }
        MangaCover(
            coverUrl = item.coverUrl,
            title = item.title,
            sourceUrl = item.sourceUrl,
            modifier = Modifier.fillMaxWidth().height(160.dp).padding(horizontal = 20.dp),
            shape = RoundedCornerShape(20.dp)
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(22.dp)) {
            Text(item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(item.sourceName, color = Accent); Spacer(Modifier.height(12.dp))
            Text(item.description.ifBlank { "No description available." }, color = Muted)
            Spacer(Modifier.height(18.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onRead, enabled = chapters.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Icon(if (hasSavedProgress) Icons.Default.PlayArrow else Icons.Default.PlayCircleOutline, null)
                    Text(if (hasSavedProgress) "  Continue" else "  Start reading")
                }
                OutlinedButton(onClick = onDownload) { Icon(Icons.Default.Download, null); Text("  Download") }
                OutlinedButton(onClick = onFavorite) { Icon(if (item.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null) }
                OutlinedButton(onClick = { confirmDeleteManga = true }) { Icon(Icons.Default.DeleteOutline, "Delete title", tint = MaterialTheme.colorScheme.error) }
            }
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("CHAPTERS  ·  ${chapters.size}", color = Muted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onAddChapter) { Icon(Icons.Default.Add, null); Text(" Add chapter") }
            }
            if (chapters.isEmpty()) Text("Import a CBZ/CBR archive to add chapters.", color = Muted, modifier = Modifier.padding(top = 12.dp))
            orderedChapters.forEach { chapter ->
                val pageCount = chapter.pages().size
                val progress = readerProgress(chapter.currentPage, pageCount)
                val isLastRead = chapter.id == item.lastReadChapterId ||
                    (item.lastReadChapterId.isBlank() && chapter.name == item.lastReadChapter)
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(chapter.name, fontWeight = FontWeight.Medium)
                            if (isLastRead) Text("LAST READ", color = Accent, style = MaterialTheme.typography.labelSmall)
                        }
                        Text("Page ${progress.pageNumber} / $pageCount · ${progress.percent}%", color = Muted, style = MaterialTheme.typography.labelSmall)
                        if (pageCount > 0) {
                            LinearProgressIndicator(
                                progress = { progress.fraction },
                                modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
                                trackColor = Color(0xFF343642)
                            )
                        }
                    }
                    TextButton(onClick = { onReadChapter(chapter.id) }) { Text(if (isLastRead) "Continue" else "Read") }
                    IconButton(onClick = { pendingDelete = chapter }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete ${chapter.name}", tint = Muted)
                    }
                }
            }
        }
    }
    if (confirmDeleteManga) {
        AlertDialog(
            onDismissRequest = { confirmDeleteManga = false },
            title = { Text("Delete title?") },
            text = { Text("\"${item.title}\" and all its chapters, pages, and downloads will be removed from this device. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmDeleteManga = false; onDeleteManga() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDeleteManga = false }) { Text("Cancel") } }
        )
    }
    pendingDelete?.let { chapter ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete chapter?") },
            text = { Text("${chapter.name} and its locally stored pages will be deleted from this device.") },
            confirmButton = {
                TextButton(onClick = { pendingDelete = null; onDeleteChapter(chapter) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Keep") } }
        )
    }
}

@Composable
private fun DownloadDialog(
    item: LibraryItem,
    repository: LibraryRepository,
    onDismiss: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onQueued: (String, Int) -> Unit
) {
    var chapterName by remember(item.id) { mutableStateOf("Chapter 1") }
    var urlsText by remember(item.id) { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var queueing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val urls = urlsText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    AlertDialog(
        onDismissRequest = { if (!queueing) onDismiss() },
        title = { Text("Download for offline reading") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${item.title} · paste direct image URLs from a source you are allowed to download.", color = Muted)
                OutlinedTextField(value = chapterName, onValueChange = { chapterName = it }, label = { Text("Chapter name") }, singleLine = true)
                OutlinedTextField(
                    value = urlsText,
                    onValueChange = { urlsText = it },
                    label = { Text("Image URLs · one per line") },
                    placeholder = { Text("https://example.org/page-001.jpg\nhttps://example.org/page-002.jpg") },
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier.fillMaxWidth()
                )
                status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("HTTPS only · up to 500 pages · 100 MB per page · background queue", color = Muted, style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            Button(
                enabled = !queueing && chapterName.isNotBlank() && urls.isNotEmpty(),
                onClick = {
                    val cleanName = chapterName.trim()
                    val invalid = urls.firstOrNull { raw ->
                        runCatching {
                            val uri = URI(raw)
                            !uri.scheme.equals("https", true) || uri.host.isNullOrBlank()
                        }.getOrDefault(true)
                    }
                    if (invalid != null) {
                        status = "Every page URL must be a valid HTTPS URL."
                    } else if (urls.size > 500) {
                        status = "A chapter can contain at most 500 pages."
                    } else {
                        onRequestNotificationPermission()
                        queueing = true
                        status = null
                        scope.launch {
                            // Duplicate-download prevention: don't queue a chapter already active.
                            repository.findActiveDownload(item.id, cleanName)?.let {
                                status = "This chapter is already downloading or queued."
                                queueing = false
                                return@launch
                            }
                            val id = UUID.randomUUID().toString()
                            try {
                                val task = DownloadEntity(
                                    id = id,
                                    mangaId = item.id,
                                    mangaTitle = item.title,
                                    chapterName = cleanName,
                                    pageUrls = urls.joinToString("\n"),
                                    totalPages = urls.size
                                )
                                repository.addDownload(task)
                                OfflineDownloadScheduler.enqueue(context, id)
                                onQueued(cleanName, urls.size)
                            } catch (failure: Exception) {
                                repository.deleteDownload(id)
                                status = failure.message ?: "Could not queue download."
                                queueing = false
                            }
                        }
                    }
                }
            ) { Text(if (queueing) "Adding…" else "Add to downloads") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !queueing) { Text("Close") } }
    )
}

@Composable
private fun BrowseScreen(modifier: Modifier) {
    Column(modifier.fillMaxSize()) {
        Header("Browse", "Connect authorized catalog providers")
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Explore, null, tint = Accent, modifier = Modifier.size(48.dp)); Spacer(Modifier.height(12.dp))
            Text("No source providers connected"); Text("Local archive reading is ready. Online catalog adapters are a separate integration.", color = Muted)
        }
    }
}

@Composable
private fun HistoryScreen(items: List<LibraryItem>, modifier: Modifier, onSelect: (LibraryItem) -> Unit) {
    Column(modifier.fillMaxSize()) {
        Header("Continue reading", "Recently opened chapters · newest first")
        if (items.isEmpty()) {
            Text("Nothing in your reading history yet.", color = Muted, modifier = Modifier.padding(22.dp))
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.id }) { item ->
                    Row(
                        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp))
                            .clickable { onSelect(item) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MangaCover(
                            coverUrl = item.coverUrl,
                            title = item.title,
                            sourceUrl = item.sourceUrl,
                            modifier = Modifier.size(54.dp, 70.dp).clip(RoundedCornerShape(9.dp))
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.title, fontWeight = FontWeight.SemiBold)
                            Text(item.lastReadChapter, color = Muted, style = MaterialTheme.typography.bodySmall)
                            Text(formatLastRead(item.lastReadAt), color = Accent, style = MaterialTheme.typography.labelSmall)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = Muted)
                    }
                }
            }
        }
    }
}

private fun formatLastRead(timestamp: Long): String {
    if (timestamp <= 0L) return "Reading history"
    return java.text.SimpleDateFormat("MMM d · h:mm a", java.util.Locale.getDefault())
        .format(java.util.Date(timestamp))
}

@Composable
private fun DownloadsScreen(
    downloads: List<DownloadEntity>,
    modifier: Modifier,
    onPause: (String) -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (DownloadEntity) -> Unit,
    onDelete: (DownloadEntity) -> Unit
) {
    Column(modifier.fillMaxSize()) {
        Header("Downloads", "Background chapters · ${downloads.size} tasks")
        if (downloads.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Download, null, tint = Accent, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("No downloads yet", fontWeight = FontWeight.SemiBold)
                    Text("Queued chapters will appear here.", color = Muted)
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(downloads, key = { it.id }) { task ->
                    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(14.dp)) {
                        Text(task.mangaTitle, fontWeight = FontWeight.SemiBold)
                        Text(task.chapterName, color = Muted, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        val progress = DownloadCheckpoint.progress(task.completedPages, task.totalPages)
                        LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(5.dp))
                        Text(
                            when (task.status) {
                                DownloadStatus.QUEUED -> if (task.errorMessage.isBlank()) "Waiting for network or download slot" else "Retrying · ${task.errorMessage}"
                                DownloadStatus.RUNNING -> "Downloading ${task.completedPages} / ${task.totalPages} pages"
                                DownloadStatus.COMPLETED -> "Available offline · ${task.totalPages} pages"
                                DownloadStatus.PAUSED -> "Paused · ${task.completedPages} pages saved; resume to continue"
                                DownloadStatus.CANCELLED -> "Cancelled · resume to continue"
                                else -> "Failed · ${task.errorMessage}"
                            },
                            color = if (task.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.QUEUED) {
                                TextButton(onClick = { onPause(task.id) }) { Text("Pause") }
                                TextButton(onClick = { onCancel(task.id) }) { Text("Cancel") }
                            }
                            if (task.status == DownloadStatus.PAUSED || task.status == DownloadStatus.FAILED || task.status == DownloadStatus.CANCELLED) {
                                TextButton(onClick = { onRetry(task) }) { Text(if (task.status == DownloadStatus.FAILED) "Retry" else "Resume") }
                            }
                            TextButton(onClick = { onDelete(task) }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(modifier: Modifier, preferences: ReaderPreferences, onExportBackup: () -> Unit, onRestoreBackup: () -> Unit) {
    val settings by preferences.settings.collectAsState(initial = ReaderSettings())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pageSpacing by remember(settings.pageSpacingDp) { mutableFloatStateOf(settings.pageSpacingDp.toFloat()) }
    var storageUsage by remember { mutableStateOf<StorageUsageSummary?>(null) }
    var refreshingStorage by remember { mutableStateOf(false) }
    var storageError by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    fun refreshStorage() {
        scope.launch {
            refreshingStorage = true
            storageError = null
            try {
                storageUsage = withContext(Dispatchers.IO) { StorageUsage.measure(context.filesDir) }
            } catch (failure: Exception) {
                storageError = failure.message ?: "Could not read storage usage."
            } finally {
                refreshingStorage = false
            }
        }
    }

    LaunchedEffect(context.filesDir) { refreshStorage() }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Settings", "Reader, backup & storage")
        SettingSwitch("Vertical webtoon scrolling", "Stack pages from top to bottom", settings.verticalReading) { scope.launch { preferences.setVertical(it) } }
        SettingSwitch("Fit pages to width", "Use the available screen width", settings.fitWidth) { scope.launch { preferences.setFitWidth(it) } }
        SettingSwitch("Keep screen awake", "Prevent display sleep while reading", settings.keepScreenAwake) { scope.launch { preferences.setKeepAwake(it) } }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Page spacing", fontWeight = FontWeight.SemiBold)
                    Text("Gap between pages in the reader", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                Text("${pageSpacing.roundToInt()} dp", color = Accent, fontWeight = FontWeight.SemiBold)
            }
            Slider(
                value = pageSpacing,
                onValueChange = { pageSpacing = it },
                valueRange = 0f..24f,
                steps = 23,
                onValueChangeFinished = {
                    scope.launch { preferences.setPageSpacing(pageSpacing.roundToInt()) }
                }
            )
        }
        HorizontalDivider(color = Panel)
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Library backup", fontWeight = FontWeight.SemiBold)
            Text("Export titles, chapters, page images, reading history and reader settings. Download queue URLs are not included.", color = Muted, style = MaterialTheme.typography.bodySmall)
            Button(onClick = onExportBackup, modifier = Modifier.fillMaxWidth()) { Text("Export backup ZIP") }
            OutlinedButton(onClick = onRestoreBackup, modifier = Modifier.fillMaxWidth()) { Text("Restore backup ZIP") }
            Text("Restore adds copies of backed-up titles and keeps your current library. Restored IDs are regenerated.", color = Muted, style = MaterialTheme.typography.labelSmall)
        }
        HorizontalDivider(color = Panel)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Reset reader settings", fontWeight = FontWeight.SemiBold)
                Text("Return reader toggles and page spacing to defaults", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = { confirmReset = true }) { Text("Reset") }
        }
        if (confirmReset) {
            AlertDialog(
                onDismissRequest = { confirmReset = false },
                title = { Text("Reset reader settings?") },
                text = { Text("Vertical reading, fit-to-width, keep-screen-awake and page spacing will return to their default values. Your library and reading progress will not be changed.") },
                confirmButton = { TextButton(onClick = { confirmReset = false; scope.launch { preferences.resetDefaults() } }) { Text("Reset settings") } },
                dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } }
            )
        }
        HorizontalDivider(color = Panel)
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Storage usage", fontWeight = FontWeight.SemiBold)
                Text("Files stored inside Shirowa", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { refreshStorage() }, enabled = !refreshingStorage) {
                if (refreshingStorage) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                }
                Text(" Refresh")
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (storageUsage == null && refreshingStorage) {
                    Text("Calculating storage usage…", color = Muted)
                } else if (storageUsage != null) {
                    StorageUsageRow("Library", formatStorageBytes(storageUsage!!.libraryBytes), "${storageUsage!!.libraryFiles} files")
                    StorageUsageRow("Downloads", formatStorageBytes(storageUsage!!.downloadBytes), "${storageUsage!!.downloadFiles} files")
                    StorageUsageRow("Temporary download data", formatStorageBytes(storageUsage!!.temporaryDownloadBytes), "Incomplete .part files")
                    HorizontalDivider(color = Color(0xFF343642))
                    StorageUsageRow("Total", formatStorageBytes(storageUsage!!.totalBytes), "App-private content")
                } else {
                    Text(storageError ?: "Storage usage is not available.", color = Muted)
                }
                storageError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }
        val appVersion = remember(context) {
            try {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
            } catch (_: Exception) { "unknown" }
        }
        Text("Shirowa · $appVersion", color = Muted, modifier = Modifier.padding(20.dp))
    }
}

@Composable
private fun StorageUsageRow(label: String, value: String, detail: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.Medium)
            Text(detail, color = Muted, style = MaterialTheme.typography.labelSmall)
        }
        Text(value, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

private fun formatStorageBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return "%.1f %s".format(java.util.Locale.ROOT, value, units[unit])
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(description, color = Muted, style = MaterialTheme.typography.bodySmall) }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ReaderPage(
    path: String,
    imageLoader: ImageLoader,
    modifier: Modifier,
    contentScale: ContentScale
) {
    var failed by remember(path) { mutableStateOf(false) }
    var retryCount by remember(path) { mutableIntStateOf(0) }
    val context = LocalContext.current
    val request = remember(path, retryCount, context) {
        ImageRequest.Builder(context)
            .data(File(path))
            .memoryCachePolicy(
                if (ReaderImagePolicy.MEMORY_CACHE_ENABLED) CachePolicy.ENABLED else CachePolicy.DISABLED
            )
            .diskCachePolicy(
                if (ReaderImagePolicy.DISK_CACHE_ENABLED) CachePolicy.ENABLED else CachePolicy.DISABLED
            )
            .memoryCacheKey(ReaderImagePolicy.requestKey(path, retryCount))
            .crossfade(false)
            .build()
    }
    if (failed) {
        Column(
            modifier = modifier
                .heightIn(min = 132.dp)
                .background(Panel)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.BrokenImage, contentDescription = null, tint = Muted)
            Spacer(Modifier.height(6.dp))
            Text("This page could not be decoded", color = Muted, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { retryCount += 1; failed = false }) { Text("Retry page") }
        }
    } else {
        AsyncImage(
            model = request,
            imageLoader = imageLoader,
            contentDescription = "Manhwa page",
            modifier = modifier,
            contentScale = contentScale,
            onError = { failed = true }
        )
    }
}

private data class TallPageLoadState(
    val bounds: TallImageBounds? = null,
    val error: String? = null,
    val loading: Boolean = true
)

@Composable
private fun TallImagePage(
    path: String,
    imageLoader: ImageLoader,
    modifier: Modifier,
    fitWidth: Boolean
) {
    var retryCount by remember(path) { mutableIntStateOf(0) }
    var useStandardDecoder by remember(path) { mutableStateOf(false) }
    val loadState by produceState(
        initialValue = TallPageLoadState(),
        key1 = path,
        key2 = retryCount
    ) {
        value = TallPageLoadState(loading = true)
        val result = withContext(Dispatchers.IO) {
            try {
                TallPageLoadState(bounds = TallImageRegionDecoder.readBounds(path), loading = false)
            } catch (failure: Exception) {
                TallPageLoadState(error = failure.message ?: "Could not read image dimensions.", loading = false)
            }
        }
        value = result
    }

    val bounds = loadState.bounds
    val supportedRegionFormat = bounds != null &&
        bounds.mimeType in setOf("image/jpeg", "image/png", "image/webp") && !bounds.isAnimated
    val useCoilForPage = bounds != null && (
        useStandardDecoder ||
            bounds.height <= TallImageTilePlan.DEFAULT_TILE_HEIGHT_PX * 2 ||
            bounds.isAnimated
        )
    if (useCoilForPage) {
        ReaderPage(
            path = path,
            imageLoader = imageLoader,
            modifier = modifier,
            contentScale = if (fitWidth) ContentScale.FillWidth else ContentScale.Inside
        )
    } else if (loadState.loading) {
        Box(modifier.fillMaxWidth().heightIn(min = 180.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Accent)
        }
    } else if (bounds == null) {
        Column(
            modifier = modifier.fillMaxWidth().heightIn(min = 150.dp).background(Panel).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(loadState.error ?: "This page could not be inspected.", color = Muted, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { retryCount += 1 }) { Text("Retry page") }
        }
    } else if (!supportedRegionFormat) {
        Column(
            modifier = modifier.fillMaxWidth().heightIn(min = 160.dp).background(Panel).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("This tall image format cannot be region-decoded safely.", color = Muted, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { useStandardDecoder = true }) { Text("Try standard decoder · higher memory use") }
        }
    } else {
        val regions = remember(bounds) { bounds!!.regions }
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val maxWidthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
            val displayWidthPx = if (fitWidth) maxWidthPx else minOf(maxWidthPx, bounds.width).coerceAtLeast(1)
            val displayWidthDp = with(density) { displayWidthPx.toDp() }
            val sampleSize = remember(bounds.width, displayWidthPx) {
                TallImageTilePlan.sampleSize(bounds.width, displayWidthPx)
            }
            Column(Modifier.fillMaxWidth()) {
                regions.forEachIndexed { index, region ->
                    val tileHeight = TallImageTilePlan.displayHeightDp(
                        region.height,
                        bounds.width,
                        displayWidthDp.value
                    ).dp
                    SubsampledPageTile(
                        path = path,
                        region = region,
                        sampleSize = sampleSize,
                        displayWidth = displayWidthDp,
                        tileHeight = tileHeight,
                        tileIndex = index,
                        retryToken = retryCount,
                        onRetry = { retryCount += 1 },
                        onUseStandardDecoder = { useStandardDecoder = true }
                    )
                }
            }
        }
    }
}

@Composable
private fun SubsampledPageTile(
    path: String,
    region: TallImageTileRegion,
    sampleSize: Int,
    displayWidth: androidx.compose.ui.unit.Dp,
    tileHeight: androidx.compose.ui.unit.Dp,
    tileIndex: Int,
    retryToken: Int,
    onRetry: () -> Unit,
    onUseStandardDecoder: () -> Unit
) {
    val view = LocalView.current
    var isVisible by remember(path, region.top) { mutableStateOf(false) }
    var bitmap by remember(path, region.top) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(path, region.top) { mutableStateOf(false) }

    LaunchedEffect(path, region.top, sampleSize, isVisible, retryToken) {
        if (!isVisible) {
            bitmap = null
            failed = false
        } else {
            failed = false
            var decodedForCleanup: Bitmap? = null
            try {
                val decoded = withContext(NonCancellable + Dispatchers.IO) {
                    TallImageRegionDecoder.decodeRegion(path, region, sampleSize)
                        .also { decodedForCleanup = it }
                }
                if (currentCoroutineContext().isActive) {
                    bitmap = decoded
                    decodedForCleanup = null
                } else {
                    decodedForCleanup?.takeUnless { it.isRecycled }?.recycle()
                    decodedForCleanup = null
                }
            } catch (cancelled: CancellationException) {
                decodedForCleanup?.takeUnless { it.isRecycled }?.recycle()
                throw cancelled
            } catch (_: Exception) {
                decodedForCleanup?.takeUnless { it.isRecycled }?.recycle()
                decodedForCleanup = null
                failed = true
            }
        }
    }

    DisposableEffect(bitmap) {
        onDispose {
            bitmap?.takeUnless { it.isRecycled }?.recycle()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(tileHeight)
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInRoot()
                isVisible = bounds.bottom > 0f && bounds.top < view.height.toFloat()
            },
        contentAlignment = Alignment.Center
    ) {
        val currentBitmap = bitmap
        when {
            currentBitmap != null && !currentBitmap.isRecycled -> Image(
                bitmap = currentBitmap.asImageBitmap(),
                contentDescription = "Manhwa page tile ${tileIndex + 1}",
                modifier = Modifier.width(displayWidth).height(tileHeight),
                contentScale = ContentScale.FillBounds
            )
            failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Could not decode page section ${tileIndex + 1}.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onRetry) { Text("Retry") }
                    TextButton(onClick = onUseStandardDecoder) { Text("Try standard decoder") }
                }
            }
            isVisible -> CircularProgressIndicator(color = Accent, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun ReaderScreen(
    item: LibraryItem,
    initialChapterId: String?,
    repository: LibraryRepository,
    preferences: ReaderPreferences,
    onBack: () -> Unit,
    onChapterChanged: (chapterId: String, chapterName: String) -> Unit
) {
    val chapterRows by repository.chapters(item.id).collectAsState(initial = emptyList())
    val chapters = remember(chapterRows) {
        chapterRows.sortedWith { a, b -> ArchiveEntrySafety.compareNatural(a.name, b.name) }
    }
    val settings by preferences.settings.collectAsState(initial = ReaderSettings())
    var selectedChapterId by remember(item.id) {
        mutableStateOf(initialChapterId ?: item.lastReadChapterId.takeIf { it.isNotBlank() })
    }
    val selectedIndex = selectedChapterId?.let { id -> chapters.indexOfFirst { it.id == id } } ?: -1
    val lastReadIndex = if (selectedIndex < 0) chapters.indexOfFirst { it.name == item.lastReadChapter } else selectedIndex
    val chapterIndex = if (lastReadIndex >= 0) lastReadIndex else 0
    val chapter = chapters.getOrNull(chapterIndex)
    val pages = chapter?.pages().orEmpty()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = chapter?.currentPage ?: 0)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showChapterPicker by remember(item.id) { mutableStateOf(false) }
    var scrubPageIndex by remember(chapter?.id) { mutableIntStateOf(-1) }
    val imageLoader = remember(context) {
        ImageLoader.Builder(context).components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory())
            else add(GifDecoder.Factory())
        }.build()
    }

    DisposableEffect(imageLoader) {
        onDispose { imageLoader.shutdown() }
    }
    DisposableEffect(settings.keepScreenAwake) {
        val window = context.findActivity()?.window
        if (settings.keepScreenAwake) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    fun currentPageIndex(): Int =
        listState.firstVisibleItemIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))

    androidx.activity.compose.BackHandler(enabled = true) {
        scope.launch {
            chapter?.let {
                repository.recordReadingProgress(item.id, it.id, it.name, currentPageIndex())
            }
            onBack()
        }
    }

    fun switchChapter(target: ChapterEntity) {
        scope.launch {
            chapter?.let {
                repository.recordReadingProgress(item.id, it.id, it.name, currentPageIndex())
            }
            selectedChapterId = target.id
        }
    }

    LaunchedEffect(chapter?.id, listState) {
        val activeChapter = chapter ?: return@LaunchedEffect
        selectedChapterId = activeChapter.id
        onChapterChanged(activeChapter.id, activeChapter.name)
        listState.scrollToItem(activeChapter.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collectLatest { page ->
                repository.recordReadingProgress(
                    item.id,
                    activeChapter.id,
                    activeChapter.name,
                    page.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                )
            }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                scope.launch {
                    chapter?.let {
                        repository.recordReadingProgress(item.id, it.id, it.name, currentPageIndex())
                    }
                    onBack()
                }
            }) { Icon(Icons.Default.Close, "Close reader") }
            Column(Modifier.weight(1f)) {
                Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(chapter?.name ?: "No chapter", color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            IconButton(onClick = { showChapterPicker = true }, enabled = chapters.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Choose chapter")
            }
        }
        if (chapter == null || pages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("No readable pages in this chapter", color = Muted) }
        } else if (settings.verticalReading) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(settings.pageSpacingDp.dp)
            ) {
                itemsIndexed(pages, key = { index, path -> "$index:$path" }) { _, path ->
                    TallImagePage(
                        path = path,
                        imageLoader = imageLoader,
                        modifier = Modifier.fillMaxWidth(),
                        fitWidth = settings.fitWidth
                    )
                }
            }
        } else {
            LazyRow(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(settings.pageSpacingDp.dp)
            ) {
                itemsIndexed(pages, key = { index, path -> "$index:$path" }) { _, path ->
                    ReaderPage(
                        path = path,
                        imageLoader = imageLoader,
                        modifier = Modifier.fillParentMaxWidth().fillMaxHeight(),
                        contentScale = if (settings.fitWidth) ContentScale.FillWidth else ContentScale.Fit
                    )
                }
            }
        }
        val visiblePageIndex = listState.firstVisibleItemIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val displayedPageIndex = if (scrubPageIndex >= 0) scrubPageIndex else visiblePageIndex
        val progress = readerProgress(displayedPageIndex, pages.size)
        Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Page ${progress.pageNumber} / ${progress.pageCount} · ${progress.percent}%",
                    color = Muted,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f)
                )
                Text("${if (chapters.isEmpty()) 0 else chapterIndex + 1} / ${chapters.size} chapters", color = Muted, style = MaterialTheme.typography.labelSmall)
            }
            Slider(
                value = displayedPageIndex.toFloat(),
                onValueChange = { scrubPageIndex = it.roundToInt().coerceIn(0, (pages.size - 1).coerceAtLeast(0)) },
                onValueChangeFinished = {
                    val targetPage = scrubPageIndex
                    if (targetPage >= 0 && pages.isNotEmpty()) {
                        scope.launch {
                            listState.animateScrollToItem(targetPage.coerceIn(0, pages.lastIndex))
                            scrubPageIndex = -1
                        }
                    } else {
                        scrubPageIndex = -1
                    }
                },
                valueRange = 0f..(pages.lastIndex.coerceAtLeast(1)).toFloat(),
                enabled = pages.size > 1,
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { if (chapterIndex > 0) switchChapter(chapters[chapterIndex - 1]) }, enabled = chapterIndex > 0) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = null)
                    Text("Previous")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { if (pages.isNotEmpty()) scope.launch { listState.animateScrollToItem(0) } }, enabled = pages.isNotEmpty()) { Text("First page") }
                TextButton(onClick = { if (pages.isNotEmpty()) scope.launch { listState.animateScrollToItem(pages.lastIndex) } }, enabled = pages.isNotEmpty()) { Text("Last page") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { if (chapterIndex < chapters.lastIndex) switchChapter(chapters[chapterIndex + 1]) }, enabled = chapterIndex < chapters.lastIndex) {
                    Text("Next")
                    Icon(Icons.Default.ChevronRight, contentDescription = null)
                }
            }
        }
    }
    if (showChapterPicker) {
        AlertDialog(
            onDismissRequest = { showChapterPicker = false },
            title = { Text("Choose chapter") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(chapters, key = { it.id }) { candidate ->
                        val candidatePages = candidate.pages().size
                        val candidateProgress = readerProgress(candidate.currentPage, candidatePages)
                        val isCurrent = candidate.id == chapter?.id
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    showChapterPicker = false
                                    if (!isCurrent) switchChapter(candidate)
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(candidate.name, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.weight(1f))
                                if (isCurrent) Text("CURRENT", color = Accent, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                "Page ${candidateProgress.pageNumber} / ${candidateProgress.pageCount} · ${candidateProgress.percent}%",
                                color = Muted,
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (candidatePages > 0) {
                                LinearProgressIndicator(
                                    progress = { candidateProgress.fraction },
                                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
                                    trackColor = Color(0xFF343642)
                                )
                            }
                        }
                        HorizontalDivider(color = Color(0xFF343642))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showChapterPicker = false }) { Text("Close") } }
        )
    }
}
