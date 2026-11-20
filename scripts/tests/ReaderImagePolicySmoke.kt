package app.shirowa.reader

fun main() {
    check(!ReaderImagePolicy.MEMORY_CACHE_ENABLED)
    check(!ReaderImagePolicy.DISK_CACHE_ENABLED)

    val firstAttempt = ReaderImagePolicy.requestKey("/data/user/0/app.shirowa/files/library/a/001.jpg", 0)
    val retry = ReaderImagePolicy.requestKey("/data/user/0/app.shirowa/files/library/a/001.jpg", 1)
    val otherPage = ReaderImagePolicy.requestKey("/data/user/0/app.shirowa/files/library/a/002.jpg", 0)
    check(firstAttempt != retry)
    check(firstAttempt != otherPage)

    check(runCatching { ReaderImagePolicy.requestKey("", 0) }.isFailure)
    check(runCatching { ReaderImagePolicy.requestKey("/page.jpg", -1) }.isFailure)

    println("ReaderImagePolicySmoke: 6 checks passed")
}
