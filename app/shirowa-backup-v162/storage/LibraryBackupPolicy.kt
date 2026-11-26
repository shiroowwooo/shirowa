package app.shirowa.storage

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption

/** Bounds and path rules for portable library backups. Kept JVM-only for smoke testing. */
object LibraryBackupPolicy {
    const val MAX_TITLES = 200
    const val MAX_CHAPTERS = 5_000
    const val MAX_PAGES = 10_000
    const val MAX_PAGES_PER_CHAPTER = 500
    const val MAX_PAGE_BYTES = 100L * 1024L * 1024L
    const val MAX_BACKUP_BYTES = 1_073_741_824L
    const val MAX_MANIFEST_BYTES = 2L * 1024L * 1024L

    private val allowedExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")

    fun validateCounts(titles: Int, chapters: Int, pages: Int) {
        require(titles in 0..MAX_TITLES) { "Backup contains too many library titles." }
        require(chapters in 0..MAX_CHAPTERS) { "Backup contains too many chapters." }
        require(pages in 0..MAX_PAGES) { "Backup contains too many pages." }
    }

    fun validateChapterPageCount(count: Int) {
        require(count in 0..MAX_PAGES_PER_CHAPTER) { "Backup chapter exceeds the page limit." }
    }

    fun validateManifestSize(size: Long) {
        require(size in 1..MAX_MANIFEST_BYTES) { "Backup manifest is missing or too large." }
    }

    fun safeEntryName(chapterIndex: Int, pageIndex: Int, extension: String): String {
        require(chapterIndex in 0 until MAX_CHAPTERS) { "Invalid backup chapter index." }
        require(pageIndex in 0 until MAX_PAGES_PER_CHAPTER) { "Invalid backup page index." }
        val ext = extension.trim().lowercase().removePrefix(".")
        require(ext in allowedExtensions) { "Unsupported backup page type." }
        return "pages/c$chapterIndex/p${pageIndex.toString().padStart(5, '0')}.$ext"
    }

    fun validateEntryName(name: String) {
        require(name.isNotBlank() && name.length <= 160) { "Invalid backup entry name." }
        require(!name.startsWith('/') && !name.startsWith('\\')) { "Absolute backup entry path rejected." }
        require(!name.contains('\\') && name.split('/').none { it == ".." || it == "." || it.isEmpty() }) {
            "Unsafe backup entry path."
        }
        require(name.startsWith("pages/c") && name.matches(Regex("pages/c[0-9]{1,5}/p[0-9]{5}\\.(jpg|jpeg|png|webp|gif|avif)"))) {
            "Unexpected backup entry."
        }
    }

    /** Returns a regular file only when its path and every traversed component are non-symlinks. */
    fun safePageFile(file: File, filesDir: File): File {
        val absolute = file.absoluteFile.toPath().normalize()
        var current = absolute.root
        for (component in absolute) {
            current = current.resolve(component)
            require(!Files.isSymbolicLink(current)) { "Backup page symbolic links are not allowed." }
        }
        require(Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS)) { "Backup page is missing or not a regular file." }
        val canonical = file.canonicalFile
        val root = filesDir.canonicalFile
        val library = File(root, "library").canonicalFile
        val downloads = File(root, "downloads").canonicalFile
        require(library.isStrictChildOf(root) && downloads.isStrictChildOf(root)) { "Invalid app storage roots." }
        require(canonical.isStrictChildOf(library) || canonical.isStrictChildOf(downloads)) { "Backup page is outside Shirowa storage." }
        return canonical
    }

    fun copyBounded(input: InputStream, output: OutputStream, limit: Long): Long {
        require(limit >= 0L) { "Invalid copy limit." }
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) {
                val single = input.read()
                if (single < 0) break
                require(total < limit) { "Backup data exceeds its size limit." }
                output.write(single)
                total++
                continue
            }
            require(read.toLong() <= limit - total) { "Backup data exceeds its size limit." }
            output.write(buffer, 0, read)
            total += read
        }
        return total
    }

    private fun File.isStrictChildOf(parent: File): Boolean {
        val parentPath = parent.canonicalPath.trimEnd(File.separatorChar) + File.separator
        return canonicalPath.startsWith(parentPath)
    }
}
