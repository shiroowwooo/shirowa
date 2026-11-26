package app.shirowa.importer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Validates both image dimensions and actual pixel decoding. The second decode is sampled so an
 * untrusted archive cannot force a full-resolution bitmap allocation during import/download.
 */
internal object ImagePageValidator {
    fun validate(file: File, pageNumber: Int) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "Page $pageNumber is not a supported or readable image."
        }

        val sample = try {
            ImageDecodePolicy.sampleSize(bounds.outWidth, bounds.outHeight)
        } catch (failure: IllegalArgumentException) {
            throw IllegalArgumentException("Page $pageNumber: ${failure.message}", failure)
        }

        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = false
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
            inScaled = false
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: throw IllegalArgumentException("Page $pageNumber has a valid-looking header but its image data cannot be decoded.")
        try {
            require(decoded.width > 0 && decoded.height > 0) {
                "Page $pageNumber decoded with invalid dimensions."
            }
        } finally {
            decoded.recycle()
        }
    }
}
