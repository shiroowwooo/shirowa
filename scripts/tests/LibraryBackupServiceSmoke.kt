package app.shirowa.storage

import android.content.ContentResolver
import android.net.Uri
import app.shirowa.data.ChapterEntity
import app.shirowa.data.LibraryItem
import app.shirowa.data.LibraryRepository
import app.shirowa.prefs.ReaderPreferences
import app.shirowa.prefs.ReaderSettings
import kotlinx.coroutines.flow.first
import java.io.File
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import java.util.zip.ZipFile

private fun backupServiceCheck(condition: Boolean, message: String) {
    if (!condition) error("LibraryBackupService smoke failed: $message")
}
private fun runSuspend(block: suspend () -> Unit) {
    var outcome: Result<Unit>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { outcome = it })
    outcome?.getOrThrow() ?: error("Smoke suspend block did not finish synchronously under the test stubs.")
}


fun main() {
    val root = java.nio.file.Files.createTempDirectory("shirowa-backup-service-").toFile()
    try {
        val filesDir = File(root, "appfiles")
        val originalTitleId = "title-original"
        val originalChapterId = "chapter-original"
        val pageRoot = File(filesDir, "library/$originalTitleId/chapters/$originalChapterId/pages").apply { mkdirs() }
        val pageOne = File(pageRoot, "001.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val pageTwo = File(pageRoot, "002.webp").apply { writeBytes(byteArrayOf(4, 5, 6, 7, 8)) }
        val originalItem = LibraryItem(
            id = originalTitleId, title = "Backup Test", description = "Preserve metadata", coverUrl = "https://example.invalid/cover.jpg",
            sourceName = "Local archive", latestChapter = "Chapter 1", lastReadChapter = "Chapter 1",
            lastReadChapterId = originalChapterId, lastReadAt = 1_700_000_000_000L, isFavorite = true, addedAt = 1_600_000_000_000L
        )
        val originalChapter = ChapterEntity(
            id = originalChapterId, mangaId = originalTitleId, name = "Chapter 1",
            pagePaths = "${pageOne.absolutePath}\n${pageTwo.absolutePath}", currentPage = 1, importedAt = 1_600_000_000_100L
        )
        val repository = LibraryRepository().apply { items = listOf(originalItem); chapters = listOf(originalChapter) }
        val settings = ReaderSettings(verticalReading = false, fitWidth = false, keepScreenAwake = true, pageSpacingDp = 12)
        val preferences = ReaderPreferences(android.content.Context())
        runSuspend {
            preferences.applySettings(settings)
            backupServiceCheck(preferences.settings.first() == settings, "reader settings apply")
            preferences.resetDefaults()
            backupServiceCheck(preferences.settings.first() == ReaderSettings(), "reader settings reset defaults")
            preferences.applySettings(settings)
            backupServiceCheck(preferences.settings.first() == settings, "reader settings reapply")
        }
        val resolver = ContentResolver()
        val backupFile = File(root, "Shirowa-Backup.zip")
        var exportResult: BackupExportResult? = null
        var restoreResult: BackupRestoreResult? = null
        runSuspend {
            val service = LibraryBackupService(filesDir, resolver, repository, preferences)
            exportResult = service.export(Uri(backupFile))
            restoreResult = service.restore(Uri(backupFile))
        }
        val exported = exportResult ?: error("Export did not return a result.")
        backupServiceCheck(exported.titleCount == 1 && exported.chapterCount == 1 && exported.pageCount == 2, "export counts")
        backupServiceCheck(exported.pageBytes == 8L, "export bytes")
        ZipFile(backupFile).use { zip ->
            backupServiceCheck(zip.getEntry(LibraryBackupService.MANIFEST_ENTRY) != null, "manifest included")
            backupServiceCheck(zip.getEntry("pages/c0/p00000.jpg") != null, "page 1 entry")
            backupServiceCheck(zip.getEntry("pages/c0/p00001.webp") != null, "page 2 entry")
            backupServiceCheck(zip.entries().asSequence().count() == 3, "expected ZIP entries only")
        }
        val restored = restoreResult ?: error("Restore did not return a result.")
        backupServiceCheck(restored.titleCount == 1 && restored.chapterCount == 1 && restored.pageCount == 2, "restore counts")
        backupServiceCheck(repository.items.size == 2, "restored title merged, original retained")
        val restoredItem = repository.items.last()
        backupServiceCheck(restoredItem.id != originalItem.id, "restored title ID regenerated")
        backupServiceCheck(restoredItem.title == originalItem.title && restoredItem.isFavorite, "title metadata and favorite")
        backupServiceCheck(restoredItem.lastReadChapterId.isNotBlank() && restoredItem.lastReadChapterId != originalChapterId, "progress chapter ID remapped")
        val restoredChapter = repository.chapters.last()
        backupServiceCheck(restoredChapter.mangaId == restoredItem.id && restoredChapter.id != originalChapterId, "chapter IDs remapped")
        backupServiceCheck(restoredItem.lastReadChapterId == restoredChapter.id, "progress ID maps to restored chapter")
        backupServiceCheck(restoredItem.coverUrl == originalItem.coverUrl && restoredItem.lastReadAt == originalItem.lastReadAt, "cover URL and history timestamp preserved")
        backupServiceCheck(restoredChapter.currentPage == 1 && restoredChapter.name == originalChapter.name, "chapter page and name preserved")
        val restoredPages = restoredChapter.pages().map(::File)
        backupServiceCheck(restoredPages.size == 2 && restoredPages.all { it.isFile }, "restored files exist")
        backupServiceCheck(restoredPages[0].readBytes().contentEquals(pageOne.readBytes()), "page order/content restored")
        backupServiceCheck(restoredPages[1].readBytes().contentEquals(pageTwo.readBytes()), "second page restored")
        backupServiceCheck(preferences.settings.value == settings, "reader settings restored")

        // A manifest that declares a page but omits it must fail and clean the partial restore.
        val missingPageZip = File(root, "missing-page.zip")
        val missingManifest = java.util.Properties().apply {
            setProperty("format_version", "1")
            setProperty("title_count", "1")
            setProperty("chapter_count", "1")
            setProperty("settings.vertical", "true")
            setProperty("settings.fit_width", "true")
            setProperty("settings.keep_awake", "true")
            setProperty("settings.page_spacing_dp", "0")
            setProperty("title.0.id", "old-title")
            setProperty("title.0.title", "Missing Page")
            setProperty("title.0.description", "")
            setProperty("title.0.cover_url", "")
            setProperty("title.0.source_name", "Local")
            setProperty("title.0.latest_chapter", "Chapter")
            setProperty("title.0.last_read_chapter", "")
            setProperty("title.0.last_read_chapter_id", "")
            setProperty("title.0.last_read_at", "0")
            setProperty("title.0.favorite", "false")
            setProperty("title.0.added_at", "0")
            setProperty("chapter.0.original_id", "old-chapter")
            setProperty("chapter.0.title_index", "0")
            setProperty("chapter.0.name", "Chapter")
            setProperty("chapter.0.current_page", "0")
            setProperty("chapter.0.imported_at", "0")
            setProperty("chapter.0.page_count", "1")
            setProperty("chapter.0.page.0.extension", "jpg")
        }
        java.util.zip.ZipOutputStream(missingPageZip.outputStream()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry(LibraryBackupService.MANIFEST_ENTRY))
            missingManifest.store(zip, "test missing page")
            zip.closeEntry()
        }
        val beforeFailureTitles = repository.items.size
        val restoreFailure = runCatching {
            runSuspend { LibraryBackupService(filesDir, resolver, repository, preferences).restore(Uri(missingPageZip)) }
        }
        backupServiceCheck(restoreFailure.isFailure, "missing page rejected")
        backupServiceCheck(repository.items.size == beforeFailureTitles, "failed restore does not add DB titles")
        backupServiceCheck(File(filesDir, "library").listFiles()?.count { it.isDirectory } == 2, "failed restore root cleaned")

        println("LibraryBackupServiceSmoke: 25 round-trip, failure-recovery and settings checks passed (image decoder mocked)")
    } finally {
        root.deleteRecursively()
    }
}
