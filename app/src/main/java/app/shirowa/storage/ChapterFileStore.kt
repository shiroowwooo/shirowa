package app.shirowa.storage

import app.shirowa.data.ChapterEntity
import java.io.File

/** Deletes only a chapter directory located beneath Shirowa's own library/download roots. */
object ChapterFileStore {
    fun delete(filesDir: File, chapter: ChapterEntity): Boolean {
        val pageFiles = chapter.pages().map { File(it).canonicalFile }
        val firstPage = pageFiles.firstOrNull() ?: return false
        val parent = firstPage.parentFile ?: return false
        val chapterRoot = (if (parent.name == "pages") parent.parentFile else parent)
            ?: return false
        val root = chapterRoot.canonicalFile
        val appRoot = filesDir.canonicalFile
        val libraryRoot = File(appRoot, "library").canonicalFile
        val downloadsRoot = File(appRoot, "downloads").canonicalFile
        if (!libraryRoot.isStrictChildOf(appRoot) || !downloadsRoot.isStrictChildOf(appRoot)) return false
        val allowed = root.isStrictChildOf(libraryRoot) || root.isStrictChildOf(downloadsRoot)
        if (!allowed) return false
        if (pageFiles.any { !it.isStrictChildOf(root) }) return false
        return chapterRoot.deleteRecursively()
    }


    /** Deletes an entire imported title directory beneath Shirowa's own library root. */
    fun deleteManga(filesDir: File, mangaId: String): Boolean {
        if (!mangaId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) return false
        val appRoot = filesDir.canonicalFile
        val libraryRoot = File(appRoot, "library").canonicalFile
        if (!libraryRoot.isStrictChildOf(appRoot)) return false
        val mangaRoot = File(libraryRoot, mangaId).canonicalFile
        if (!mangaRoot.isStrictChildOf(libraryRoot)) return false
        return !mangaRoot.exists() || mangaRoot.deleteRecursively()
    }

    fun deleteDownload(filesDir: File, downloadId: String): Boolean {
        if (!downloadId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) return false
        val appRoot = filesDir.canonicalFile
        val downloadsRoot = File(appRoot, "downloads").canonicalFile
        if (!downloadsRoot.isStrictChildOf(appRoot)) return false
        val chapterRoot = File(downloadsRoot, downloadId).canonicalFile
        if (!chapterRoot.isStrictChildOf(downloadsRoot)) return false
        return !chapterRoot.exists() || chapterRoot.deleteRecursively()
    }

    private fun File.isStrictChildOf(parent: File): Boolean {
        val parentPath = parent.canonicalPath.trimEnd(File.separatorChar) + File.separator
        return canonicalPath.startsWith(parentPath)
    }
}
