package app.shirowa.importer

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun main() {
    val root = Files.createTempDirectory("shirowa-zip-smoke").toFile()
    var checks = 0
    fun pass() { checks++ }
    fun expectFailure(block: () -> Unit) {
        try {
            block()
            error("Expected ZIP extraction to fail")
        } catch (_: IllegalArgumentException) {
            checks++
        }
    }
    fun createZip(file: File, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    try {
        val cbz = File(root, "sample.cbz")
        createZip(cbz, listOf(
            "pages/page10.jpg" to byteArrayOf(10),
            "pages/page2.jpg" to byteArrayOf(2),
            "other/page2.jpg" to byteArrayOf(22),
            "pages/readme.txt" to byteArrayOf(0),
            "../escape.jpg" to byteArrayOf(99),
            "__MACOSX/hidden.jpg" to byteArrayOf(99),
            "pages/animated.gif" to byteArrayOf(7),
            "pages/avif.avif" to byteArrayOf(8),
            "windows\\page3.webp" to byteArrayOf(3)
        ))
        pass()
        val out = File(root, "pages")
        var validationCount = 0
        val pages = ZipPageExtractor.extract(cbz, out, allowAvif = false) { file, pageNumber ->
            check(file.isFile && file.length() == 1L)
            check(pageNumber == validationCount + 1)
            validationCount++
        }
        check(pages.size == 5 && validationCount == 5); pass()
        check(pages.map { it.readBytes().first().toInt() and 0xff } == listOf(22, 7, 2, 10, 3)); pass()
        check(pages.map { it.name } == listOf("00000_page2.jpg", "00001_animated.gif", "00002_page2.jpg", "00003_page10.jpg", "00004_page3.webp")); pass()
        check(pages.all { it.parentFile == out && it.name.matches(Regex("\\d{5}_[^/]+")) }); pass()
        check(pages[0].name != pages[2].name); pass()

        val noImages = File(root, "text-only.cbz")
        createZip(noImages, listOf("notes.txt" to "hello".toByteArray()))
        val emptyOut = File(root, "empty-pages")
        check(ZipPageExtractor.extract(noImages, emptyOut, false) { _, _ -> error("Should not validate non-images") }.isEmpty()); pass()

        val badImage = File(root, "empty-page.cbz")
        createZip(badImage, listOf("page1.jpg" to byteArrayOf()))
        val badOut = File(root, "bad-pages")
        expectFailure { ZipPageExtractor.extract(badImage, badOut, false) { _, _ -> error("Should reject empty page first") } }
        check(!badOut.exists() || badOut.listFiles().isNullOrEmpty()); pass()

        val validateOut = File(root, "validation-fail")
        expectFailure { ZipPageExtractor.extract(cbz, validateOut, false) { _, _ -> throw IllegalArgumentException("test validator") } }
        check(!validateOut.exists() || validateOut.listFiles().isNullOrEmpty()); pass()

        val tooManyEntries = File(root, "too-many-entries.cbz")
        createZip(tooManyEntries, (0..ArchiveImportPolicy.MAX_ARCHIVE_ENTRIES).map { index ->
            "meta/$index.txt" to byteArrayOf()
        })
        val entriesOut = File(root, "entries-out")
        expectFailure { ZipPageExtractor.extract(tooManyEntries, entriesOut, false) { _, _ -> error("No images expected") } }
        check(!entriesOut.exists() || entriesOut.listFiles().isNullOrEmpty()); pass()

        val tooManyPages = File(root, "too-many-pages.cbz")
        createZip(tooManyPages, (0..ArchiveImportPolicy.MAX_PAGES).map { index ->
            "page${index.toString().padStart(4, '0')}.jpg" to byteArrayOf(1)
        })
        val pagesOut = File(root, "page-limit-out")
        expectFailure { ZipPageExtractor.extract(tooManyPages, pagesOut, false) { _, _ -> error("Page cap must reject before extraction") } }
        check(!pagesOut.exists() || pagesOut.listFiles().isNullOrEmpty()); pass()

        println("ZipPageExtractorSmoke: $checks checks passed")
    } finally {
        root.deleteRecursively()
    }
}
