package app.shirowa.downloads

import java.io.File

/** Small JVM-only rules for safely reusing completed download pages after a retry or pause. */
internal object DownloadCheckpoint {
    fun isReusable(file: File, maxPageBytes: Long): Boolean =
        file.isFile && file.length() in 1..maxPageBytes

    fun addBytes(current: Long, addition: Long, maxTotalBytes: Long): Long? {
        if (current < 0L || addition < 0L || current > maxTotalBytes - addition) return null
        return current + addition
    }

    fun progress(completed: Int, total: Int): Float =
        if (total <= 0) 0f else completed.coerceIn(0, total).toFloat() / total
}
