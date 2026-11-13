package app.shirowa.importer

import android.content.ContentResolver
import android.net.Uri
import app.shirowa.data.ChapterEntity
import app.shirowa.data.LibraryItem
import com.github.junrar.Archive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipFile

/** Imports user-selected CBZ/CBR files into app-private storage; no external source scraping. */
class ArchiveImporter(private val resolver: ContentResolver, private val filesDir: File) {
    suspend fun import(uri: Uri, displayName: String): Pair<LibraryItem, ChapterEntity> = withContext(Dispatchers.IO) {
        val extension = displayName.substringAfterLast('.', "").lowercase()
        require(extension == "cbz" || extension == "cbr") { "Choose a .cbz or .cbr archive." }
        val id = UUID.randomUUID().toString()
        val root = File(filesDir, "library/$id").apply { mkdirs() }
        val archiveFile = File(root, "source.$extension")
        try {
            resolver.openInputStream(uri)?.use { input -> archiveFile.outputStream().use(input::copyTo) }
                ?: error("Cannot open the selected file.")
            val pageFiles = if (extension == "cbz") extractZip(archiveFile, File(root, "pages"))
                else extractRar(archiveFile, File(root, "pages"))
            require(pageFiles.isNotEmpty()) { "No supported image pages were found in this archive." }
            archiveFile.delete()
            val title = displayName.substringBeforeLast('.').ifBlank { "Imported manhwa" }
            val chapter = ChapterEntity(
                id = UUID.randomUUID().toString(), mangaId = id,
                name = title, pagePaths = pageFiles.joinToString("\n") { it.absolutePath }
            )
            LibraryItem(
                id = id, title = title, description = "Imported from local $extension archive.",
                sourceName = "Local archive", latestChapter = title
            ) to chapter
        } catch (failure: Throwable) {
            root.deleteRecursively()
            throw failure
        }
    }

    private fun extractZip(archive: File, output: File): List<File> {
        output.mkdirs()
        val pages = mutableListOf<File>()
        var totalBytes = 0L
        ZipFile(archive).use { zip ->
            val entries = zip.entries().asSequence()
                .filter { !it.isDirectory && isImage(it.name) && safeEntry(it.name) }
                .sortedWith(compareByNatural { it.name.substringAfterLast('/') })
            entries.forEachIndexed { index, entry ->
                require(index < MAX_PAGES) { "Archive contains too many pages (limit: $MAX_PAGES)." }
                require(entry.size <= MAX_PAGE_BYTES || entry.size < 0) { "An archive page exceeds the 100 MB limit." }
                val target = File(output, "%05d_%s".format(index, File(entry.name).name))
                val copied = zip.getInputStream(entry).use { input -> target.outputStream().use { copyBounded(input, it) } }
                totalBytes += copied
                require(totalBytes <= MAX_TOTAL_BYTES) { "Archive exceeds Shirowa's 1 GB extraction limit." }
                pages += target
            }
        }
        return pages
    }

    private fun extractRar(archiveFile: File, output: File): List<File> {
        output.mkdirs()
        val pages = mutableListOf<File>()
        var totalBytes = 0L
        val archive = Archive(archiveFile)
        try {
            val headers = archive.fileHeaders
                .filter { !it.isDirectory && isImage(it.fileNameString) && safeEntry(it.fileNameString) }
                .sortedWith(compareByNatural { it.fileNameString.substringAfterLast('/') })
            headers.forEachIndexed { index, header ->
                require(index < MAX_PAGES) { "Archive contains too many pages (limit: $MAX_PAGES)." }
                require(header.fullUnpackSize <= MAX_PAGE_BYTES) { "An archive page exceeds the 100 MB limit." }
                totalBytes += header.fullUnpackSize
                require(totalBytes <= MAX_TOTAL_BYTES) { "Archive exceeds Shirowa's 1 GB extraction limit." }
                val target = File(output, "%05d_%s".format(index, File(header.fileNameString).name))
                FileOutputStream(target).use { archive.extractFile(header, it) }
                pages += target
            }
        } finally {
            archive.close()
        }
        return pages
    }

    private fun copyBounded(input: InputStream, output: FileOutputStream): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var pageBytes = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            pageBytes += count
            require(pageBytes <= MAX_PAGE_BYTES) { "An archive page exceeds the 100 MB limit." }
            output.write(buffer, 0, count)
        }
        return pageBytes
    }

    private fun isImage(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "avif")

    private fun safeEntry(name: String): Boolean {
        val normalized = name.replace('\\', '/')
        return !normalized.startsWith('/') && normalized.split('/').none { it == ".." } &&
            !normalized.startsWith("__MACOSX/")
    }

    private companion object {
        const val MAX_PAGES = 500
        const val MAX_PAGE_BYTES = 100L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 1024L * 1024 * 1024
    }
}

private fun <T> compareByNatural(selector: (T) -> String): Comparator<T> = Comparator { a, b ->
    val left = selector(a).lowercase().replace(Regex("\\d+")) { it.value.padStart(12, '0') }
    val right = selector(b).lowercase().replace(Regex("\\d+")) { it.value.padStart(12, '0') }
    left.compareTo(right)
}
