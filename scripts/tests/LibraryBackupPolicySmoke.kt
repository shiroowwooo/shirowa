package app.shirowa.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

private fun backupCheck(condition: Boolean, message: String) {
    if (!condition) error("LibraryBackupPolicy smoke failed: $message")
}


fun main() {
    var checks = 0
    fun check(condition: Boolean, message: String) { backupCheck(condition, message); checks++ }

    check(LibraryBackupPolicy.safeEntryName(0, 0, "jpg") == "pages/c0/p00000.jpg", "first page entry")
    check(LibraryBackupPolicy.safeEntryName(23, 499, ".WEBP") == "pages/c23/p00499.webp", "extension normalized")
    check(LibraryBackupPolicy.safeEntryName(4, 1, "jpeg").endsWith("p00001.jpeg"), "jpeg extension")
    check(runCatching { LibraryBackupPolicy.safeEntryName(-1, 0, "jpg") }.isFailure, "negative chapter index rejected")
    check(runCatching { LibraryBackupPolicy.safeEntryName(0, 500, "jpg") }.isFailure, "page index cap")
    check(runCatching { LibraryBackupPolicy.safeEntryName(0, 0, "svg") }.isFailure, "unsupported page type")

    val good = "pages/c12/p00042.avif"
    LibraryBackupPolicy.validateEntryName(good)
    check(runCatching { LibraryBackupPolicy.validateEntryName("../escape") }.isFailure, "traversal rejected")
    check(runCatching { LibraryBackupPolicy.validateEntryName("/absolute") }.isFailure, "absolute path rejected")
    check(runCatching { LibraryBackupPolicy.validateEntryName("pages\\c1\\p00000.jpg") }.isFailure, "backslashes rejected")
    check(runCatching { LibraryBackupPolicy.validateEntryName("pages/c1/p00000.svg") }.isFailure, "unexpected entry rejected")

    LibraryBackupPolicy.validateCounts(0, 0, 0)
    LibraryBackupPolicy.validateCounts(200, 5000, 10000)
    check(runCatching { LibraryBackupPolicy.validateCounts(201, 0, 0) }.isFailure, "title cap")
    check(runCatching { LibraryBackupPolicy.validateCounts(0, 5001, 0) }.isFailure, "chapter cap")
    check(runCatching { LibraryBackupPolicy.validateCounts(0, 0, 10001) }.isFailure, "page cap")
    LibraryBackupPolicy.validateChapterPageCount(500)
    check(runCatching { LibraryBackupPolicy.validateChapterPageCount(501) }.isFailure, "chapter page cap")
    LibraryBackupPolicy.validateManifestSize(LibraryBackupPolicy.MAX_MANIFEST_BYTES)
    check(runCatching { LibraryBackupPolicy.validateManifestSize(0) }.isFailure, "empty manifest rejected")
    check(runCatching { LibraryBackupPolicy.validateManifestSize(LibraryBackupPolicy.MAX_MANIFEST_BYTES + 1) }.isFailure, "manifest cap")

    val out = ByteArrayOutputStream()
    val copied = LibraryBackupPolicy.copyBounded(ByteArrayInputStream("shirowa".toByteArray()), out, 7)
    check(copied == 7L && out.toString("UTF-8") == "shirowa", "bounded copy success")
    check(runCatching { LibraryBackupPolicy.copyBounded(ByteArrayInputStream(ByteArray(8)), ByteArrayOutputStream(), 7) }.isFailure, "copy limit enforced")
    check(runCatching { LibraryBackupPolicy.copyBounded(ByteArrayInputStream(ByteArray(1)), ByteArrayOutputStream(), -1) }.isFailure, "negative copy limit")
    val zeroReadInput = object : java.io.InputStream() {
        private val data = byteArrayOf(6, 7)
        private var index = 0
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
        override fun read(): Int = if (index >= data.size) -1 else data[index++].toInt() and 0xff
    }
    val zeroReadOutput = ByteArrayOutputStream()
    check(LibraryBackupPolicy.copyBounded(zeroReadInput, zeroReadOutput, 2) == 2L && zeroReadOutput.toByteArray().contentEquals(byteArrayOf(6, 7)), "zero-length bulk read fallback")

    val root = java.nio.file.Files.createTempDirectory("shirowa-backup-policy-").toFile()
    try {
        val files = File(root, "files").apply { mkdirs() }
        val library = File(files, "library/manga/chapter/pages").apply { mkdirs() }
        val page = File(library, "page.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        check(LibraryBackupPolicy.safePageFile(page, files) == page.canonicalFile, "library page accepted")
        val outside = File(root, "outside.jpg").apply { writeBytes(byteArrayOf(1)) }
        check(runCatching { LibraryBackupPolicy.safePageFile(outside, files) }.isFailure, "outside page rejected")
        val downloadPage = File(files, "downloads/chapter/pages/page.webp").apply { parentFile.mkdirs(); writeBytes(byteArrayOf(4)) }
        check(LibraryBackupPolicy.safePageFile(downloadPage, files) == downloadPage.canonicalFile, "download page accepted")
        val badRoots = File(root, "bad-files").apply { mkdirs() }
        val externalRoot = File(root, "external-library").apply { mkdirs() }
        File(externalRoot, "page.jpg").apply { writeBytes(byteArrayOf(9)) }
        val linkedLibrary = File(badRoots, "library")
        runCatching { java.nio.file.Files.createSymbolicLink(linkedLibrary.toPath(), externalRoot.toPath()) }.onSuccess {
            check(runCatching { LibraryBackupPolicy.safePageFile(File(linkedLibrary, "page.jpg"), badRoots) }.isFailure, "symlinked storage root rejected")
        }
        val link = File(library, "linked.jpg")
        runCatching { java.nio.file.Files.createSymbolicLink(link.toPath(), page.toPath()) }.onSuccess {
            check(runCatching { LibraryBackupPolicy.safePageFile(link, files) }.isFailure, "symbolic link rejected")
        }
    } finally {
        root.deleteRecursively()
    }

    println("LibraryBackupPolicySmoke: $checks checks passed")
}
