package app.shirowa.storage

import java.io.File
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/** A read-only snapshot of files stored in Shirowa's private library/download folders. */
data class StorageUsageSummary(
    val libraryBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val temporaryDownloadBytes: Long = 0L,
    val libraryFiles: Long = 0L,
    val downloadFiles: Long = 0L
) {
    val totalBytes: Long
        get() = saturatedAdd(libraryBytes, downloadBytes)

    private fun saturatedAdd(left: Long, right: Long): Long =
        if (right > Long.MAX_VALUE - left) Long.MAX_VALUE else left + right
}

object StorageUsage {
    /**
     * Counts regular files under the app-private library/ and downloads/ roots.
     * Symbolic links are ignored and are never traversed.
     */
    fun measure(filesDir: File): StorageUsageSummary {
        val appRoot = filesDir.canonicalFile
        val library = scan(File(appRoot, "library"), countPartFiles = false)
        val downloads = scan(File(appRoot, "downloads"), countPartFiles = true)
        return StorageUsageSummary(
            libraryBytes = library.bytes,
            downloadBytes = downloads.bytes,
            temporaryDownloadBytes = downloads.temporaryBytes,
            libraryFiles = library.files,
            downloadFiles = downloads.files
        )
    }

    private fun scan(root: File, countPartFiles: Boolean): ScanResult {
        val rootPath = root.toPath()
        if (!Files.isDirectory(rootPath, LinkOption.NOFOLLOW_LINKS)) return ScanResult()

        var bytes = 0L
        var temporaryBytes = 0L
        var files = 0L
        val pending = java.util.ArrayDeque<Path>()
        pending.add(rootPath)
        while (pending.isNotEmpty()) {
            val current = pending.removeLast()
            if (Files.isSymbolicLink(current)) continue
            when {
                Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS) -> {
                    try {
                        Files.newDirectoryStream(current).use { entries: DirectoryStream<Path> ->
                            entries.forEach { child ->
                                if (!Files.isSymbolicLink(child)) pending.add(child)
                            }
                        }
                    } catch (_: java.io.IOException) {
                        // A concurrently removed or unreadable directory is omitted from this snapshot.
                    }
                }
                Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS) -> {
                    val length = try { Files.size(current).coerceAtLeast(0L) }
                    catch (_: java.io.IOException) { 0L }
                    bytes = saturatedAdd(bytes, length)
                    files = saturatedAdd(files, 1L)
                    if (countPartFiles && current.fileName.toString().endsWith(".part", ignoreCase = true)) {
                        temporaryBytes = saturatedAdd(temporaryBytes, length)
                    }
                }
            }
        }
        return ScanResult(bytes, temporaryBytes, files)
    }

    private fun saturatedAdd(left: Long, right: Long): Long =
        if (right > Long.MAX_VALUE - left) Long.MAX_VALUE else left + right

    private data class ScanResult(
        val bytes: Long = 0L,
        val temporaryBytes: Long = 0L,
        val files: Long = 0L
    )
}
