package app.shirowa.importer

import java.io.File
import java.util.zip.ZipFile

/** JVM-compatible CBZ/ZIP page extraction with bounded scanning, copying, and transactional cleanup. */
internal object ZipPageExtractor {
    fun extract(
        archive: File,
        output: File,
        allowAvif: Boolean,
        validatePage: (File, Int) -> Unit
    ): List<File> {
        require(output.mkdirs() || output.isDirectory) { "Could not create the page storage folder." }
        val pages = mutableListOf<File>()
        var totalBytes = 0L
        try {
            ZipFile(archive).use { zip ->
                val candidates = mutableListOf<java.util.zip.ZipEntry>()
                val enumeration = zip.entries()
                var scannedEntries = 0
                while (enumeration.hasMoreElements()) {
                    val entry = enumeration.nextElement()
                    scannedEntries++
                    ArchiveImportPolicy.checkEntryCount(scannedEntries)
                    if (!entry.isDirectory && ArchiveImportPolicy.isSafeImageEntry(entry.name, allowAvif)) {
                        ArchiveImportPolicy.checkZipDeclaredPageSize(entry.size)
                        candidates += entry
                    }
                }
                candidates.sortWith { a, b -> ArchiveEntrySafety.compareNatural(a.name, b.name) }
                ArchiveImportPolicy.checkPageCount(candidates.size)
                candidates.forEachIndexed { index, entry ->
                    val declared = entry.size
                    if (declared >= 0) ArchiveImportPolicy.checkedTotal(totalBytes, declared)
                    val remaining = ArchiveImportPolicy.remainingTotalBytes(totalBytes)
                    val limit = minOf(ArchiveImportPolicy.MAX_PAGE_BYTES, remaining)
                    val limitMessage = if (remaining < ArchiveImportPolicy.MAX_PAGE_BYTES) {
                        "Archive exceeds Shirowa's 1 GB extraction limit."
                    } else "An archive page exceeds the 100 MB limit."
                    val target = File(output, "%05d_%s".format(index, ArchiveImportPolicy.safeLeafName(entry.name)))
                    val copied = zip.getInputStream(entry).use { input ->
                        target.outputStream().buffered().use { outputStream ->
                            ArchiveImportPolicy.copyBounded(input, outputStream, limit, limitMessage)
                        }
                    }
                    ArchiveImportPolicy.validateActualPageSize(copied, declared)
                    totalBytes = ArchiveImportPolicy.checkedTotal(totalBytes, copied)
                    validatePage(target, index + 1)
                    pages += target
                }
            }
            return pages
        } catch (failure: Throwable) {
            output.deleteRecursively()
            throw failure
        }
    }
}
