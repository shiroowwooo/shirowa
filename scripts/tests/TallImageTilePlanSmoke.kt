package app.shirowa.reader

fun main() {
    val regions = TallImageTilePlan.regions(4000, 3500)
    check(regions.size == 3)
    check(regions[0] == TallImageTileRegion(0, 1536))
    check(regions[1] == TallImageTileRegion(1536, 3072))
    check(regions[2] == TallImageTileRegion(3072, 3500))
    check(regions.sumOf { it.height } == 3500)
    check(regions.zipWithNext().all { (a, b) -> a.bottom == b.top })

    check(TallImageTilePlan.regions(100, 100, tileHeightPx = 100).size == 1)
    check(TallImageTilePlan.sampleSize(4000, 1080) == 2)
    check(TallImageTilePlan.sampleSize(2160, 1080) == 2)
    check(TallImageTilePlan.sampleSize(2159, 1080) == 1)
    check(TallImageTilePlan.sampleSize(800, 1080) == 1)
    check(TallImageTilePlan.sampleSize(16_000, 8_000) == 4)
    val cappedSample = TallImageTilePlan.sampleSize(16_000, 8_000)
    val decodedWidth = (16_000L + cappedSample - 1L) / cappedSample
    val decodedHeight = (1536L + cappedSample - 1L) / cappedSample
    check(decodedWidth * decodedHeight <= TallImageTilePlan.MAX_DECODE_PIXELS)
    check(TallImageTilePlan.displayHeightDp(768, 3000, 360f) == 92.16f)

    check(runCatching { TallImageTilePlan.regions(0, 100) }.isFailure)
    check(runCatching { TallImageTilePlan.regions(100, 0) }.isFailure)
    check(runCatching { TallImageTilePlan.regions(100, 100, 0) }.isFailure)
    check(runCatching { TallImageTilePlan.regions(10_000, 10_000) }.isFailure)
    check(runCatching { TallImageTilePlan.regions(1, 1536 * 257) }.isFailure)
    check(runCatching { TallImageTilePlan.sampleSize(0, 100) }.isFailure)
    check(runCatching { TallImageTilePlan.sampleSize(100, 0) }.isFailure)
    check(runCatching { TallImageTilePlan.displayHeightDp(100, 100, 0f) }.isFailure)

    println("TallImageTilePlanSmoke: 19 checks passed")
}
