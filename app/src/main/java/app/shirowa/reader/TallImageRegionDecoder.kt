package app.shirowa.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import java.io.File

internal data class TallImageBounds(
    val width: Int,
    val height: Int,
    val mimeType: String?,
    val isAnimated: Boolean
) {
    val regions: List<TallImageTileRegion>
        get() = TallImageTilePlan.regions(width, height)
}

/** Android-backed metadata and bounded region decoding for tall local reader pages. */
internal object TallImageRegionDecoder {
    fun readBounds(path: String): TallImageBounds {
        val file = File(path)
        require(file.isFile && file.canRead()) { "The page file is missing or unreadable." }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        require(options.outWidth > 0 && options.outHeight > 0) {
            "This page is not a supported image."
        }
        TallImageTilePlan.regions(options.outWidth, options.outHeight)
        val animated = options.outMimeType == "image/gif" ||
            (options.outMimeType == "image/webp" && WebpAnimationPolicy.isAnimated(file))
        return TallImageBounds(options.outWidth, options.outHeight, options.outMimeType, animated)
    }


    fun decodeRegion(path: String, region: TallImageTileRegion, sampleSize: Int): Bitmap {
        require(sampleSize > 0 && sampleSize and (sampleSize - 1) == 0) {
            "Sample size must be a positive power of two."
        }
        val file = File(path)
        require(file.isFile && file.canRead()) { "The page file is missing or unreadable." }
        // Deprecated-but-correct: Android opens and retains its own seekable fd for region decoding.
        val decoder = BitmapRegionDecoder.newInstance(file.absolutePath, false)
            ?: throw IllegalArgumentException("This image format does not support region decoding.")
        try {
            val bounds = decoder.width to decoder.height
            require(region.top >= 0 && region.bottom <= bounds.second && region.top < region.bottom) {
                "Requested image tile is outside the page bounds."
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            return decoder.decodeRegion(Rect(0, region.top, bounds.first, region.bottom), options)
                ?: throw IllegalArgumentException("The page tile could not be decoded.")
        } finally {
            decoder.recycle()
        }
    }
}
