package app.shirowa.importer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

fun main() {
    var checks = 0
    fun expectFailure(block: () -> Unit) {
        try {
            block()
            error("Expected validation to fail")
        } catch (_: IllegalArgumentException) {
            checks++
        }
    }
    fun pass() { checks++ }

    check(ArchiveImportPolicy.archiveExtension("comic.CBZ") == "cbz"); pass()
    check(ArchiveImportPolicy.archiveExtension("chapter.cbr") == "cbr"); pass()
    expectFailure { ArchiveImportPolicy.archiveExtension("chapter.zip") }

    check(ArchiveImportPolicy.isSupportedImage("page.jpeg", allowAvif = false)); pass()
    check(!ArchiveImportPolicy.isSupportedImage("page.avif", allowAvif = false)); pass()
    check(ArchiveImportPolicy.isSupportedImage("page.avif", allowAvif = true)); pass()
    check(ArchiveImportPolicy.isSafeImageEntry("nested/page2.jpg", allowAvif = false)); pass()
    check(!ArchiveImportPolicy.isSafeImageEntry("../page2.jpg", allowAvif = false)); pass()

    check(ArchiveImportPolicy.safeLeafName("nested/page 2.jpg") == "page 2.jpg"); pass()
    check(ArchiveImportPolicy.safeLeafName("nested\\page 3.png") == "page 3.png"); pass()
    check(ArchiveImportPolicy.safeLeafName("bad:name?.png") == "bad_name_.png"); pass()
    check(ArchiveImportPolicy.safeLeafName("folder/..") == "page"); pass()
    val longUnicode = ArchiveImportPolicy.safeLeafName("folder/" + "界".repeat(100) + ".jpg")
    check(longUnicode.toByteArray(Charsets.UTF_8).size <= 180); pass()
    check(ArchiveImportPolicy.safeLeafName("folder/漢字.jpg").contains("漢字")); pass()

    ArchiveImportPolicy.checkEntryCount(ArchiveImportPolicy.MAX_ARCHIVE_ENTRIES); pass()
    expectFailure { ArchiveImportPolicy.checkEntryCount(ArchiveImportPolicy.MAX_ARCHIVE_ENTRIES + 1) }
    ArchiveImportPolicy.checkPageCount(ArchiveImportPolicy.MAX_PAGES); pass()
    expectFailure { ArchiveImportPolicy.checkPageCount(ArchiveImportPolicy.MAX_PAGES + 1) }

    ArchiveImportPolicy.checkZipDeclaredPageSize(-1); pass()
    ArchiveImportPolicy.checkZipDeclaredPageSize(1); pass()
    expectFailure { ArchiveImportPolicy.checkZipDeclaredPageSize(0) }
    expectFailure { ArchiveImportPolicy.checkZipDeclaredPageSize(ArchiveImportPolicy.MAX_PAGE_BYTES + 1) }
    ArchiveImportPolicy.checkRarDeclaredPageSize(1); pass()
    expectFailure { ArchiveImportPolicy.checkRarDeclaredPageSize(0) }

    ArchiveImportPolicy.validateActualPageSize(10, 10); pass()
    expectFailure { ArchiveImportPolicy.validateActualPageSize(10, 11) }
    expectFailure { ArchiveImportPolicy.validateActualPageSize(0) }
    check(ArchiveImportPolicy.checkedTotal(2, 3) == 5L); pass()
    expectFailure { ArchiveImportPolicy.checkedTotal(2, 0) }
    check(ArchiveImportPolicy.checkedTotal(ArchiveImportPolicy.MAX_TOTAL_BYTES - 1, 1) == ArchiveImportPolicy.MAX_TOTAL_BYTES); pass()
    expectFailure { ArchiveImportPolicy.checkedTotal(ArchiveImportPolicy.MAX_TOTAL_BYTES, 1) }
    check(ArchiveImportPolicy.remainingTotalBytes(ArchiveImportPolicy.MAX_TOTAL_BYTES) == 0L); pass()
    expectFailure { ArchiveImportPolicy.remainingTotalBytes(ArchiveImportPolicy.MAX_TOTAL_BYTES + 1) }

    val exactOut = ByteArrayOutputStream()
    check(ArchiveImportPolicy.copyBounded(ByteArrayInputStream(byteArrayOf(1, 2, 3)), exactOut, 3, "too big") == 3L); pass()
    check(exactOut.toByteArray().contentEquals(byteArrayOf(1, 2, 3))); pass()
    val zeroReadStream = object : ByteArrayInputStream(byteArrayOf(4, 5, 6)) {
        private var returnZeroOnce = true
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (returnZeroOnce) { returnZeroOnce = false; return 0 }
            return super.read(buffer, offset, length)
        }
    }
    val zeroReadOut = ByteArrayOutputStream()
    check(ArchiveImportPolicy.copyBounded(zeroReadStream, zeroReadOut, 3, "zero-read cap") == 3L); pass()
    check(zeroReadOut.toByteArray().contentEquals(byteArrayOf(4, 5, 6))); pass()
    val partialOut = ByteArrayOutputStream()
    expectFailure { ArchiveImportPolicy.copyBounded(ByteArrayInputStream(byteArrayOf(1, 2, 3)), partialOut, 2, "copy cap") }
    check(partialOut.toByteArray().isEmpty()); pass()

    val boundedOut = ByteArrayOutputStream()
    val bounded = LimitedOutputStream(boundedOut, 2, "write cap")
    bounded.write(byteArrayOf(7, 8))
    check(bounded.bytesWritten == 2L); pass()
    check(boundedOut.toByteArray().contentEquals(byteArrayOf(7, 8))); pass()
    expectFailure { bounded.write(9) }
    val singleOut = ByteArrayOutputStream()
    val single = LimitedOutputStream(singleOut, 0, "single cap")
    expectFailure { single.write(1) }

    println("ArchiveImportPolicySmoke: $checks checks passed")
}
