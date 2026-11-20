package app.shirowa.importer

fun main() {
    check(ImageDecodePolicy.sampleSize(800, 1200) == 1)
    check(ImageDecodePolicy.sampleSize(4000, 4000) == 2)
    check(ImageDecodePolicy.sampleSize(7000, 7000) == 4)
    check(ImageDecodePolicy.sampleSize(1, 50_000_000) == 16)
    check(ImageDecodePolicy.sampleSize(50_000_000, 1) == 16)
    val dimensions = listOf(1 to 50_000_000, 50_000_000 to 1, 7000 to 7000, 4000 to 4000)
    dimensions.forEach { (width, height) ->
        val sample = ImageDecodePolicy.sampleSize(width, height)
        val decodedPixels = ((width.toLong() + sample - 1) / sample) *
            ((height.toLong() + sample - 1) / sample)
        check(decodedPixels <= ImageDecodePolicy.MAX_DECODE_PIXELS)
    }
    check(runCatching { ImageDecodePolicy.sampleSize(0, 100) }.isFailure)
    check(runCatching { ImageDecodePolicy.sampleSize(10_000, 10_000) }.isFailure)
    println("ImageDecodePolicySmoke: 11 checks passed")
}
