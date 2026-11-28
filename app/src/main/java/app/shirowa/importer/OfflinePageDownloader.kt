package app.shirowa.importer

import android.os.Build
import app.shirowa.data.PageItem
import app.shirowa.data.SourceReaderPolicy
import app.shirowa.downloads.DownloadCheckpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlin.coroutines.coroutineContext

/** Downloads user-supplied HTTPS image URLs for offline reading. The caller is responsible
 * for ensuring that the user is authorized to download the content from its provider. */
class OfflinePageDownloader(private val filesDir: File) {
    /** Source-aware overload: each page keeps the referer reported by its adapter. */
    suspend fun downloadChapter(
        chapterId: String,
        pages: List<PageItem>,
        onProgress: suspend (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): List<File> = downloadChapterInternal(chapterId, pages.map { it.url }, pages.map { it.referer }, onProgress)

    suspend fun downloadChapter(
        chapterId: String,
        pageUrls: List<String>,
        referer: String? = null,
        onProgress: suspend (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): List<File> = downloadChapterInternal(chapterId, pageUrls, pageUrls.map { referer }, onProgress)

    private suspend fun downloadChapterInternal(
        chapterId: String,
        pageUrls: List<String>,
        referers: List<String?>,
        onProgress: suspend (completed: Int, total: Int) -> Unit
    ): List<File> = withContext(Dispatchers.IO) {
        require(chapterId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid chapter identifier." }
        require(pageUrls.isNotEmpty()) { "Add at least one page URL." }
        require(pageUrls.size <= MAX_PAGES) { "A chapter can contain at most $MAX_PAGES pages." }
        require(referers.size == pageUrls.size) { "Page referer list does not match the page list." }
        val folder = File(filesDir, "downloads/$chapterId").apply {
            require(mkdirs() || isDirectory) { "Could not create the download folder." }
        }
        // A stopped worker may leave a temporary response. It is never treated as a completed page.
        folder.listFiles()?.filter { it.isFile && it.name.endsWith(".part") }?.forEach { it.delete() }

        val targets = pageUrls.mapIndexed { index, pageUrl ->
            coroutineContext.ensureActive()
            val output = pageFile(folder, index, pageUrl)
            val reusable = if (DownloadCheckpoint.isReusable(output, MAX_PAGE_BYTES)) {
                try {
                    ImagePageValidator.validate(output, index + 1)
                    true
                } catch (_: Exception) {
                    false
                }
            } else {
                false
            }
            if (!reusable && output.exists()) {
                require(output.delete()) { "Could not replace an incomplete page ${index + 1}." }
            }
            PageTarget(index, pageUrl, referers[index], output, reusable)
        }

        // Count every already-verified page before reporting progress. A resumed task therefore
        // does not briefly jump back to 0% or redownload pages that were committed before pause.
        var totalBytes = 0L
        val reusableCount = targets.count { it.reusable }
        targets.filter { it.reusable }.forEach { target ->
            totalBytes = DownloadCheckpoint.addBytes(totalBytes, target.output.length(), MAX_CHAPTER_BYTES)
                ?: error("Chapter exceeds the 1 GB download limit.")
        }
        onProgress(reusableCount, pageUrls.size)

        val completed = arrayOfNulls<File>(pageUrls.size)
        targets.filter { it.reusable }.forEach { target -> completed[target.index] = target.output }
        var completedCount = reusableCount
        try {
            targets.filterNot { it.reusable }.forEach { target ->
                coroutineContext.ensureActive()
                val page = downloadPage(folder, target.index, target.url, target.output, target.referer)
                totalBytes = DownloadCheckpoint.addBytes(totalBytes, page.length(), MAX_CHAPTER_BYTES)
                    ?: run {
                        page.delete()
                        error("Chapter exceeds the 1 GB download limit.")
                    }
                completed[target.index] = page
                completedCount++
                onProgress(completedCount, pageUrls.size)
            }
            completed.mapIndexed { index, file ->
                file ?: error("Page ${index + 1} was not downloaded.")
            }
        } catch (failure: Throwable) {
            // Keep verified pages so a retry or user-initiated resume continues at the first missing page.
            folder.listFiles()?.filter { it.isFile && it.name.endsWith(".part") }?.forEach { it.delete() }
            throw failure
        }
    }

    private fun pageFile(folder: File, pageIndex: Int, pageUrl: String): File {
        val uri = URI(pageUrl)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "Only valid HTTPS page URLs are accepted."
        }
        val requestedExtension = uri.path.substringAfterLast('.', "jpg").lowercase()
        val extension = requestedExtension.takeIf {
            it in IMAGE_EXTENSIONS && (it != "avif" || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        } ?: "jpg"
        return File(folder, "%05d.%s".format(pageIndex, extension))
    }

    private suspend fun downloadPage(folder: File, pageIndex: Int, pageUrl: String, output: File, referer: String?): File {
        val url = URI(pageUrl).toURL()
        val temporary = File(folder, output.name + ".part")
        val connection = openHttpsConnection(url, referer)
        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                val message = "Page ${pageIndex + 1} download failed: HTTP $responseCode"
                if (responseCode == 408 || responseCode == 429 || responseCode >= 500) throw java.io.IOException(message)
                throw IllegalStateException(message)
            }
            val contentType = connection.contentType?.substringBefore(';')?.trim()?.lowercase()
            require(contentType == null || contentType.startsWith("image/") || contentType == "application/octet-stream") {
                "Page ${pageIndex + 1} did not return an image."
            }
            require(connection.contentLengthLong <= MAX_PAGE_BYTES || connection.contentLengthLong < 0) {
                "Page ${pageIndex + 1} exceeds the 100 MB limit."
            }
            connection.inputStream.use { input -> temporary.outputStream().use { out ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_PAGE_BYTES) { "Page ${pageIndex + 1} exceeds the 100 MB limit." }
                    out.write(buffer, 0, count)
                }
            } }
            require(temporary.length() > 0L) { "Page ${pageIndex + 1} was empty." }
            ImagePageValidator.validate(temporary, pageIndex + 1)
            require(temporary.renameTo(output)) { "Could not save page ${pageIndex + 1}." }
            return output
        } catch (failure: Throwable) {
            temporary.delete()
            output.delete()
            throw failure
        } finally {
            connection.disconnect()
        }
    }

    private fun openHttpsConnection(initialUrl: URL, referer: String?): HttpURLConnection {
        var current = initialUrl
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            require(current.protocol.equals("https", ignoreCase = true)) {
                "Redirected page URL is not HTTPS."
            }
            val connection = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", SourceReaderPolicy.IMAGE_USER_AGENT)
                setRequestProperty("Accept", SourceReaderPolicy.IMAGE_ACCEPT)
                setRequestProperty("Accept-Language", SourceReaderPolicy.ACCEPT_LANGUAGE)
                setRequestProperty("Cache-Control", "no-cache")
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
            }
            connection.connect()
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                require(!location.isNullOrBlank() && redirectCount < MAX_REDIRECTS) {
                    "Page URL redirected too many times or omitted its destination."
                }
                current = current.toURI().resolve(location).toURL()
                require(current.protocol.equals("https", ignoreCase = true)) {
                    "Redirected page URL is not HTTPS."
                }
            } else {
                return connection
            }
        }
        error("Too many redirects.")
    }

    private data class PageTarget(
        val index: Int,
        val url: String,
        val referer: String?,
        val output: File,
        val reusable: Boolean
    )

    private companion object {
        const val MAX_PAGES = 500
        const val MAX_REDIRECTS = 5
        const val MAX_PAGE_BYTES = 100L * 1024 * 1024
        const val MAX_CHAPTER_BYTES = 1024L * 1024 * 1024
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")
    }
}
