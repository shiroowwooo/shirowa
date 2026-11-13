package app.shirowa.importer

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
    suspend fun downloadChapter(
        chapterId: String,
        pageUrls: List<String>,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): List<File> = withContext(Dispatchers.IO) {
        require(chapterId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Invalid chapter identifier." }
        require(pageUrls.isNotEmpty()) { "Add at least one page URL." }
        require(pageUrls.size <= MAX_PAGES) { "A chapter can contain at most $MAX_PAGES pages." }
        val folder = File(filesDir, "downloads/$chapterId").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val completed = mutableListOf<File>()
        var totalBytes = 0L
        try {
            pageUrls.forEachIndexed { index, pageUrl ->
                coroutineContext.ensureActive()
                val page = downloadPage(folder, index, pageUrl)
                totalBytes += page.length()
                require(totalBytes <= MAX_CHAPTER_BYTES) { "Chapter exceeds the 1 GB download limit." }
                completed += page
                onProgress(completed.size, pageUrls.size)
            }
            completed
        } catch (failure: Throwable) {
            folder.deleteRecursively()
            throw failure
        }
    }

    private suspend fun downloadPage(folder: File, pageIndex: Int, pageUrl: String): File {
        val uri = URI(pageUrl)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "Only valid HTTPS page URLs are accepted."
        }
        val url = uri.toURL()
        val extension = uri.path.substringAfterLast('.', "jpg").lowercase()
            .takeIf { it in IMAGE_EXTENSIONS } ?: "jpg"
        val output = File(folder, "%05d.%s".format(pageIndex, extension))
        val temporary = File(folder, output.name + ".part")
        val connection = openHttpsConnection(url)
        try {
            connection.connect()
            require(connection.responseCode in 200..299) {
                "Page ${pageIndex + 1} download failed: HTTP ${connection.responseCode}"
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
            require(temporary.renameTo(output)) { "Could not save page ${pageIndex + 1}." }
            return output
        } catch (failure: Throwable) {
            temporary.delete()
            throw failure
        } finally {
            connection.disconnect()
        }
    }

    private fun openHttpsConnection(initialUrl: URL): HttpURLConnection {
        var current = initialUrl
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            require(current.protocol.equals("https", ignoreCase = true)) {
                "Redirected page URL is not HTTPS."
            }
            val connection = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Shirowa/0.3 Android")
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

    private companion object {
        const val MAX_PAGES = 500
        const val MAX_REDIRECTS = 5
        const val MAX_PAGE_BYTES = 100L * 1024 * 1024
        const val MAX_CHAPTER_BYTES = 1024L * 1024 * 1024
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")
    }
}
