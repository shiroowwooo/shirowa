package app.shirowa.reader

fun main() {
    fun header(flags: Int): ByteArray = ByteArray(21).apply {
        "RIFF".toByteArray().copyInto(this, 0)
        "WEBP".toByteArray().copyInto(this, 8)
        "VP8X".toByteArray().copyInto(this, 12)
        this[16] = 10
        this[20] = flags.toByte()
    }

    check(WebpAnimationPolicy.isAnimatedHeader(header(0x02)))
    check(!WebpAnimationPolicy.isAnimatedHeader(header(0x00)))
    check(!WebpAnimationPolicy.isAnimatedHeader(header(0x01)))
    check(!WebpAnimationPolicy.isAnimatedHeader(ByteArray(20)))
    check(!WebpAnimationPolicy.isAnimatedHeader(header(0x00).also { it[0] = 'X'.code.toByte() }))
    check(!WebpAnimationPolicy.isAnimatedHeader(header(0x02).also { it[12] = 'X'.code.toByte() }))

    println("WebpAnimationPolicySmoke: 6 checks passed")
}
