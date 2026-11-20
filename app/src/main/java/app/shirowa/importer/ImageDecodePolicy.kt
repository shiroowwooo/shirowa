package app.shirowa.importer

/** Pure bounds policy shared by Android page validation and JVM smoke tests. */
internal object ImageDecodePolicy {
    const val MAX_SOURCE_PIXELS = 50_000_000L
    const val MAX_DECODE_PIXELS = 4_000_000L

    /** Returns a power-of-two BitmapFactory sample size that bounds the decoded pixel count. */
    fun sampleSize(width: Int, height: Int): Int {
        require(width > 0 && height > 0) { "Image dimensions must be positive." }
        val sourcePixels = width.toLong() * height.toLong()
        require(sourcePixels <= MAX_SOURCE_PIXELS) { "Image dimensions exceed the 50 million pixel limit." }

        var sample = 1
        while (scaledDimension(width, sample) * scaledDimension(height, sample) > MAX_DECODE_PIXELS) {
            sample *= 2
        }
        return sample
    }

    private fun scaledDimension(value: Int, sample: Int): Long =
        (value.toLong() + sample - 1L) / sample
}
