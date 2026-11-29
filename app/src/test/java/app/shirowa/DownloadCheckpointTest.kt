package app.shirowa

import app.shirowa.downloads.DownloadCheckpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DownloadCheckpointTest {
    @Test fun progressBounds() {
        assertEquals(0f, DownloadCheckpoint.progress(0, 0), 0f)
        assertEquals(0.5f, DownloadCheckpoint.progress(5, 10), 0.0001f)
        assertEquals(1f, DownloadCheckpoint.progress(10, 10), 0f)
        assertEquals(1f, DownloadCheckpoint.progress(15, 10), 0f) // clamped
    }
    @Test fun addBytesRespectsCeiling() {
        assertEquals(15L, DownloadCheckpoint.addBytes(5, 10, 100))
        assertNull(DownloadCheckpoint.addBytes(95, 10, 100))
        assertNull(DownloadCheckpoint.addBytes(-1, 1, 100))
    }
    @Test fun reusableRequiresNonemptyUnderLimit() {
        val f = File.createTempFile("page", ".jpg"); f.deleteOnExit(); f.writeBytes(byteArrayOf(1,2,3))
        assertTrue(DownloadCheckpoint.isReusable(f, 100))
        assertTrue(!DownloadCheckpoint.isReusable(f, 2))
        assertTrue(!DownloadCheckpoint.isReusable(File(f.parent, "nope.jpg"), 100))
    }
}
