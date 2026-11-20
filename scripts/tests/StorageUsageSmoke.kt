package app.shirowa.storage

import java.io.File
import java.nio.file.Files

fun main() {
    val appFiles = Files.createTempDirectory("shirowa-storage-").toFile()
    val outside = Files.createTempDirectory("shirowa-storage-outside-").toFile()
    try {
        val library = File(appFiles, "library/manga-1/chapters/chapter-1/pages")
        check(library.mkdirs())
        File(library, "001.jpg").writeBytes(ByteArray(120))
        File(library, "002.jpg").writeBytes(ByteArray(80))

        val downloads = File(appFiles, "downloads/chapter-2")
        check(downloads.mkdirs())
        File(downloads, "001.webp").writeBytes(ByteArray(300))
        File(downloads, "002.webp.part").writeBytes(ByteArray(40))
        File(outside, "not-counted.bin").writeBytes(ByteArray(900))

        val summary = StorageUsage.measure(appFiles)
        check(summary.libraryBytes == 200L)
        check(summary.downloadBytes == 340L)
        check(summary.temporaryDownloadBytes == 40L)
        check(summary.libraryFiles == 2L)
        check(summary.downloadFiles == 2L)
        check(summary.totalBytes == 540L)

        val link = File(appFiles, "downloads/external-link")
        val linkCreated = runCatching {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
        }.isSuccess
        if (linkCreated) {
            val afterLink = StorageUsage.measure(appFiles)
            check(afterLink.downloadBytes == 340L)
            check(afterLink.downloadFiles == 2L)
        }

        check(StorageUsage.measure(File(appFiles, "empty-root")).totalBytes == 0L)
        println("StorageUsageSmoke: ${if (linkCreated) 11 else 9} checks passed${if (linkCreated) " (including symlink exclusion)" else " (symlink check unavailable)"}")
    } finally {
        appFiles.deleteRecursively()
        outside.deleteRecursively()
    }
}
