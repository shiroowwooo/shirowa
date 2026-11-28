package app.shirowa.data

fun main() {
    val nativeCaps = setOf(
        SourceCapability.SEARCH, SourceCapability.CATALOG,
        SourceCapability.CHAPTER_LIST, SourceCapability.CHAPTER_PAGES
    )
    val native = SourceEntry(
        "test", "Test", "https://mangadex.org/", SourceCategory.COMMUNITY,
        SourceMode.NATIVE_API, capabilities = nativeCaps, safeContentAccess = true
    )
    val unverifiedParser = native.copy(
        id = "html", mode = SourceMode.NATIVE_PARSER,
        status = SourceImplementationStatus.PARSER_UNVERIFIED,
        safeContentAccess = false
    )
    val catalogOnly = native.copy(
        capabilities = setOf(SourceCapability.CATALOG, SourceCapability.MANGA_DETAILS)
    )
    val unavailable = native.copy(mode = SourceMode.UNAVAILABLE)

    check(
        SourceReaderPolicy.mode(
            native, true, "https://mangadex.org/chapter/abc", "https://mangadex.org/"
        ) == SourceReaderPolicy.Mode.NATIVE
    )
    // An unverified adapter can still be tried on demand. It is not promoted to
    // readingVerified because safeContentAccess is false.
    check(
        SourceReaderPolicy.mode(
            unverifiedParser, true, "https://mangadex.org/chapter/abc", "https://mangadex.org/"
        ) == SourceReaderPolicy.Mode.NATIVE
    )
    check(
        SourceReaderPolicy.mode(
            catalogOnly, true, "https://mangadex.org/chapter/abc", "https://mangadex.org/"
        ) == SourceReaderPolicy.Mode.NONE
    )
    check(
        SourceReaderPolicy.mode(
            unavailable, true, "https://mangadex.org/chapter/abc", "https://mangadex.org/"
        ) == SourceReaderPolicy.Mode.NONE
    )
    check(
        SourceReaderPolicy.mode(
            native, false, "https://mangadex.org/chapter/abc", "https://mangadex.org/"
        ) == SourceReaderPolicy.Mode.NONE
    )
    check(
        SourceReaderPolicy.mode(
            native, true, "https://evil.example/chapter", "https://mangadex.org/"
        ) == SourceReaderPolicy.Mode.NONE
    )
    check(
        SourceReaderPolicy.mode(
            native, true, "javascript:alert(1)", "https://mangadex.org/"
        ) == SourceReaderPolicy.Mode.NONE
    )

    val resolved = SourceReaderPolicy.inAppUrl(
        "../chapter-12/", "https://example.org/manga/title/"
    )
    check(resolved != null && resolved.startsWith("https://example.org/"))
    check(SourceReaderPolicy.inAppUrl("http://example.org/chapter", "https://example.org/") == null)
    check(SourceReaderPolicy.inAppUrl("https://user@example.org/chapter", "https://example.org/") == null)
    check(SourceReaderPolicy.inAppUrl("//example.org/chapter/2", "https://example.org/") != null)
    check(SourceReaderPolicy.inAppUrl("https://cdn.example.org/1.webp", "https://example.org/") != null)
    check(SourceReaderPolicy.inAppUrl("https://example.org.evil.test/chapter", "https://example.org/") == null)
    check(SourceReaderPolicy.isBlockedUrl("intent://scan/#Intent;scheme=http;end"))
    check(!SourceReaderPolicy.isBlockedUrl("https://example.org/chapter/1"))
    println("Source reader policy smoke checks passed.")
}
