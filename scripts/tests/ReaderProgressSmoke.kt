package app.shirowa.reader

fun main() {
    var checks = 0
    fun verify(condition: Boolean, message: String) {
        check(condition) { message }
        checks++
    }

    val empty = readerProgress(pageIndex = 0, pageCount = 0)
    verify(empty.pageIndex == 0 && empty.pageNumber == 0 && empty.pageCount == 0, "empty chapter should report 0 of 0")
    verify(empty.fraction == 0f && empty.percent == 0, "empty chapter should have zero progress")

    val first = readerProgress(pageIndex = 0, pageCount = 4)
    verify(first.pageIndex == 0 && first.pageNumber == 1, "first page should be one-based for display")
    verify(first.fraction == 0.25f && first.percent == 25, "first of four pages should report 25 percent")

    val middle = readerProgress(pageIndex = 1, pageCount = 3)
    verify(middle.pageNumber == 2 && middle.percent == 67, "second of three pages should round to 67 percent")

    val last = readerProgress(pageIndex = 3, pageCount = 4)
    verify(last.pageIndex == 3 && last.pageNumber == 4, "last page should remain in range")
    verify(last.fraction == 1f && last.percent == 100, "last page should report complete progress")

    val negative = readerProgress(pageIndex = -50, pageCount = 6)
    verify(negative.pageIndex == 0 && negative.pageNumber == 1, "negative stored positions should clamp to the first page")

    val overflow = readerProgress(pageIndex = 500, pageCount = 6)
    verify(overflow.pageIndex == 5 && overflow.pageNumber == 6, "out-of-range stored positions should clamp to the last page")

    val negativeCount = readerProgress(pageIndex = 8, pageCount = -2)
    verify(negativeCount.pageCount == 0 && negativeCount.percent == 0, "negative page counts should be treated as empty")

    println("ReaderProgressSmoke: $checks checks passed")
}
