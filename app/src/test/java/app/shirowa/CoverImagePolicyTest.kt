package app.shirowa

import app.shirowa.data.CoverImagePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverImagePolicyTest {
    @Test fun mangadexSizeExpansion() {
        val c = CoverImagePolicy.mangaCandidates("https://uploads.mangadex.org/covers/id/file.jpg.256.jpg", null)
        assertEquals("https://uploads.mangadex.org/covers/id/file.jpg.512.jpg", c.first())
    }
    @Test fun localFilePassthrough() {
        val c = CoverImagePolicy.mangaCandidates("/data/app/library/x/pages/00000.jpg", null)
        assertEquals(1, c.size); assertTrue(c.first().startsWith("file://"))
    }
    @Test fun initial() { assertEquals("S", CoverImagePolicy.initial("shirowa")) }
}
