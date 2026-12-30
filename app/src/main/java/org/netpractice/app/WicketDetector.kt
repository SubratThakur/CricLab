package org.netpractice.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A suggestion for manual confirmation, in upright image coordinates. */
internal object WicketDetector {
    private const val EDGE = 11
    private const val CONTRAST = 20

    internal data class Detection(val wicket: Wicket, val partial: Boolean, val measured: Boolean)

    // Horizontal intervals use exclusive right edges. Follow narrow ridges through
    // consecutive rows, allowing a few lost rows for paint, blur and compression.
    private class Post(val start: Int, val light: Boolean, left: Int, right: Int) {
        var end = start
        var x = 0f
        var firstX = 0f
        var count = 0
        var widths = 0
        var strengths = 0
        val height get() = end - start
        val thickness get() = widths.toFloat() / count
        val drift get() = x - firstX

        init { x = (left + right) * .5f; firstX = x }

        fun add(y: Int, center: Float, width: Int, contrast: Int) {
            x = center
            end = y + 1
            count++
            widths += width
            strengths += min(contrast, 100)
        }
    }

    fun detect(pixels: IntArray, width: Int, height: Int): Wicket? = detect(pixels, width, height, null)

    fun detect(pixels: IntArray, width: Int, height: Int, fallback: (() -> WicketBatter?)?): Wicket? =
        inspect(pixels, width, height, fallback)?.wicket

    fun inspect(pixels: IntArray, width: Int, height: Int, fallback: (() -> WicketBatter?)?): Detection? {
        val posts = findPosts(pixels, width, height) ?: return null
        detectTriple(posts, width, height)?.let { return Detection(it, partial = false, measured = true) }
        val batter = fallback?.invoke() ?: return null
        return detectPair(posts, width, height, batter)
    }

    fun detectWithBatter(pixels: IntArray, width: Int, height: Int, batter: WicketBatter): Wicket? =
        inspectWithBatter(pixels, width, height, batter)?.wicket

    fun inspectWithBatter(pixels: IntArray, width: Int, height: Int, batter: WicketBatter): Detection? {
        val posts = findPosts(pixels, width, height) ?: return null
        return detectPair(posts, width, height, batter)
    }

    private fun findPosts(pixels: IntArray, width: Int, height: Int): List<Post>? {
        if (width !in 10..640 || height !in 24..640 || pixels.size != width * height) return null
        val gray = IntArray(pixels.size) { i ->
            val c = pixels[i]
            (77 * (c shr 16 and 255) + 150 * (c shr 8 and 255) + 29 * (c and 255)) shr 8
        }
        val active = ArrayList<Post>()
        val posts = ArrayList<Post>()
        fun retire(y: Int) {
            for (i in active.lastIndex downTo 0) {
                val p = active[i]
                if (y - p.end <= 2) continue
                active.removeAt(i)
                if (p.height >= max(20, height / 28) && p.count >= .72f * p.height &&
                    p.height >= 9 * p.thickness && abs(p.drift) <= .095f * p.height + 1) posts.add(p)
            }
        }
        for (y in 0 until height) {
            retire(y)
            val offset = y * width
            var edge = 0
            var strength = 0
            var x = 1
            while (x < width) {
                val change = gray[offset + x] - gray[offset + x - 1]
                if (abs(change) < EDGE) { x++; continue }
                // Group gradients of the same sign so a blurred edge counts once.
                val begin = x++
                while (x < width && (gray[offset+x] - gray[offset+x-1]) * change > 4 * abs(change) && x - begin < 4) x++
                val next = (begin + x - 1) / 2
                val delta = gray[offset+x-1] - gray[offset+begin-1]
                val size = next - edge
                val contrast = min(abs(delta), abs(strength))
                if (size in 1..height / 9 && strength * delta < 0 && contrast >= CONTRAST) {
                    val center = (next + edge) * .5f
                    val light = strength > 0
                    var best: Post? = null
                    var distance = Float.MAX_VALUE
                    for (p in active) {
                        if (p.end > y || p.light != light) continue
                        val gap = abs(center - p.x)
                        if (gap < distance && gap <= max(1f, size * .4f) &&
                            abs(p.thickness - size) <= max(1.2f, p.thickness * .55f)) {
                            best = p
                            distance = gap
                        }
                    }
                    val track = best ?: Post(y, light, edge, next).also { active.add(it) }
                    track.add(y, center, size, contrast)
                }
                edge = next
                strength = delta
            }
        }
        retire(height + 3)
        if (posts.size < 2) return null
        posts.sortBy { it.x }
        return posts
    }

    private fun detectTriple(posts: List<Post>, width: Int, height: Int): Wicket? {
        // Heavily striped scenes are ambiguous and expensive to enumerate without a batter.
        if (posts.size !in 3..96) return null
        var best: Wicket? = null
        var bestScore = 0f
        var second = 0f
        for (i in 0 until posts.size - 2) {
            val a = posts[i]
            for (j in i + 1 until posts.lastIndex) {
                val b = posts[j]
                val gap = b.x - a.x
                if (gap > a.height * .26f) break
                if (gap < 3 || gap < a.height * .085f || !similar(a,b)) continue
                for (k in j + 1 until posts.size) {
                    val c = posts[k]
                    val other = c.x - b.x
                    if (other > gap * 1.22f + .5f) break
                    if (other < gap * .82f - .5f || !similar(a,c) || !similar(b,c)) continue
                    val left = a.x - a.thickness / 2
                    val right = c.x + c.thickness / 2
                    val span = right - left
                    val h = (a.height + b.height + c.height) / 3f
                    if (h / span !in 2.25f..4.45f || span < width * .009f) continue
                    val trio = listOf(a,b,c)
                    if (trio.any { it.thickness !in (.05f * span)..(.235f * span + .65f) }) continue
                    // Reject extra uprights in the gaps or continuing either side
                    // of a triplet, even if the extra post is partly occluded.
                    if (posts.any { p -> p !in trio && p.light == a.light &&
                            p.x in (a.x - 1.45f * gap)..(c.x + 1.45f * other) &&
                            min(p.end,b.end) - max(p.start,b.start) > .55f * h }) continue
                    val top = trio.minOf { it.start }
                    val bottom = trio.maxOf { it.end }
                    if (top == 0 || bottom == height || bottom - top <= height * .02f) continue
                    if (left < 0 || right > width || b.firstX !in left..right) continue
                    val score = trio.sumOf { it.strengths } / (3f * h) *
                        (1f - abs(gap - other) / span) / (1f + abs(h / span - 3.2f) * .2f)
                    if (score > bestScore) {
                        second = bestScore
                        bestScore = score
                        best = Wicket(Pin(left / width, bottom.toFloat() / height),
                            Pin(right / width, bottom.toFloat() / height),
                            Pin(b.firstX / width, top.toFloat() / height))
                    } else second = max(second, score)
                }
            }
        }
        return best?.takeIf { second < bestScore * .85f }
    }

    private fun detectPair(allPosts: List<Post>, width: Int, height: Int, batter: WicketBatter): Detection? {
        if (listOf(batter.hipX, batter.hipY, batter.ankleX, batter.ankleY, batter.leftX, batter.rightX)
                .any { it !in 0f..1f } || batter.leftX > batter.rightX) return null
        val leg = (batter.ankleY - batter.hipY) * height
        if (leg < max(14f, height * .025f)) return null
        val footY = batter.ankleY * height
        val legLeft = batter.leftX * width
        val legRight = batter.rightX * width
        val margin = max(2f, leg * .065f)
        val posts = allPosts.filter { it.x in (legLeft - 1.2f * leg)..(legRight + 1.2f * leg) &&
            it.end >= footY - 1.6f * leg && it.start <= footY + .35f * leg }
        if (posts.size !in 2..96) return null
        var best: Detection? = null
        var bestScore = 0f
        var second = 0f
        for (i in 0 until posts.lastIndex) {
            val a = posts[i]
            for (j in i + 1 until posts.size) {
                val b = posts[j]
                val gap = b.x - a.x
                if (gap > a.height * .75f) break
                if (gap < 3 || !similar(a, b, checkTop = false)) continue
                val sameHeight = similar(a, b)
                val h = if (sameHeight) (a.height + b.height) * .5f else max(a.height, b.height).toFloat()
                if (min(a.height, b.height) < .60f * h) continue
                val top = min(a.start, b.start)
                val bottom = max(a.end, b.end)
                if (top == 0 || bottom == height || bottom - top <= height * .02f) continue
                val footDistance = abs(footY - bottom)
                if (h / leg !in .40f..1.25f || footDistance > max(3f, leg * .35f)) continue
                val thickness = (a.thickness + b.thickness) * .5f
                // The visible posts are outer stumps or one of the two adjacent pairs.
                for (missing in floatArrayOf(a.x - gap, (a.x + b.x) * .5f, b.x + gap)) {
                    // An occluded middle stump leaves the actual outside edges and bases visible.
                    val measured = missing in a.x..b.x && sameHeight
                    val left = if (measured) a.x - a.thickness * .5f else min(a.x, missing) - thickness * .5f
                    val right = if (measured) b.x + b.thickness * .5f else max(b.x, missing) + thickness * .5f
                    val span = right - left
                    val step = (span - thickness) * .5f
                    if (step < 3 || h / span !in 2.25f..4.45f || span < width * .009f || left < 0 || right > width) continue
                    if (min(a.thickness, b.thickness) < .05f * span ||
                        max(a.thickness, b.thickness) > .235f * span + .65f) continue
                    val drift = (a.drift + b.drift) * .5f
                    val missingMidpoint = missing - drift * .5f
                    // Allow a little more separation if both visible posts are on the same side
                    // of the batter and the extrapolated stump is the nearest one to the legs.
                    val oneSided = (b.x < legLeft && missingMidpoint > b.x) || (a.x > legRight && missingMidpoint < a.x)
                    val allowed = if (oneSided) max(margin, leg * .22f) else margin
                    if (missingMidpoint !in (legLeft - allowed)..(legRight + allowed)) continue
                    // If only one top is intact, use it only with a visible fragment at the missing slot.
                    if (!sameHeight && posts.none { p -> p !== a && p !== b && p.light == a.light &&
                            p.height >= .27f * h && p.thickness in (.65f * thickness)..(1.55f * thickness) &&
                            (abs(p.end - bottom) <= .10f * h || abs(p.start - top) <= .10f * h) &&
                            occludedFragment(p, missing, drift, step, top, bottom, h) }) continue
                    // Reject nearby uprights except for a short fragment in the occluded slot.
                    if (posts.any { p -> p !== a && p !== b && p.light == a.light &&
                            p.x in (left - 1.4f * step)..(right + 1.4f * step) &&
                            min(p.end, bottom) - max(p.start, top) > .55f * h &&
                            !occludedFragment(p, missing, drift, step, top, bottom, h) }) continue
                    val legFraction = ((top + bottom) * .5f - batter.hipY * height) / leg
                    val poseCenter = (batter.hipX + (batter.ankleX - batter.hipX) * legFraction.coerceIn(0f, 1f)) * width
                    val distance = abs(missingMidpoint - poseCenter)
                    val score = (a.strengths + b.strengths) / (2f * h) /
                        (1f + distance / h * 3f + footDistance / leg + abs(h / span - 3.2f) * .2f)
                    val leftBase = if (measured) a.end else bottom
                    val rightBase = if (measured) b.end else bottom
                    val topCenter = if (measured) (a.start + b.start) * .5f else top.toFloat()
                    val leftPin = Pin(left / width, leftBase.toFloat() / height)
                    val rightPin = Pin(right / width, rightBase.toFloat() / height)
                    val topPin = Pin((leftPin.x + rightPin.x) * .5f - drift / width, topCenter / height)
                    val pinWidth = rightPin.x - leftPin.x
                    if (topPin.x !in 0f..1f || abs(drift / width) >= pinWidth ||
                        pinWidth < .009f || abs(leftPin.y - rightPin.y) > pinWidth * .65f ||
                        topPin.y >= min(leftPin.y, rightPin.y) - .02f) continue
                    if (score > bestScore) {
                        second = bestScore
                        bestScore = score
                        best = Detection(Wicket(leftPin, rightPin, topPin), partial = true, measured = measured)
                    } else second = max(second, score)
                }
            }
        }
        return best?.takeIf { second < bestScore * .85f }
    }

    private fun occludedFragment(post: Post, missing: Float, drift: Float, step: Float, top: Int, bottom: Int, h: Float): Boolean {
        if (post.height > .78f * h || post.start < top - .08f * h || post.end > bottom + .08f * h) return false
        val expected = missing - drift * (bottom - post.end) / h
        return abs(post.x - expected) <= max(1f, step * .2f)
    }

    private fun similar(a: Post, b: Post, checkTop: Boolean = true): Boolean {
        val tolerance = max(3f, min(a.height,b.height) * .12f)
        return a.light == b.light && (!checkTop || abs(a.start - b.start) <= tolerance) &&
            abs(a.end - b.end) <= tolerance && abs(a.drift - b.drift) <= max(1.5f, tolerance * .45f) &&
            max(a.thickness,b.thickness) <= min(a.thickness,b.thickness) * 1.6f + .5f
    }
}
