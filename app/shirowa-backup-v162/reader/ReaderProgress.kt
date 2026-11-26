package app.shirowa.reader

import kotlin.math.roundToInt

/** A bounded, display-ready view of the persisted zero-based page index. */
data class ReaderProgress(
    val pageIndex: Int,
    val pageCount: Int,
    val pageNumber: Int,
    val fraction: Float,
    val percent: Int
)

/**
 * Converts a stored or transient page index into safe UI progress.
 * Empty chapters deliberately report page 0 of 0 and 0%.
 */
fun readerProgress(pageIndex: Int, pageCount: Int): ReaderProgress {
    val safeCount = pageCount.coerceAtLeast(0)
    val safeIndex = if (safeCount == 0) 0 else pageIndex.coerceIn(0, safeCount - 1)
    val pageNumber = if (safeCount == 0) 0 else safeIndex + 1
    val fraction = if (safeCount == 0) 0f else pageNumber.toFloat() / safeCount
    return ReaderProgress(
        pageIndex = safeIndex,
        pageCount = safeCount,
        pageNumber = pageNumber,
        fraction = fraction,
        percent = (fraction * 100f).roundToInt().coerceIn(0, 100)
    )
}
