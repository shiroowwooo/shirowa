package app.shirowa.importer

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import app.shirowa.data.ChapterEntity
import app.shirowa.data.LibraryItem
import com.github.junrar.Archive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/** Imports user-selected CBZ/CBR files into app-private storage; no external source scraping. */
class ArchiveImporter(private val resolver: ContentResolver, private val filesDir: File) {
    suspend fun import(uri: Uri, displayName: String): Pair<LibraryItem, ChapterEntity> = withContext(Dispatchers.IO) {
        val extension = ArchiveImportPolicy.archiveExtension(displayName)
        val mangaId = UUID.randomUUID().toString()
        val title = displayName.substringBeforeLast('.').ifBlank { "Imported manhwa" }
        val mangaRoot = File(filesDir, "library/$mangaId")
        val chapterId = UUID.randomUUID().toString()
        val chapterRoot = File(mangaRoot, "chapters/$chapterId")
        try {
            val chapter = importIntoChapter(uri, extension, mangaId, chapterId, title, chapterRoot)
            val manga = LibraryItem(
                id = mangaId,
                title = title,
                description = "Imported from local $extension archive.",
                sourceName = "Local archive",
                latestChapter = title,
                coverUrl = chapter.pages().firstOrNull().orEmpty()
            )
            manga to chapter
        } catch (failure: Throwable) {
            mangaRoot.deleteRecursively()
            throw failure
        }
    }

    /** Adds another local archive as a chapter under an existing library title. */
    suspend fun importChapter(uri: Uri, displayName: String, mangaId: String): ChapterEntity = withContext(Dispatchers.IO) {
        require(mangaId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid library title identifier." }
        val extension = ArchiveImportPolicy.archiveExtension(displayName)
        val chapterId = UUID.randomUUID().toString()
        val chapterName = displayName.substringBeforeLast('.').ifBlank { "Imported chapter" }
        val chapterRoot = File(filesDir, "library/$mangaId/chapters/$chapterId")
        try {
            importIntoChapter(uri, extension, mangaId, chapterId, chapterName, chapterRoot)
        } catch (failure: Throwable) {
            chapterRoot.deleteRecursively()
            throw failure
        }
    }


    /** Removes extracted files if the matching Room transaction cannot be committed. */
    fun discard(chapter: ChapterEntity) {
        // Never derive deletion targets from persisted page paths. IDs are validated before building
        // the private-storage path so malformed data cannot redirect cleanup outside the library.
        require(chapter.mangaId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid library title identifier." }
        require(chapter.id.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid chapter identifier." }
        File(filesDir, "library/${chapter.mangaId}/chapters/${chapter.id}").deleteRecursively()
    }

    private fun importIntoChapter(
        uri: Uri,
        extension: String,
        mangaId: String,
        chapterId: String,
        chapterName: String,
        chapterRoot: File
    ): ChapterEntity {
        require(chapterRoot.mkdirs() || chapterRoot.isDirectory) { "Could not create the chapter storage folder." }
        val archiveFile = File(chapterRoot, "source.$extension")
        val pageDirectory = File(chapterRoot, "pages")
        try {
            val copiedBytes = resolver.openInputStream(uri)?.use { input ->
                archiveFile.outputStream().buffered().use { output -> copyArchiveBounded(input, output) }
            } ?: error("Cannot open the selected file.")
            require(copiedBytes > 0L) { "The selected archive is empty." }

            val pageFiles = if (ArchiveImportPolicy.archiveKind(extension) == "zip") {
                ZipPageExtractor.extract(archiveFile, pageDirectory, Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { file, page ->
                    ImagePageValidator.validate(file, page)
                }
            } else extractRar(archiveFile, pageDirectory)
            require(pageFiles.isNotEmpty()) { "No supported image pages were found in this archive." }
            if (archiveFile.exists()) require(archiveFile.delete()) { "Could not remove the temporary archive after import." }
            return ChapterEntity(
                id = chapterId,
                mangaId = mangaId,
                name = chapterName,
                pagePaths = pageFiles.joinToString("\n") { it.absolutePath }
            )
        } catch (failure: Throwable) {
            chapterRoot.deleteRecursively()
            throw failure
        }
    }

    private fun extractRar(archiveFile: File, output: File): List<File> {
        require(output.mkdirs() || output.isDirectory) { "Could not create the page storage folder." }
        val pages = mutableListOf<File>()
        var totalBytes = 0L
        val archive = Archive(archiveFile)
        try {
            val headers = archive.fileHeaders
            ArchiveImportPolicy.checkEntryCount(headers.size)
            val candidates = headers.filter {
                !it.isDirectory && ArchiveImportPolicy.isSafeImageEntry(it.fileName, Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            }.sortedWith { a, b -> ArchiveEntrySafety.compareNatural(a.fileName, b.fileName) }
            ArchiveImportPolicy.checkPageCount(candidates.size)
            candidates.forEachIndexed { index, header ->
                val declared = header.fullUnpackSize
                ArchiveImportPolicy.checkRarDeclaredPageSize(declared)
                ArchiveImportPolicy.checkedTotal(totalBytes, declared)
                val remaining = ArchiveImportPolicy.remainingTotalBytes(totalBytes)
                val limit = minOf(ArchiveImportPolicy.MAX_PAGE_BYTES, remaining)
                val limitMessage = if (remaining < ArchiveImportPolicy.MAX_PAGE_BYTES) {
                    "Archive exceeds Shirowa's 1 GB extraction limit."
                } else "An archive page exceeds the 100 MB limit."
                val target = File(output, "%05d_%s".format(index, ArchiveImportPolicy.safeLeafName(header.fileName)))
                FileOutputStream(target).use { rawOutput ->
                    val bounded = LimitedOutputStream(rawOutput, limit, limitMessage)
                    archive.extractFile(header, bounded)
                    bounded.flush()
                    ArchiveImportPolicy.validateActualPageSize(bounded.bytesWritten, declared)
                }
                totalBytes = ArchiveImportPolicy.checkedTotal(totalBytes, target.length())
                ImagePageValidator.validate(target, index + 1)
                pages += target
            }
        } finally {
            archive.close()
        }
        return pages
    }


    private fun copyArchiveBounded(input: InputStream, output: java.io.OutputStream): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var copied = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) {
                val single = input.read()
                if (single < 0) break
                require(copied < MAX_ARCHIVE_BYTES) { "Archive exceeds Shirowa's 1 GB import limit." }
                output.write(single)
                copied++
                continue
            }
            require(count.toLong() <= MAX_ARCHIVE_BYTES - copied) { "Archive exceeds Shirowa's 1 GB import limit." }
            output.write(buffer, 0, count)
            copied += count
        }
        return copied
    }

    private companion object {
        const val MAX_ARCHIVE_BYTES = ArchiveImportPolicy.MAX_ARCHIVE_BYTES
    }
}
