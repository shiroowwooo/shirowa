package app.shirowa

import app.shirowa.reader.readerProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderProgressTest {
    @Test fun emptyChapterIsZero() {
        val p = readerProgress(0, 0)
        assertEquals(0, p.pageNumber); assertEquals(0, p.pageCount); assertEquals(0, p.percent); assertEquals(0f, p.fraction, 0f)
    }
    @Test fun clampsIndexToRange() {
        assertEquals(1, readerProgress(-5, 10).pageNumber)
        assertEquals(10, readerProgress(99, 10).pageNumber)
    }
    @Test fun fractionAndPercent() {
        val p = readerProgress(4, 10)
        assertEquals(5, p.pageNumber); assertEquals(50, p.percent); assertEquals(0.5f, p.fraction, 0.0001f)
    }
    @Test fun lastPageIs100Percent() {
        assertEquals(100, readerProgress(9, 10).percent)
    }
    @Test fun negativeCountTreatedAsEmpty() {
        assertEquals(0, readerProgress(3, -1).pageCount)
    }
}
