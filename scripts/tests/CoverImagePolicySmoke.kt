package app.shirowa.data

fun main() {
    val source = SourceEntry(
        "test", "Test Source", "https://example.org/manga/",
        SourceCategory.COMMUNITY, SourceMode.NATIVE_PARSER
    )

    val mangadex = CoverImagePolicy.mangaCandidates(
        "https://uploads.mangadex.org/covers/title-id/cover.256.jpg",
        "https://mangadex.org/title/title-id"
    )
    check(mangadex.first() == "https://uploads.mangadex.org/covers/title-id/cover.512.jpg")
    check(mangadex.last() == "https://uploads.mangadex.org/covers/title-id/cover.256.jpg")
    check(mangadex.distinct().size == mangadex.size)

    val icons = CoverImagePolicy.sourceIconCandidates(source)
    check(icons.first() == "https://example.org/favicon.ico")
    check(icons.none { it.contains("//favicon") })
    check(CoverImagePolicy.sourceIconCandidates(source.copy(url = "not a url")).isEmpty())

    check(CoverImagePolicy.initial("  manhwa ") == "M")
    check(CoverImagePolicy.initial("") == "?")
    println("Cover image policy smoke checks passed.")
}
