package app.shirowa.reader

import java.io.File
import java.io.RandomAccessFile

/** Reads the WebP VP8X animation feature bit without decoding image pixels. */
internal object WebpAnimationPolicy {
    fun isAnimated(file: File): Boolean {
        if (!file.isFile || file.length() < HEADER_SIZE) return false
        return try {
            RandomAccessFile(file, "r").use { input ->
                val header = ByteArray(HEADER_SIZE)
                input.readFully(header)
                isAnimatedHeader(header)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isAnimatedHeader(header: ByteArray): Boolean {
        if (header.size < HEADER_SIZE) return false
        if (!header.matchesAscii(0, "RIFF") || !header.matchesAscii(8, "WEBP")) return false
        if (!header.matchesAscii(12, "VP8X")) return false
        val chunkSize = (header[16].toLong() and 0xff) or
            ((header[17].toLong() and 0xff) shl 8) or
            ((header[18].toLong() and 0xff) shl 16) or
            ((header[19].toLong() and 0xff) shl 24)
        if (chunkSize < 10L) return false
        return (header[20].toInt() and ANIMATION_FLAG) != 0
    }

    private fun ByteArray.matchesAscii(offset: Int, expected: String): Boolean =
        expected.indices.all { index -> this[offset + index].toInt().toChar() == expected[index] }

    private const val HEADER_SIZE = 21
    private const val ANIMATION_FLAG = 0x02
}
