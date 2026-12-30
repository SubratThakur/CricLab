package org.netpractice.app

import kotlin.math.abs

fun main() {
    val width = 360
    val height = 640
    fun gray(n: Int) = (255 shl 24) or (n * 0x010101)
    fun frame(xs: List<Int>, background: Int = 55, paint: Int = 235,
              lengths: List<Int> = xs.map { 100 }, tilt: Int = 0): IntArray {
        val random = kotlin.random.Random(37)
        val pixels = IntArray(width * height) { gray(background + random.nextInt(-6,7)) }
        for ((i,x) in xs.withIndex()) for (y in 0 until lengths[i]) {
            if (y == 32) continue
            for (dx in 0..3) pixels[(y + 210) * width + x + dx + y * tilt / 100] = gray(paint)
        }
        return pixels
    }
    fun detect(image: IntArray) = WicketDetector.detect(image,width,height)
    val posts = listOf(120,134,148)
    for (image in listOf(frame(posts), frame(posts,220,20))) {
        val wicket = checkNotNull(detect(image))
        check(abs(wicket.left.x * width - 120) < 1 && abs(wicket.right.x * width - 152) < 1)
        check(abs(wicket.top.y * height - 210) < 1 && abs(wicket.left.y * height - 310) < 1)
    }
    check(detect(frame(posts, tilt = 5)) != null)
    check(detect(frame(emptyList())) == null)
    check(detect(frame(posts, paint = 68)) == null)
    check(detect(frame(posts.take(2))) == null)
    check(detect(frame(posts + 162)) == null)
    check(detect(frame((20..320 step 14).toList())) == null)
    check(detect(frame(posts + posts.map { it + 140 })) == null)
    check(detect(frame(listOf(120,127,148))) == null)
    check(detect(frame(posts, lengths = listOf(100,65,100))) == null)
    check(detect(frame(posts, tilt = 20)) == null)
    // Distant upright stumps with only two pixels of visible paint on a pale pitch.
    val small = IntArray(640 * 294) { gray(145) }
    for (x in listOf(201,205,209)) for (y in 88 until 118) {
        small[y * 640 + x] = gray(175)
        small[y * 640 + x + 1] = gray(172)
    }
    val distant = checkNotNull(WicketDetector.detect(small, 640, 294))
    check(abs(distant.left.x * 640 - 201) < 1 && abs(distant.top.y * 294 - 88) < 1)
    check(detect(IntArray(20)) == null)

    fun batter(center: Int, left: Int = center - 5, right: Int = center + 5, feet: Int = 310) =
        WicketBatter(center.toFloat() / width, (feet - 112).toFloat() / height,
            center.toFloat() / width, feet.toFloat() / height, left.toFloat() / width, right.toFloat() / width)
    fun detectPartial(image: IntArray, pose: WicketBatter) = WicketDetector.detectWithBatter(image, width, height, pose)
    for (missing in posts) {
        val visible = posts.filter { it != missing }
        for (image in listOf(frame(visible), frame(visible, 220, 20))) {
            check(detect(image) == null)
            val evidence = checkNotNull(WicketDetector.inspectWithBatter(image, width, height, batter(missing + 2)))
            check(evidence.partial && evidence.measured == (missing == posts[1]))
            val inferred = evidence.wicket
            check(abs(inferred.left.x * width - 120) < 1 && abs(inferred.right.x * width - 152) < 1)
            check(abs(inferred.top.x * width - 136) < 1 && abs(inferred.top.y * height - 210) < 1)
            check(abs(inferred.left.y * height - 310) < 1)
        }
    }
    val unevenBases = frame(listOf(120,148), lengths = listOf(100,104))
    val outsidePair = checkNotNull(WicketDetector.inspectWithBatter(unevenBases, width, height, batter(136)))
    check(outsidePair.measured && abs(outsidePair.wicket.left.y * height - 310) < 1 &&
        abs(outsidePair.wicket.right.y * height - 314) < 1)
    val adjacent = frame(posts.take(2))
    check(detectPartial(adjacent, batter(136)) == null)
    check(detectPartial(adjacent, batter(220)) == null)
    check(detectPartial(adjacent, batter(150, feet = 350)) == null)
    check(detectPartial(adjacent, batter(167, feet = 340)) != null)
    check(detectPartial(adjacent, batter(129, left = 105, right = 153)) == null)
    check(detectPartial(adjacent, batter(150).copy(hipY = Float.NaN)) == null)
    check(detectPartial(frame(posts), batter(150)) == null)
    check(detectPartial(frame(posts, lengths = listOf(100, 67, 100)), batter(136)) != null)
    check(detectPartial(frame(posts, lengths = listOf(100, 67, 100)), batter(150)) == null)
    val fragmented = frame(posts)
    val empty = frame(emptyList())
    for ((x, missingRows) in listOf(134 to 39, 148 to 63)) for (y in 210 until 210 + missingRows) {
        empty.copyInto(fragmented, y * width + x, y * width + x, y * width + x + 4)
    }
    check(detectPartial(fragmented, batter(159)) != null)
    check(detectPartial(frame(posts.take(2), lengths = listOf(100, 74)), batter(150)) == null)
    check(detectPartial(frame(listOf(92, 106, 120, 134)), batter(150)) == null)
    check(detectPartial(frame(listOf(120, 134, 162, 176)), batter(150)) == null)
    check(detectPartial(frame((20..320 step 14).toList()), batter(150)) == null)
    val stripedBackground = adjacent.copyOf()
    for (top in listOf(5, 60)) for (y in top until top + 44) for (x in 2 until width - 4 step 6) {
        for (dx in 0..3) stripedBackground[y * width + x + dx] = gray(235)
    }
    check(detectPartial(stripedBackground, batter(150)) == detectPartial(adjacent, batter(150)))
    check(detectPartial(frame(posts.take(2), tilt = 5), batter(153)) != null)
    check(WicketDetector.detect(frame(posts), width, height) { error("Complete wicket does not need pose") } != null)
    check(WicketDetector.detect(frame(emptyList()), width, height) { error("No posts can use pose") } == null)
    check(WicketDetector.detect(adjacent, width, height) { batter(150) } == detectPartial(adjacent, batter(150)))
    println("PASS: complete and batter-gated partial wicket suggestions, fence and ambiguity rejection")
}
