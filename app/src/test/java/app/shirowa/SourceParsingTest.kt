package app.shirowa

import app.shirowa.data.SourceParsing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceParsingTest {
    @Test fun rejectsNonHttps() {
        assertNull(SourceParsing.normalizeHttpsUrl("http://x/y", "https://x/"))
        assertNull(SourceParsing.normalizeHttpsUrl("javascript:alert(1)", "https://x/"))
        assertNull(SourceParsing.normalizeHttpsUrl("data:image/png;base64,AAA", "https://x/"))
    }
    @Test fun resolvesRelative() {
        assertEquals("https://x/a/b", SourceParsing.normalizeHttpsUrl("/a/b", "https://x/c"))
        assertEquals("https://x/a", SourceParsing.normalizeHttpsUrl("a", "https://x/c"))
        assertEquals("https://x/c/a", SourceParsing.normalizeHttpsUrl("a", "https://x/c/"))
    }
    @Test fun chapterNumber() {
        assertEquals(12f, SourceParsing.chapterNumber("Chapter 12"))
        assertEquals(3.5f, SourceParsing.chapterNumber("Episode 3.5"))
    }
    @Test fun bestSrcsetPicksLargest() {
        assertEquals("big.jpg", SourceParsing.bestSrcsetCandidate("small.jpg 1x, big.jpg 2x"))
    }
}
