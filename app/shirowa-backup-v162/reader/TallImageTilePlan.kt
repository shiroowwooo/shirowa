package app.shirowa.reader

/** A source-image rectangle. The bottom edge is exclusive, matching Android's Rect API. */
internal data class TallImageTileRegion(val top: Int, val bottom: Int) {
    val height: Int get() = bottom - top
}

/**
 * Pure layout and sampling policy for region-decoded reader images.
 * Tiles are deliberately small enough that a visible strip does not require a full-page bitmap.
 */
internal object TallImageTilePlan {
    const val DEFAULT_TILE_HEIGHT_PX = 1536
    const val MAX_SOURCE_PIXELS = 50_000_000L
    const val MAX_DECODE_PIXELS = 4_000_000L
    const val MAX_TILE_COUNT = 256

    fun regions(
        sourceWidth: Int,
        sourceHeight: Int,
        tileHeightPx: Int = DEFAULT_TILE_HEIGHT_PX
    ): List<TallImageTileRegion> {
        require(sourceWidth > 0 && sourceHeight > 0) { "Image dimensions must be positive." }
        require(tileHeightPx > 0) { "Tile height must be positive." }
        require(sourceWidth.toLong() * sourceHeight.toLong() <= MAX_SOURCE_PIXELS) {
            "Image dimensions exceed the 50 million pixel limit."
        }

        val count = (sourceHeight.toLong() + tileHeightPx - 1L) / tileHeightPx
        require(count <= MAX_TILE_COUNT) { "Image requires too many tiles to display safely." }
        return List(count.toInt()) { index ->
            val top = index * tileHeightPx
            TallImageTileRegion(top = top, bottom = minOf(sourceHeight, top + tileHeightPx))
        }
    }

    /**
     * Chooses a power-of-two sample close to the requested width while bounding each decoded strip
     * to four million pixels. The pixel ceiling takes priority on unusually wide displays.
     */
    fun sampleSize(
        sourceWidth: Int,
        targetWidth: Int,
        sourceTileHeight: Int = DEFAULT_TILE_HEIGHT_PX
    ): Int {
        require(sourceWidth > 0 && targetWidth > 0 && sourceTileHeight > 0) {
            "Image and target dimensions must be positive."
        }
        var sample = 1
        while (sourceWidth.toLong() / (sample.toLong() * 2L) >= targetWidth.toLong()) {
            sample *= 2
        }
        while (ceilDiv(sourceWidth, sample) * ceilDiv(sourceTileHeight, sample) > MAX_DECODE_PIXELS) {
            sample *= 2
        }
        return sample
    }

    private fun ceilDiv(value: Int, divisor: Int): Long =
        (value.toLong() + divisor.toLong() - 1L) / divisor.toLong()

    fun displayHeightDp(regionHeightPx: Int, sourceWidthPx: Int, displayWidthDp: Float): Float {
        require(regionHeightPx > 0 && sourceWidthPx > 0) { "Image dimensions must be positive." }
        require(displayWidthDp > 0f && displayWidthDp.isFinite()) { "Display width must be positive." }
        return regionHeightPx.toFloat() / sourceWidthPx.toFloat() * displayWidthDp
    }
}
