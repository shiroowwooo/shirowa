package app.shirowa.storage

import app.shirowa.data.ChapterEntity
import java.io.File

fun main() {
    val appFiles = java.nio.file.Files.createTempDirectory("shirowa-files-").toFile()
    val outside = java.nio.file.Files.createTempDirectory("shirowa-outside-").toFile()
    try {
        val localRoot = File(appFiles, "library/manga-1/chapters/chapter-1/pages")
        check(localRoot.mkdirs())
        val localPage = File(localRoot, "00000.jpg").apply { writeBytes(byteArrayOf(1)) }
        val localChapter = ChapterEntity("chapter-1", "manga-1", "Chapter 1", localPage.absolutePath)
        check(ChapterFileStore.delete(appFiles, localChapter))
        check(!localRoot.parentFile!!.exists())

        val downloadRoot = File(appFiles, "downloads/download-1")
        check(downloadRoot.mkdirs())
        val downloadPage = File(downloadRoot, "00000.jpg").apply { writeBytes(byteArrayOf(1)) }
        val downloadedChapter = ChapterEntity("download-1", "manga-1", "Chapter 2", downloadPage.absolutePath)
        check(ChapterFileStore.delete(appFiles, downloadedChapter))
        check(!downloadRoot.exists())

        val outsidePage = File(outside, "outside.jpg").apply { writeBytes(byteArrayOf(1)) }
        val outsideChapter = ChapterEntity("bad", "manga-1", "Bad", outsidePage.absolutePath)
        check(!ChapterFileStore.delete(appFiles, outsideChapter))
        check(outsidePage.exists())

        val mixedRoot = File(appFiles, "library/manga-1/chapters/chapter-mixed/pages")
        check(mixedRoot.mkdirs())
        val safePage = File(mixedRoot, "00000.jpg").apply { writeBytes(byteArrayOf(1)) }
        val mixedChapter = ChapterEntity("mixed", "manga-1", "Mixed", "${safePage.absolutePath}\n${outsidePage.absolutePath}")
        check(!ChapterFileStore.delete(appFiles, mixedChapter))
        check(safePage.exists() && outsidePage.exists())
        check(!ChapterFileStore.deleteDownload(appFiles, "../outside"))
        println("ChapterFileStoreSmoke: 9 checks passed")
    } finally {
        appFiles.deleteRecursively()
        outside.deleteRecursively()
    }
}
