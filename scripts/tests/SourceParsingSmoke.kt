package app.shirowa.data

fun main() {
    check(SourceParsing.normalizeHttpsUrl("../chapter-12/", "https://example.org/manga/title/") == "https://example.org/manga/chapter-12/")
    check(SourceParsing.normalizeHttpsUrl("http://example.org/chapter", "https://example.org/") == null)
    check(SourceParsing.normalizeHttpsUrl("javascript:alert(1)", "https://example.org/") == null)
    check(SourceParsing.chapterNumber("Chapter 12.5: The Return") == 12.5f)
    check(SourceParsing.chapterNumber("Episode 7") == 7f)
    check(SourceParsing.chapterNumber("Special Extra") == null)
    check(SourceParsing.bestSrcsetCandidate("small.jpg 320w, large.jpg 1200w") == "large.jpg")
    check(SourceParsing.bestSrcsetCandidate("1200w.jpg 1200w, 320w.jpg 320w") == "1200w.jpg")
    check(SourceParsing.looksLikeChapterLabel("Ch. 42"))
    check(!SourceParsing.looksLikeChapterLabel("Read latest updates"))
    println("Source parsing smoke checks passed.")
}
