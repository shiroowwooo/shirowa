package app.shirowa.storage

import android.content.ContentResolver
import android.net.Uri
import app.shirowa.data.ChapterEntity
import app.shirowa.data.LibraryItem
import app.shirowa.data.LibraryRepository
import app.shirowa.importer.ImagePageValidator
import app.shirowa.prefs.ReaderPreferences
import app.shirowa.prefs.ReaderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Properties
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Portable, page-inclusive backup. Download queue URLs and temporary files are intentionally omitted. */
class LibraryBackupService(
    private val filesDir: File,
    private val resolver: ContentResolver,
    private val repository: LibraryRepository,
    private val preferences: ReaderPreferences
) {
    suspend fun export(uri: Uri): BackupExportResult = withContext(Dispatchers.IO) {
        val (items, chapters) = repository.backupSnapshot()
        val itemIndex = items.mapIndexed { index, item -> item.id to index }.toMap()
        val chapterRecords = chapters.mapNotNull { chapter ->
            val titleIndex = itemIndex[chapter.mangaId] ?: return@mapNotNull null
            chapter to titleIndex
        }
        require(chapterRecords.size == chapters.size) { "Backup contains chapters without a library title; fix the library before exporting." }
        val pageCount = chapterRecords.sumOf { it.first.pages().size }
        LibraryBackupPolicy.validateCounts(items.size, chapterRecords.size, pageCount)
        val settings = preferences.settings.first()
        val manifest = buildManifest(items, chapterRecords, settings)
        val manifestBytes = ByteArrayOutputStream().apply { manifest.store(this, "Shirowa portable library backup") }.toByteArray()
        LibraryBackupPolicy.validateManifestSize(manifestBytes.size.toLong())

        val output = resolver.openOutputStream(uri) ?: throw IOException("Cannot open the selected backup destination.")
        var totalBytes = 0L
        var pageFiles = 0
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(manifestBytes)
            zip.closeEntry()
            chapterRecords.forEachIndexed { chapterIndex, (chapter, _) ->
                chapter.pages().forEachIndexed { pageIndex, path ->
                    val source = LibraryBackupPolicy.safePageFile(File(path), filesDir)
                    val extension = source.extension.lowercase()
                    val entryName = LibraryBackupPolicy.safeEntryName(chapterIndex, pageIndex, extension)
                    zip.putNextEntry(ZipEntry(entryName))
                    source.inputStream().use { input ->
                        val remaining = LibraryBackupPolicy.MAX_BACKUP_BYTES - totalBytes
                        val copied = LibraryBackupPolicy.copyBounded(input, zip, minOf(LibraryBackupPolicy.MAX_PAGE_BYTES, remaining))
                        require(copied > 0L) { "A chapter page is empty: ${chapter.name}" }
                        totalBytes += copied
                    }
                    zip.closeEntry()
                    pageFiles++
                }
            }
        }
        BackupExportResult(titleCount = items.size, chapterCount = chapterRecords.size, pageCount = pageFiles, pageBytes = totalBytes)
    }


    suspend fun restore(uri: Uri): BackupRestoreResult = withContext(Dispatchers.IO) {
        val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open the selected backup.")
        val createdRoots = mutableListOf<File>()
        var databaseCommitted = false
        try {
            ZipInputStream(input.buffered()).use { zip ->
                val first = zip.nextEntry ?: throw IOException("Backup ZIP is empty.")
                require(first.name == MANIFEST_ENTRY && !first.isDirectory) { "Backup manifest must be the first ZIP entry." }
                val manifestBytes = ByteArrayOutputStream()
                LibraryBackupPolicy.copyBounded(zip, manifestBytes, LibraryBackupPolicy.MAX_MANIFEST_BYTES)
                zip.closeEntry()
                LibraryBackupPolicy.validateManifestSize(manifestBytes.size().toLong())
                val properties = Properties().apply { load(ByteArrayInputStream(manifestBytes.toByteArray())) }
                val parsed = parseManifest(properties)

                val newTitleIds = parsed.items.map { UUID.randomUUID().toString() }
                val newChapterIds = parsed.chapters.map { UUID.randomUUID().toString() }
                val expectedPages = mutableMapOf<String, ExpectedPage>()
                parsed.chapters.forEachIndexed { chapterIndex, chapter ->
                    chapter.pageExtensions.forEachIndexed { pageIndex, extension ->
                        val entry = LibraryBackupPolicy.safeEntryName(chapterIndex, pageIndex, extension)
                        LibraryBackupPolicy.validateEntryName(entry)
                        require(expectedPages.put(entry, ExpectedPage(chapterIndex, pageIndex)) == null) { "Duplicate page entry in manifest." }
                    }
                }
                val appRoot = filesDir.canonicalFile
                val libraryRoot = File(appRoot, "library")
                require(!java.nio.file.Files.isSymbolicLink(libraryRoot.toPath())) { "Library storage symbolic links are not allowed." }
                require(libraryRoot.canonicalFile.parentFile == appRoot) { "Invalid library storage root." }
                val titleRoots = newTitleIds.map { id -> File(libraryRoot, id).canonicalFile }
                titleRoots.forEach { root ->
                    require(root.parentFile == libraryRoot.canonicalFile) { "Invalid backup destination." }
                    require(!root.exists()) { "Unexpected library directory collision." }
                    createdRoots += root
                    require(root.mkdirs()) { "Could not create restored library directory." }
                }

                val pagePaths = Array(parsed.chapters.size) { chapter ->
                    MutableList(parsed.chapters[chapter].pageExtensions.size) { "" }
                }
                var extractedBytes = 0L
                var seenEntries = mutableSetOf<String>()
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory) { "Directory entries are not supported in backups." }
                    LibraryBackupPolicy.validateEntryName(entry.name)
                    val expected = expectedPages[entry.name] ?: throw IOException("Unexpected backup file: ${entry.name}")
                    require(seenEntries.add(entry.name)) { "Duplicate file in backup." }
                    val chapter = parsed.chapters[expected.chapterIndex]
                    val titleId = newTitleIds[chapter.titleIndex]
                    val chapterId = newChapterIds[expected.chapterIndex]
                    val chapterRoot = File(filesDir, "library/$titleId/chapters/$chapterId/pages").canonicalFile
                    val expectedRoot = File(titleRoots[chapter.titleIndex], "chapters/$chapterId/pages").canonicalFile
                    require(chapterRoot == expectedRoot && chapterRoot.toPath().startsWith(titleRoots[chapter.titleIndex].toPath())) { "Invalid page restore path." }
                    require(chapterRoot.mkdirs() || chapterRoot.isDirectory) { "Could not create restored page directory." }
                    val extension = chapter.pageExtensions[expected.pageIndex]
                    val target = File(chapterRoot, "page-${expected.pageIndex.toString().padStart(5, '0')}.$extension")
                    require(!target.exists()) { "Restored page path already exists." }
                    val remaining = LibraryBackupPolicy.MAX_BACKUP_BYTES - extractedBytes
                    val bytes = target.outputStream().use { output ->
                        LibraryBackupPolicy.copyBounded(zip, output, minOf(LibraryBackupPolicy.MAX_PAGE_BYTES, remaining))
                    }
                    require(bytes > 0L) { "Backup contains an empty image page." }
                    extractedBytes += bytes
                    ImagePageValidator.validate(target, expected.pageIndex + 1)
                    pagePaths[expected.chapterIndex][expected.pageIndex] = target.absolutePath
                    zip.closeEntry()
                }
                require(seenEntries.size == expectedPages.size) { "Backup is missing one or more chapter pages." }

                val restoredChapters = parsed.chapters.mapIndexed { index, chapter ->
                    val pages = pagePaths[index]
                    require(pages.size == chapter.pageExtensions.size) { "Backup chapter page count mismatch." }
                    ChapterEntity(
                        id = newChapterIds[index],
                        mangaId = newTitleIds[chapter.titleIndex],
                        name = chapter.name,
                        pagePaths = pages.joinToString("\n"),
                        currentPage = if (pages.isEmpty()) 0 else chapter.currentPage.coerceIn(0, pages.lastIndex),
                        importedAt = chapter.importedAt
                    )
                }
                val chapterIdMap = parsed.chapters.mapIndexed { index, chapter ->
                    Triple(chapter.titleIndex, chapter.originalId, newChapterIds[index])
                }
                val restoredItems = parsed.items.mapIndexed { index, item ->
                    val mappedReadChapter = chapterIdMap.firstOrNull { it.first == index && it.second == item.lastReadChapterId }?.third.orEmpty()
                    item.toLibraryItem(newTitleIds[index], mappedReadChapter)
                }
                repository.restoreBackup(restoredItems, restoredChapters)
                databaseCommitted = true
                val settingsRestored = runCatching { preferences.applySettings(parsed.settings) }.isSuccess
                BackupRestoreResult(restoredItems.size, restoredChapters.size, seenEntries.size, extractedBytes, settingsRestored)
            }
        } catch (failure: Throwable) {
            if (!databaseCommitted) createdRoots.forEach { it.deleteRecursively() }
            throw failure
        }
    }


    private fun buildManifest(
        items: List<LibraryItem>,
        chapterRecords: List<Pair<ChapterEntity, Int>>,
        settings: ReaderSettings
    ): Properties = Properties().apply {
        setProperty("format_version", FORMAT_VERSION.toString())
        setProperty("title_count", items.size.toString())
        setProperty("chapter_count", chapterRecords.size.toString())
        setProperty("settings.vertical", settings.verticalReading.toString())
        setProperty("settings.fit_width", settings.fitWidth.toString())
        setProperty("settings.keep_awake", settings.keepScreenAwake.toString())
        setProperty("settings.page_spacing_dp", settings.pageSpacingDp.coerceIn(0, 24).toString())
        items.forEachIndexed { index, item ->
            val p = "title.$index."
            setProperty(p + "id", item.id)
            setProperty(p + "title", item.title)
            setProperty(p + "description", item.description)
            setProperty(p + "cover_url", item.coverUrl)
            setProperty(p + "source_name", item.sourceName)
            setProperty(p + "source_id", item.sourceId)
            setProperty(p + "source_manga_id", item.sourceMangaId)
            setProperty(p + "source_url", item.sourceUrl)
            setProperty(p + "latest_chapter", item.latestChapter)
            setProperty(p + "last_read_chapter", item.lastReadChapter)
            setProperty(p + "last_read_chapter_id", item.lastReadChapterId)
            setProperty(p + "last_read_at", item.lastReadAt.toString())
            setProperty(p + "favorite", item.isFavorite.toString())
            setProperty(p + "added_at", item.addedAt.toString())
        }
        chapterRecords.forEachIndexed { index, (chapter, titleIndex) ->
            val p = "chapter.$index."
            val pages = chapter.pages()
            setProperty(p + "original_id", chapter.id)
            setProperty(p + "title_index", titleIndex.toString())
            setProperty(p + "name", chapter.name)
            setProperty(p + "current_page", if (pages.isEmpty()) "0" else chapter.currentPage.coerceIn(0, pages.lastIndex).toString())
            setProperty(p + "imported_at", chapter.importedAt.toString())
            setProperty(p + "page_count", pages.size.toString())
            pages.forEachIndexed { pageIndex, path ->
                val source = LibraryBackupPolicy.safePageFile(File(path), filesDir)
                val extension = source.extension.lowercase()
                LibraryBackupPolicy.safeEntryName(index, pageIndex, extension)
                setProperty(p + "page.$pageIndex.extension", extension)
            }
        }
    }


    private fun parseManifest(p: Properties): ParsedManifest {
        val backupVersion = p.getProperty("format_version")?.toIntOrNull()
        require(backupVersion != null && backupVersion in 1..FORMAT_VERSION) { "Unsupported Shirowa backup format." }
        val titleCount = requiredInt(p, "title_count", 0, LibraryBackupPolicy.MAX_TITLES)
        val chapterCount = requiredInt(p, "chapter_count", 0, LibraryBackupPolicy.MAX_CHAPTERS)
        val totalPages = (0 until chapterCount).sumOf { chapterIndex ->
            requiredInt(p, "chapter.$chapterIndex.page_count", 0, LibraryBackupPolicy.MAX_PAGES_PER_CHAPTER)
        }
        LibraryBackupPolicy.validateCounts(titleCount, chapterCount, totalPages)
        val items = (0 until titleCount).map { index ->
            val prefix = "title.$index."
            BackupTitle(
                originalId = requiredString(p, prefix + "id", 80),
                title = requiredString(p, prefix + "title", 512),
                description = requiredString(p, prefix + "description", 20_000, allowEmpty = true),
                coverUrl = requiredString(p, prefix + "cover_url", 4_096, allowEmpty = true),
                sourceName = requiredString(p, prefix + "source_name", 512, allowEmpty = true),
                sourceId = p.getProperty(prefix + "source_id", ""),
                sourceMangaId = p.getProperty(prefix + "source_manga_id", ""),
                sourceUrl = p.getProperty(prefix + "source_url", ""),
                latestChapter = requiredString(p, prefix + "latest_chapter", 512, allowEmpty = true),
                lastReadChapter = requiredString(p, prefix + "last_read_chapter", 512, allowEmpty = true),
                lastReadChapterId = requiredString(p, prefix + "last_read_chapter_id", 80, allowEmpty = true),
                lastReadAt = requiredLong(p, prefix + "last_read_at", 0L),
                favorite = requiredBoolean(p, prefix + "favorite"),
                addedAt = requiredLong(p, prefix + "added_at", 0L)
            )
        }
        val chapters = (0 until chapterCount).map { index ->
            val prefix = "chapter.$index."
            val titleIndex = requiredInt(p, prefix + "title_index", 0, (titleCount - 1).coerceAtLeast(0))
            require(titleCount > 0) { "Backup contains chapters without library titles." }
            val pageCount = requiredInt(p, prefix + "page_count", 0, LibraryBackupPolicy.MAX_PAGES_PER_CHAPTER)
            val extensions = (0 until pageCount).map { pageIndex ->
                requiredString(p, prefix + "page.$pageIndex.extension", 8).lowercase().also {
                    LibraryBackupPolicy.safeEntryName(index, pageIndex, it)
                }
            }
            BackupChapter(
                originalId = requiredString(p, prefix + "original_id", 80),
                titleIndex = titleIndex,
                name = requiredString(p, prefix + "name", 512),
                currentPage = requiredInt(p, prefix + "current_page", 0, if (pageCount == 0) 0 else pageCount - 1),
                importedAt = requiredLong(p, prefix + "imported_at", 0L),
                pageExtensions = extensions
            )
        }
        val settings = ReaderSettings(
            verticalReading = requiredBoolean(p, "settings.vertical"),
            fitWidth = requiredBoolean(p, "settings.fit_width"),
            keepScreenAwake = requiredBoolean(p, "settings.keep_awake"),
            pageSpacingDp = requiredInt(p, "settings.page_spacing_dp", 0, 24)
        )
        return ParsedManifest(items, chapters, settings)
    }


    private fun requiredString(p: Properties, key: String, maxLength: Int, allowEmpty: Boolean = false): String {
        val value = p.getProperty(key) ?: throw IOException("Backup is missing $key.")
        require(value.length <= maxLength && (allowEmpty || value.isNotBlank())) { "Backup field $key is invalid." }
        return value
    }

    private fun requiredInt(p: Properties, key: String, min: Int, max: Int): Int {
        val value = p.getProperty(key)?.toIntOrNull() ?: throw IOException("Backup field $key is invalid.")
        require(value in min..max) { "Backup field $key is out of range." }
        return value
    }

    private fun requiredLong(p: Properties, key: String, min: Long): Long {
        val value = p.getProperty(key)?.toLongOrNull() ?: throw IOException("Backup field $key is invalid.")
        require(value >= min) { "Backup field $key is out of range." }
        return value
    }

    private fun requiredBoolean(p: Properties, key: String): Boolean = when (p.getProperty(key)) {
        "true" -> true
        "false" -> false
        else -> throw IOException("Backup field $key is invalid.")
    }


    private data class ExpectedPage(val chapterIndex: Int, val pageIndex: Int)
    private data class BackupTitle(
        val originalId: String,
        val title: String,
        val description: String,
        val coverUrl: String,
        val sourceName: String,
        val sourceId: String,
        val sourceMangaId: String,
        val sourceUrl: String,
        val latestChapter: String,
        val lastReadChapter: String,
        val lastReadChapterId: String,
        val lastReadAt: Long,
        val favorite: Boolean,
        val addedAt: Long
    ) {
        fun toLibraryItem(id: String, readChapterId: String) = LibraryItem(
            id = id, title = title, description = description, coverUrl = coverUrl,
            sourceName = sourceName.ifBlank { "Backup" }, sourceId = sourceId,
            sourceMangaId = sourceMangaId, sourceUrl = sourceUrl, latestChapter = latestChapter,
            lastReadChapter = lastReadChapter, lastReadChapterId = readChapterId,
            lastReadAt = lastReadAt, isFavorite = favorite, addedAt = addedAt
        )
    }
    private data class BackupChapter(
        val originalId: String,
        val titleIndex: Int,
        val name: String,
        val currentPage: Int,
        val importedAt: Long,
        val pageExtensions: List<String>
    )
    private data class ParsedManifest(val items: List<BackupTitle>, val chapters: List<BackupChapter>, val settings: ReaderSettings)


    companion object {
        const val MANIFEST_ENTRY = "manifest.properties"
        const val FORMAT_VERSION = 2
    }
}

data class BackupExportResult(val titleCount: Int, val chapterCount: Int, val pageCount: Int, val pageBytes: Long)
data class BackupRestoreResult(val titleCount: Int, val chapterCount: Int, val pageCount: Int, val pageBytes: Long, val settingsRestored: Boolean = true)
