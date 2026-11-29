package app.shirowa.importer

import java.io.OutputStream
import java.nio.charset.StandardCharsets

/** JVM-only limits and filename helpers shared by the CBZ/CBR importer. */
internal object ArchiveImportPolicy {
    const val MAX_ARCHIVE_ENTRIES = 20_000
    const val MAX_PAGES = 500
    const val MAX_PAGE_BYTES = 100L * 1024 * 1024
    const val MAX_ARCHIVE_BYTES = 1024L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 1024L * 1024 * 1024
    private const val MAX_LEAF_BYTES = 180

    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")

    fun archiveExtension(displayName: String): String = displayName.substringAfterLast('.', "").lowercase().also {
        require(it == "cbz" || it == "cbr") { "Choose a .cbz or .cbr archive." }
    }

    /** Canonical container kind used to pick the extractor. CBZ is ZIP; CBR is RAR. */
    fun archiveKind(extension: String): String = when (extension.lowercase()) {
        "cbr" -> "rar"
        else -> "zip"
    }


    fun isSupportedImage(name: String, allowAvif: Boolean): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase()
        return extension in imageExtensions && (extension != "avif" || allowAvif)
    }

    fun isSafeImageEntry(name: String, allowAvif: Boolean): Boolean =
        ArchiveEntrySafety.isSafe(name) && isSupportedImage(name, allowAvif)

    /** Turns a nested archive name into a short, safe single-component destination filename. */
    fun safeLeafName(entryName: String): String {
        val normalized = entryName.replace('\\', '/')
        val leaf = normalized.substringAfterLast('/')
        val cleaned = leaf.map { character ->
            if (character.code < 0x20 || character.code == 0x7f || character in "<>:\\|?*") '_' else character
        }.joinToString("").trim().trim('.')
        val candidate = cleaned.ifBlank { "page" }
        return truncateUtf8(candidate, MAX_LEAF_BYTES).ifBlank { "page" }
    }

    private fun truncateUtf8(value: String, maxBytes: Int): String {
        val result = StringBuilder()
        var used = 0
        var index = 0
        while (index < value.length) {
            val codePoint = value.codePointAt(index)
            val chunk = String(Character.toChars(codePoint))
            val size = chunk.toByteArray(StandardCharsets.UTF_8).size
            if (used + size > maxBytes) break
            result.append(chunk)
            used += size
            index += Character.charCount(codePoint)
        }
        return result.toString()
    }

    fun checkEntryCount(count: Int) {
        require(count in 0..MAX_ARCHIVE_ENTRIES) {
            "Archive contains too many entries (limit: $MAX_ARCHIVE_ENTRIES)."
        }
    }

    fun checkPageCount(count: Int) {
        require(count in 0..MAX_PAGES) { "Archive contains too many pages (limit: $MAX_PAGES)." }
    }

    fun checkZipDeclaredPageSize(size: Long) {
        require(size == -1L || size in 1..MAX_PAGE_BYTES) {
            "An archive page has an invalid size or exceeds the 100 MB limit."
        }
    }

    fun checkRarDeclaredPageSize(size: Long) {
        require(size in 1..MAX_PAGE_BYTES) { "An archive page has an invalid size or exceeds the 100 MB limit." }
    }

    fun checkedTotal(current: Long, addition: Long): Long {
        require(addition > 0L && current in 0..MAX_TOTAL_BYTES && addition <= MAX_TOTAL_BYTES - current) {
            "Archive exceeds Shirowa's 1 GB extraction limit."
        }
        return current + addition
    }

    fun validateActualPageSize(actual: Long, declared: Long = -1L) {
        require(actual in 1..MAX_PAGE_BYTES) { "An archive page has an invalid or excessive extracted size." }
        require(declared == -1L || actual == declared) {
            "An extracted page does not match its archive size metadata; the archive may be damaged."
        }
    }

    fun remainingTotalBytes(current: Long): Long {
        require(current in 0..MAX_TOTAL_BYTES) { "Archive exceeds Shirowa's 1 GB extraction limit." }
        return MAX_TOTAL_BYTES - current
    }

    fun copyBounded(input: java.io.InputStream, output: OutputStream, limit: Long, message: String): Long {
        require(limit >= 0L)
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var copied = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) {
                val single = input.read()
                if (single < 0) break
                require(1L <= limit - copied) { message }
                output.write(single)
                copied++
                continue
            }
            require(count.toLong() <= limit - copied) { message }
            output.write(buffer, 0, count)
            copied += count
        }
        return copied
    }
}

/** Prevents RAR extraction from writing more than its declared per-page/remaining budget. */
internal class LimitedOutputStream(
    private val delegate: OutputStream,
    private val limit: Long,
    private val limitMessage: String
) : OutputStream() {
    var bytesWritten: Long = 0L
        private set


    init { require(limit >= 0L) }

    override fun write(value: Int) {
        ensureCapacity(1)
        delegate.write(value)
        bytesWritten++
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        require(offset >= 0 && length >= 0 && offset <= buffer.size - length) { "Invalid output range." }
        if (length == 0) return
        ensureCapacity(length)
        delegate.write(buffer, offset, length)
        bytesWritten += length
    }

    private fun ensureCapacity(length: Int) {
        require(length.toLong() <= limit - bytesWritten) { limitMessage }
    }

    override fun flush() = delegate.flush()
    override fun close() = delegate.close()
}
