package app.shirowa.downloads

import java.io.File

fun main() {
    val folder = java.nio.file.Files.createTempDirectory("shirowa-checkpoint-").toFile()
    try {
        val missing = File(folder, "missing.jpg")
        check(!DownloadCheckpoint.isReusable(missing, 10))

        val empty = File(folder, "empty.jpg").apply { writeBytes(byteArrayOf()) }
        check(!DownloadCheckpoint.isReusable(empty, 10))

        val valid = File(folder, "valid.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        check(DownloadCheckpoint.isReusable(valid, 10))

        val oversized = File(folder, "oversized.jpg").apply { writeBytes(ByteArray(11)) }
        check(!DownloadCheckpoint.isReusable(oversized, 10))

        check(DownloadCheckpoint.addBytes(5, 5, 10) == 10L)
        check(DownloadCheckpoint.addBytes(6, 5, 10) == null)
        check(DownloadCheckpoint.addBytes(-1, 1, 10) == null)
        check(DownloadCheckpoint.progress(2, 4) == 0.5f)
        check(DownloadCheckpoint.progress(9, 4) == 1f)
        check(DownloadCheckpoint.progress(1, 0) == 0f)
        println("DownloadCheckpointSmoke: 10 checks passed")
    } finally {
        folder.deleteRecursively()
    }
}
