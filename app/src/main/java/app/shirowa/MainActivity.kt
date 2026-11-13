package app.shirowa

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import coil.compose.AsyncImage
import app.shirowa.data.*
import app.shirowa.importer.ArchiveImporter
import app.shirowa.importer.OfflinePageDownloader
import app.shirowa.prefs.ReaderPreferences
import app.shirowa.prefs.ReaderSettings
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID
import java.io.File

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1A1C24)
private val Accent = Color(0xFFB69CFF)
private val Muted = Color(0xFF9A9BA8)
private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS chapters (id TEXT NOT NULL, mangaId TEXT NOT NULL, name TEXT NOT NULL, pagePaths TEXT NOT NULL, currentPage INTEGER NOT NULL, importedAt INTEGER NOT NULL, PRIMARY KEY(id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_chapters_mangaId ON chapters(mangaId)")
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = Room.databaseBuilder(applicationContext, ShirowaDatabase::class.java, "shirowa.db")
            .addMigrations(MIGRATION_1_2).build()
        val repository = LibraryRepository(db.libraryDao(), db.chapterDao())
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
    val library by repository.library().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val importer = remember { ArchiveImporter(context.contentResolver, context.filesDir) }
    val downloader = remember { OfflinePageDownloader(context.filesDir) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                val name = context.displayName(uri) ?: "Imported.cbz"
                val (manga, chapter) = importer.import(uri, name)
                repository.add(manga)
                repository.addChapter(chapter)
                notice = "Imported ${manga.title} · ${chapter.pages().size} pages"
            } catch (e: Exception) {
                notice = e.message ?: "Import failed"
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Ink, surface = Panel, primary = Accent,
        onBackground = Color.White, onSurface = Color.White,
        secondary = Color(0xFF8CD8C5)
    )) {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            when {
                reading && selected != null -> ReaderScreen(
                    item = selected!!, repository = repository, preferences = preferences,
                    onBack = { reading = false }
                )
                selected != null -> DetailScreen(
                    item = selected!!,
                    chapters = repository.chapters(selected!!.id).collectAsState(initial = emptyList()).value,
                    onBack = { selected = null },
                    onRead = { reading = true },
                    onDownload = { downloadTarget = selected },
                    onFavorite = {
                        val item = selected!!
                        scope.launch { repository.favorite(item.id, !item.isFavorite) }
                        selected = item.copy(isFavorite = !item.isFavorite)
                    }
                )
                else -> Scaffold(
                    containerColor = Ink,
                    snackbarHost = { SnackbarHost(remember { SnackbarHostState() }) },
                    bottomBar = {
                        NavigationBar(containerColor = Panel) {
                            listOf("Library", "Browse", "History", "Settings").forEach { label ->
                                NavigationBarItem(
                                    selected = tab == label, onClick = { tab = label },
                                    icon = { Icon(when (label) {
                                        "Browse" -> Icons.Default.Explore
                                        "History" -> Icons.Default.History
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
                        "Browse" -> BrowseScreen(Modifier.padding(padding))
                        "History" -> HistoryScreen(library, Modifier.padding(padding), onSelect = { selected = it })
                        else -> SettingsScreen(Modifier.padding(padding), preferences)
                    }
                }
            }
            if (downloadTarget != null) {
                DownloadDialog(
                    item = downloadTarget!!,
                    downloader = downloader,
                    repository = repository,
                    onDismiss = { downloadTarget = null },
                    onComplete = { chapterName, pageCount ->
                        downloadTarget = null
                        notice = "Downloaded $chapterName · $pageCount pages are available offline"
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
        Box(Modifier.size(58.dp, 76.dp).background(Color(0xFF343044), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MenuBook, null, tint = Accent, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) {
            Text(item.title, fontWeight = FontWeight.SemiBold)
            Text(item.lastReadChapter.ifBlank { item.latestChapter.ifBlank { "No chapters added" } }, color = Muted, style = MaterialTheme.typography.bodySmall)
            Text(item.sourceName, color = Accent, style = MaterialTheme.typography.labelSmall)
        }
        Icon(Icons.Default.ChevronRight, null, tint = Muted)
    }
}

@Composable
private fun DetailScreen(item: LibraryItem, chapters: List<ChapterEntity>, onBack: () -> Unit, onRead: () -> Unit, onDownload: () -> Unit, onFavorite: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") }; Text("TITLE DETAILS", color = Muted)
        }
        Box(Modifier.fillMaxWidth().height(160.dp).padding(horizontal = 20.dp).background(Color(0xFF302B40), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.AutoStories, null, tint = Accent, modifier = Modifier.size(64.dp))
        }
        Column(Modifier.padding(22.dp)) {
            Text(item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(item.sourceName, color = Accent); Spacer(Modifier.height(12.dp))
            Text(item.description.ifBlank { "No description available." }, color = Muted)
            Spacer(Modifier.height(18.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onRead, enabled = chapters.isNotEmpty(), modifier = Modifier.weight(1f)) { Icon(Icons.Default.PlayArrow, null); Text("  Read") }
                OutlinedButton(onClick = onDownload) { Icon(Icons.Default.Download, null); Text("  Download") }
                OutlinedButton(onClick = onFavorite) { Icon(if (item.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null) }
            }
            Spacer(Modifier.height(22.dp)); Text("CHAPTERS  ·  ${chapters.size}", color = Muted, style = MaterialTheme.typography.labelLarge)
            if (chapters.isEmpty()) Text("Import a CBZ/CBR archive to add chapters.", color = Muted, modifier = Modifier.padding(top = 12.dp))
            chapters.forEach { chapter -> Text("${chapter.name}  ·  ${chapter.pages().size} pages", modifier = Modifier.padding(vertical = 10.dp)) }
        }
    }
}

@Composable
private fun DownloadDialog(
    item: LibraryItem,
    downloader: OfflinePageDownloader,
    repository: LibraryRepository,
    onDismiss: () -> Unit,
    onComplete: (String, Int) -> Unit
) {
    var chapterName by remember(item.id) { mutableStateOf("Chapter 1") }
    var urlsText by remember(item.id) { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var completed by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    val urls = urlsText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    AlertDialog(
        onDismissRequest = { if (!running) onDismiss() },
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
                if (running) {
                    LinearProgressIndicator(progress = { if (total == 0) 0f else completed.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                    Text("Downloading $completed / $total pages", color = Muted)
                }
                status?.let { Text(it, color = if (running) Muted else MaterialTheme.colorScheme.error) }
                Text("HTTPS only · up to 500 pages · 100 MB per page", color = Muted, style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            if (running) TextButton(onClick = { job?.cancel() }) { Text("Cancel") }
            else Button(
                enabled = chapterName.isNotBlank() && urls.isNotEmpty(),
                onClick = {
                    val cleanName = chapterName.trim()
                    running = true
                    completed = 0
                    total = urls.size
                    status = null
                    job = scope.launch {
                        try {
                            val id = UUID.randomUUID().toString()
                            val pages = downloader.downloadChapter(id, urls) { done, count ->
                                completed = done
                                total = count
                            }
                            val chapter = ChapterEntity(
                                id = id,
                                mangaId = item.id,
                                name = cleanName,
                                pagePaths = pages.joinToString("\n") { it.absolutePath }
                            )
                            repository.addChapter(chapter)
                            repository.add(item.copy(latestChapter = cleanName))
                            onComplete(cleanName, pages.size)
                        } catch (failure: kotlinx.coroutines.CancellationException) {
                            status = "Download cancelled. Partial files were removed."
                        } catch (failure: Exception) {
                            status = failure.message ?: "Download failed."
                        } finally {
                            running = false
                        }
                    }
                }
            ) { Text("Download ${urls.size} pages") }
        },
        dismissButton = {
            if (!running) TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun BrowseScreen(modifier: Modifier) {
    val provider = remember { MangaDexProvider() }
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SourceTitle>>(emptyList()) }
    var selected by remember { mutableStateOf<SourceTitle?>(null) }
    var chapters by remember { mutableStateOf<List<SourceChapter>>(emptyList()) }
    var readingChapter by remember { mutableStateOf<SourceChapter?>(null) }
    var pageUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    var pageIndex by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun search() {
        loading = true
        error = null
        selected = null
        readingChapter = null
        chapters = emptyList()

        scope.launch {
            try {
                results = provider.search(query)
                if (results.isEmpty()) error = "No manga found."
            } catch (e: Exception) {
                error = e.message ?: "Could not connect to MangaDex."
            } finally {
                loading = false
            }
        }
    }

    fun openTitle(title: SourceTitle) {
        selected = title
        readingChapter = null
        chapters = emptyList()
        loading = true
        error = null

        scope.launch {
            try {
                chapters = provider.chapters(title.id)
                if (chapters.isEmpty()) error = "No English chapters found."
            } catch (e: Exception) {
                error = e.message ?: "Could not load chapters."
            } finally {
                loading = false
            }
        }
    }

    fun openChapter(chapter: SourceChapter) {
        readingChapter = chapter
        pageUrls = emptyList()
        pageIndex = 0
        loading = true
        error = null

        scope.launch {
            try {
                pageUrls = provider.pages(chapter.id)
                if (pageUrls.isEmpty()) error = "No readable pages found."
            } catch (e: Exception) {
                error = e.message ?: "Could not load chapter pages."
            } finally {
                loading = false
            }
        }
    }

    fun moveChapter(direction: Int) {
        val current = chapters.indexOfFirst { it.id == readingChapter?.id }
        val next = current + direction
        if (next in chapters.indices) openChapter(chapters[next])
    }

    Column(modifier.fillMaxSize()) {
        Header(
            "Browse",
            "Discover manga · Powered by MangaDex"
        )

        if (selected == null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Search manga") }
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { search() },
                    enabled = !loading
                ) {
                    Text("Search")
                }
            }

            TextButton(
                onClick = {
                    query = ""
                    search()
                },
                enabled = !loading,
                modifier = Modifier.padding(start = 12.dp)
            ) {
                Text("Popular manga")
            }

            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            error?.let {
                Text(it, color = Muted, modifier = Modifier.padding(16.dp))
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp)
            ) {
                items(results, key = { it.id }) { manga ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { openTitle(manga) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!manga.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = manga.coverUrl,
                                contentDescription = manga.title,
                                modifier = Modifier.size(76.dp, 106.dp),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(76.dp, 106.dp)
                                    .background(Panel),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.MenuBook, null, tint = Muted)
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(Modifier.weight(1f)) {
                            Text(manga.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                manga.description.ifBlank {
                                    "No description available."
                                },
                                color = Muted,
                                maxLines = 3,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    HorizontalDivider(color = Panel)
                }
            }
        } else if (readingChapter != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    readingChapter = null
                    pageUrls = emptyList()
                    error = null
                }) {
                    Icon(Icons.Default.ArrowBack, "Back to chapters")
                }

                Column(Modifier.weight(1f)) {
                    Text(
                        selected!!.title,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        readingChapter!!.name,
                        color = Muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                IconButton(
                    onClick = { moveChapter(-1) },
                    enabled = chapters.indexOfFirst { it.id == readingChapter!!.id } > 0
                ) {
                    Icon(Icons.Default.ChevronLeft, "Previous chapter")
                }

                IconButton(
                    onClick = { moveChapter(1) },
                    enabled = chapters.indexOfFirst { it.id == readingChapter!!.id } < chapters.lastIndex
                ) {
                    Icon(Icons.Default.ChevronRight, "Next chapter")
                }
            }

            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            error?.let {
                Text(it, color = Muted, modifier = Modifier.padding(16.dp))
            }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                val imageUrl = pageUrls.getOrNull(pageIndex)
                if (imageUrl != null) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = "Manga page ${pageIndex + 1}",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                } else if (!loading && error == null) {
                    Text("No readable pages in this chapter.", color = Muted)
                }
            }

            Row(
                Modifier.fillMaxWidth().background(Panel).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = { if (pageIndex > 0) pageIndex-- },
                    enabled = pageIndex > 0
                ) {
                    Text("Previous page")
                }

                Text(
                    "${if (pageUrls.isEmpty()) 0 else pageIndex + 1} / ${pageUrls.size}",
                    color = Muted
                )

                TextButton(
                    onClick = {
                        if (pageIndex < pageUrls.lastIndex) pageIndex++
                    },
                    enabled = pageIndex < pageUrls.lastIndex
                ) {
                    Text("Next page")
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    selected = null
                    chapters = emptyList()
                    error = null
                }) {
                    Icon(Icons.Default.ArrowBack, "Back to results")
                }
                Text(
                    selected!!.title,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                selected!!.description.ifBlank {
                    "No description available."
                },
                color = Muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Text(
                "English chapters",
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(16.dp)
            )

            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            error?.let {
                Text(it, color = Muted, modifier = Modifier.padding(16.dp))
            }

            LazyColumn(Modifier.weight(1f)) {
                items(chapters, key = { it.id }) { chapter ->
                    ListItem(
                        headlineContent = { Text(chapter.name) },
                        supportingContent = {
                            Text("MangaDex · English")
                        },
                        modifier = Modifier.clickable {
                            openChapter(chapter)
                        }
                    )
                    HorizontalDivider(color = Panel)
                }
            }
        }

        Text(
            "Catalog and chapter information provided by MangaDex.",
            color = Muted,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun HistoryScreen(items: List<LibraryItem>, modifier: Modifier, onSelect: (LibraryItem) -> Unit) {
    Column(modifier.fillMaxSize()) {
        Header("Continue reading", "Pick up where you left off")
        val readItems = items.filter { it.lastReadChapter.isNotBlank() }
        if (readItems.isEmpty()) Text("Nothing in your reading history yet.", color = Muted, modifier = Modifier.padding(22.dp))
        else LazyColumn(contentPadding = PaddingValues(16.dp)) { items(readItems) { LibraryRow(it) { onSelect(it) } } }
    }
}

@Composable
private fun SettingsScreen(modifier: Modifier, preferences: ReaderPreferences) {
    val settings by preferences.settings.collectAsState(initial = ReaderSettings())
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxSize()) {
        Header("Settings", "Reader preferences")
        SettingSwitch("Vertical webtoon scrolling", "Stack pages from top to bottom", settings.verticalReading) { scope.launch { preferences.setVertical(it) } }
        SettingSwitch("Fit pages to width", "Use the available screen width", settings.fitWidth) { scope.launch { preferences.setFitWidth(it) } }
        SettingSwitch("Keep screen awake", "Prevent display sleep while reading", settings.keepScreenAwake) { scope.launch { preferences.setKeepAwake(it) } }
        HorizontalDivider(color = Panel)
        Text("Shirowa · 0.3.0", color = Muted, modifier = Modifier.padding(20.dp))
    }
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(description, color = Muted, style = MaterialTheme.typography.bodySmall) }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ReaderScreen(item: LibraryItem, repository: LibraryRepository, preferences: ReaderPreferences, onBack: () -> Unit) {
    val chapters by repository.chapters(item.id).collectAsState(initial = emptyList())
    val settings by preferences.settings.collectAsState(initial = ReaderSettings())
    var chapterIndex by remember(item.id) { mutableIntStateOf(0) }
    val chapter = chapters.getOrNull(chapterIndex)
    val pages = chapter?.pages().orEmpty()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = chapter?.currentPage ?: 0)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    DisposableEffect(settings.keepScreenAwake) {
        val window = context.findActivity()?.window
        if (settings.keepScreenAwake) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(chapter?.id) {
        if (chapter != null) {
            repository.progress(item.id, chapter.name)
            listState.scrollToItem(chapter.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
        }
    }
    LaunchedEffect(chapter?.id, listState) {
        snapshotFlow { listState.firstVisibleItemIndex }.collectLatest { page ->
            if (chapter != null) repository.page(chapter.id, page)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.Close, "Close reader") }
            Column(Modifier.weight(1f)) {
                Text(item.title, fontWeight = FontWeight.SemiBold)
                Text(chapter?.name ?: "No chapter", color = Muted, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = { if (chapterIndex > 0) chapterIndex-- }) { Icon(Icons.Default.ChevronLeft, "Previous chapter") }
            IconButton(onClick = { if (chapterIndex < chapters.lastIndex) chapterIndex++ }) { Icon(Icons.Default.ChevronRight, "Next chapter") }
        }
        if (chapter == null || pages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("No readable pages in this chapter", color = Muted) }
        } else if (settings.verticalReading) {
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 12.dp)) {
                itemsIndexed(pages, key = { index, path -> "$index:$path" }) { _, path ->
                    AsyncImage(model = File(path), contentDescription = "Manhwa page", modifier = Modifier.fillMaxWidth(), contentScale = if (settings.fitWidth) ContentScale.FillWidth else ContentScale.Inside)
                }
            }
        } else {
            LazyRow(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                itemsIndexed(pages, key = { index, path -> "$index:$path" }) { _, path ->
                    AsyncImage(model = File(path), contentDescription = "Manhwa page", modifier = Modifier.fillParentMaxWidth().fillMaxHeight(), contentScale = ContentScale.Fit)
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Panel).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${if (pages.isEmpty()) 0 else listState.firstVisibleItemIndex + 1} / ${pages.size} pages", color = Muted, modifier = Modifier.weight(1f))
            TextButton(onClick = { if (chapterIndex > 0) chapterIndex-- }, enabled = chapterIndex > 0) { Text("Prev chapter") }
            TextButton(onClick = { if (chapterIndex < chapters.lastIndex) chapterIndex++ }, enabled = chapterIndex < chapters.lastIndex) { Text("Next") }
        }
    }
}
