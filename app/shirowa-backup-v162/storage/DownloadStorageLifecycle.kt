package app.shirowa.storage

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Safely removes abandoned temporary download responses without touching committed page files. */
data class PrunedDownloadTemps(val files: Int = 0, val bytes: Long = 0L)

object DownloadStorageLifecycle {
    const val DEFAULT_STALE_AGE_MS: Long = 24L * 60L*60L*1000L

    /** Only old regular .part files beneath the app-private downloads root are removed. */
    fun pruneStalePartFiles(filesDir: File, nowMillis: Long, staleAgeMillis: Long = DEFAULT_STALE_AGE_MS): PrunedDownloadTemps {
        require(staleAgeMillis >= 0L) { "Stale age must be non-negative." }
        val appRoot = filesDir.canonicalFile
        val root = File(appRoot, "downloads").canonicalFile
        val rootPrefix = appRoot.path.trimEnd(File.separatorChar) + File.separator
        require(root.path.startsWith(rootPrefix)) { "Downloads folder is outside app storage." }
        if (!Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) return PrunedDownloadTemps()
        val cutoff = if (nowMillis < staleAgeMillis) 0L else nowMillis - staleAgeMillis
        var removed = 0
        var bytes = 0L
        Files.walk(root.toPath()).use { paths ->
            paths.filter { path ->
                !Files.isSymbolicLink(path) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
                    path.fileName.toString().endsWith(".part", ignoreCase = true)
            }.forEach { path ->
                val file = path.toFile()
                if (file.lastModified() <= cutoff) {
                    val length = file.length().coerceAtLeast(0L)
                    if (file.delete()) {
                        removed++
                        bytes = if (length > Long.MAX_VALUE - bytes) Long.MAX_VALUE else bytes + length
                    }
                }
            }
        }
        return PrunedDownloadTemps(removed, bytes)
    }
}
