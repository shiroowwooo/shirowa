package app.shirowa

import app.shirowa.importer.ArchiveEntrySafety
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveSafetyTest {
    @Test fun rejectsTraversal() {
        assertFalse(ArchiveEntrySafety.isSafe("../etc/passwd"))
        assertFalse(ArchiveEntrySafety.isSafe("a/../../b"))
        assertFalse(ArchiveEntrySafety.isSafe("/abs/path"))
        assertFalse(ArchiveEntrySafety.isSafe("C:\\win"))
        assertFalse(ArchiveEntrySafety.isSafe("__MACOSX/x"))
    }
    @Test fun acceptsNormal() {
        assertTrue(ArchiveEntrySafety.isSafe("chapter/page01.jpg"))
        assertTrue(ArchiveEntrySafety.isSafe("page1.png"))
    }
    @Test fun naturalOrdering() {
        val sorted = listOf("page10.jpg","page2.jpg","page1.jpg").sortedWith(ArchiveEntrySafety::compareNatural)
        assertEquals(listOf("page1.jpg","page2.jpg","page10.jpg"), sorted)
    }
    private fun assertEquals(a: Any, b: Any) = org.junit.Assert.assertEquals(a, b)
}
