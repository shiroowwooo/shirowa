package app.shirowa.storage


import java.io.File
import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("shirowa-download-lifecycle-").toFile()
    try {
        val downloads = File(root, "downloads/chapterA").apply { mkdirs() }
        val oldPart = File(downloads, "old.jpg.part").apply { writeBytes(ByteArray(7)); setLastModified(1_000L) }
        val freshPart = File(downloads, "fresh.jpg.part").apply { writeBytes(ByteArray(5)); setLastModified(90_000L) }
        val completed = File(downloads, "page.jpg").apply { writeBytes(ByteArray(3)); setLastModified(1_000L) }
        val unrelated = File(downloads, "note.txt").apply { writeBytes(ByteArray(2)); setLastModified(1_000L) }
        val result = DownloadStorageLifecycle.pruneStalePartFiles(root, nowMillis = 100_000L, staleAgeMillis = 50_000L)
        check(result.files == 1)
        check(result.bytes == 7L)
        check(!oldPart.exists())
        check(freshPart.exists())
        check(completed.exists())
        check(unrelated.exists())
        check(DownloadStorageLifecycle.pruneStalePartFiles(root, 100_000L, 50_000L).files == 0)
        check(runCatching { DownloadStorageLifecycle.pruneStalePartFiles(root, 1L, -1L) }.isFailure)
        println("DownloadStorageLifecycleSmoke: 7 checks passed")
    } finally { root.deleteRecursively() }
}
