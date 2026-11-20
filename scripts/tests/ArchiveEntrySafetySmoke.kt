package app.shirowa.importer

fun main() {
    check(ArchiveEntrySafety.isSafe("Chapter 01/page_001.jpg"))
    check(ArchiveEntrySafety.isSafe("chapter\\page_002.webp"))
    check(!ArchiveEntrySafety.isSafe("../outside.jpg"))
    check(!ArchiveEntrySafety.isSafe("folder/../outside.jpg"))
    check(!ArchiveEntrySafety.isSafe("/absolute/page.jpg"))
    check(!ArchiveEntrySafety.isSafe("C:\\absolute\\page.jpg"))
    check(!ArchiveEntrySafety.isSafe("__MACOSX/._page.jpg"))
    check(!ArchiveEntrySafety.isSafe("bad\u0000name.jpg"))
    check(ArchiveEntrySafety.compareNatural("page2.jpg", "page10.jpg") < 0)
    check(ArchiveEntrySafety.compareNatural("Chapter 9", "Chapter 10") < 0)
    check(ArchiveEntrySafety.compareNatural("page01.jpg", "page2.jpg") < 0)
    println("ArchiveEntrySafetySmoke: 11 checks passed")
}
