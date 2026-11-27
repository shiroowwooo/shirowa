package app.shirowa.data

fun main() {
    val parser = SourceEntry(
        id = "test-parser",
        name = "Test parser",
        url = "https://example.org/",
        category = SourceCategory.COMMUNITY,
        mode = SourceMode.NATIVE_PARSER,
        capabilities = setOf(
            SourceCapability.SEARCH,
            SourceCapability.CHAPTER_LIST,
            SourceCapability.CHAPTER_PAGES,
            SourceCapability.READING,
            SourceCapability.UNIFIED_CHAPTER_SEARCH
        ),
        safeContentAccess = true
    )
    check(SourceVerificationPolicy.canAttempt(parser))
    check(!parser.canReadChapters)
    check(!parser.canUseUnifiedChapterSearch)

    val partial = SourceVerificationSnapshot(
        passedStages = SourceVerificationStage.entries.toSet() - SourceVerificationStage.NATIVE_READER
    )
    check(!SourceVerificationPolicy.isVerified(partial))
    check(!SourceVerificationPolicy.canPromote(parser, partial))

    val complete = SourceVerificationSnapshot(
        passedStages = SourceVerificationStage.entries.toSet(),
        lastCheckedAt = 1L,
        note = "End-to-end checks passed"
    )
    check(SourceVerificationPolicy.isVerified(complete))
    check(SourceVerificationPolicy.canPromote(parser, complete))
    val unfilteredParser = parser.copy(safeContentAccess = false)
    check(!SourceVerificationPolicy.canAttempt(unfilteredParser))
    check(!SourceVerificationPolicy.canPromote(unfilteredParser, complete))

    val catalogOnly = SourceEntry(
        id = "catalog-only",
        name = "Catalog only",
        url = "https://example.org/catalog",
        category = SourceCategory.COMMUNITY,
        mode = SourceMode.UNAVAILABLE,
        capabilities = setOf(SourceCapability.CATALOG, SourceCapability.MANGA_DETAILS)
    )
    check(!SourceVerificationPolicy.canAttempt(catalogOnly))
    println("Source verification policy smoke checks passed.")
}
