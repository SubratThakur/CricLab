package org.netpractice.app

import kotlin.math.abs
import kotlin.math.roundToInt

/** Coordinates in the same upright tile as the stump detector. A side-on batter may hide one leg. */
internal data class WicketBatter(
    val hipX: Float, val hipY: Float, val ankleX: Float, val ankleY: Float,
    val leftX: Float, val rightX: Float, val shoulderY: Float = hipY - (ankleY - hipY) * .65f
) {
    /** Reject a fence or the other end when a sufficiently complete batter is visible. */
    fun near(wicket: Wicket, aspect: Float): Boolean {
        val leg = ankleY - hipY
        val base = (wicket.left.y + wicket.right.y) * .5f
        val center = (wicket.left.x + wicket.right.x) * .5f
        return (base - wicket.top.y) / leg in .36f..1.65f &&
            abs(base - ankleY) <= .38f * leg &&
            abs(center - ankleX) * aspect <= 1.15f * leg
    }

    fun agrees(other: WicketBatter, aspect: Float): Boolean {
        val leg = ankleY - hipY
        return (other.ankleY - other.hipY) / leg in .72f..1.38f &&
            abs(hipX - other.hipX) * aspect <= .35f * leg &&
            abs(ankleX - other.ankleX) * aspect <= .35f * leg &&
            abs(ankleY - other.ankleY) <= .22f * leg
    }
}

/** Both the guide and the pose are in full-frame coordinates, even on the higher-resolution pass. */
internal data class WicketObservation(
    val wicket: Wicket, val batter: WicketBatter?, val aspect: Float, val partial: Boolean,
    val measured: Boolean = !partial
) {
    fun agrees(other: WicketObservation): Boolean {
        if (aspect != other.aspect) return false
        val first = batter
        val second = other.batter
        if (first == null || second == null) return WicketFraming.agrees(wicket, other.wicket)
        if (!first.agrees(second, aspect)) return false
        if (WicketFraming.agrees(wicket, other.wicket)) return true
        // A small handheld translation is safe if the batter and posts moved together.
        val dx = (second.hipX - first.hipX + second.ankleX - first.ankleX) / 2
        val dy = (second.hipY - first.hipY + second.ankleY - first.ankleY) / 2
        return abs(dx) <= (wicket.right.x - wicket.left.x) * .45f &&
            abs(dy) <= (wicket.left.y - wicket.top.y) * .22f &&
            WicketFraming.agrees(wicket, other.wicket, dx, dy)
    }
}

internal data class WicketSight(val wicket: WicketObservation?, val batter: WicketBatter?, val aspect: Float) {
    val measuredWicket get() = wicket?.takeIf { it.measured }?.wicket

    fun stableWith(other: WicketSight): WicketSight? {
        if (abs(aspect - other.aspect) > .015f) return null
        val stableWicket = other.wicket?.takeIf { wicket?.agrees(it) == true }
        val stableBatter = other.batter?.takeIf { batter?.agrees(it, aspect) == true }
        if (stableWicket == null && stableBatter == null) return null
        return WicketSight(stableWicket, stableBatter, other.aspect)
    }
}

/** Search the full recording and two overlapping crease areas without changing the recording crop. */
internal enum class WicketWindow(private val centerY: Float?) {
    FULL(null), CENTER(.50f), LOWER(.67f);

    data class Tile(val x: Float, val y: Float, val width: Float, val height: Float)

    fun frame(aspect: Float): Tile {
        val center = centerY ?: return Tile(0f, 0f, 1f, 1f)
        // The tile is square in pixels. On a portrait recording it preserves the full width.
        val width = minOf(1f, 1f / aspect)
        val height = minOf(1f, aspect)
        return Tile((1f - width) / 2f, (center - height / 2f).coerceIn(0f, 1f - height), width, height)
    }
}

/** Prefer the batter. Check each scale before using posts alone or widening a lost crop. */
internal class FramingSearch(private val canWiden: Boolean) {
    enum class Decision { WAIT, NEXT, FIT, WIDEN }
    private var passes = 0
    private var sawPosts = false
    val window get() = WicketWindow.entries[passes % WicketWindow.entries.size]
    // Check all scales in one burst, even if the batter walks in after setup.
    // Rest between complete sweeps instead of sleeping between every region.
    val delayMs get() = when {
        passes % WicketWindow.entries.size != 0 -> 35L
        passes < 2 * WicketWindow.entries.size -> 35L
        else -> 400L
    }

    fun observe(sight: WicketSight?, freshFrames: Int): Decision {
        if (freshFrames < 2) return Decision.WAIT
        if (sight?.batter != null) return Decision.FIT
        val scales = WicketWindow.entries.size
        if (sight?.measuredWicket != null) {
            sawPosts = true
            if (passes >= scales - 1) return Decision.FIT
        }
        passes++
        if (passes == scales && canWiden && !sawPosts) return Decision.WIDEN
        return Decision.NEXT
    }
}

/** A view of the upright, uncropped recording. The same fraction applies to both axes. */
internal data class FramingCrop(val x: Float, val y: Float, val span: Float) {
    val zoom get() = 1f / span
    val centerX get() = x + span / 2f
    val centerY get() = y + span / 2f

    fun near(other: FramingCrop, tolerance: Float) =
        abs(span - other.span) <= span * tolerance &&
            abs(centerX - other.centerX) <= span * tolerance &&
            abs(centerY - other.centerY) <= span * tolerance

    fun contains(other: FramingCrop, tolerance: Float): Boolean {
        val margin = other.span * tolerance
        return x <= other.x + margin && y <= other.y + margin &&
            x + span >= other.x + other.span - margin && y + span >= other.y + other.span - margin
    }

    fun map(wicket: Wicket, to: FramingCrop): Wicket? {
        fun pin(point: Pin) = Pin((x + point.x * span - to.x) / to.span, (y + point.y * span - to.y) / to.span)
        return runCatching { Wicket(pin(wicket.left), pin(wicket.right), pin(wicket.top)) }.getOrNull()
    }

    companion object {
        val FULL = FramingCrop(0f, 0f, 1f)
        fun centered(zoom: Float): FramingCrop {
            val span = 1f / zoom
            return FramingCrop((1f - span) / 2f, (1f - span) / 2f, span)
        }
    }
}

/** High-speed capture can deliver a burst of results while the lens is still settling. */
internal class FramingConfirmation {
    private var reference: FramingCrop? = null
    private var firstUs = Long.MIN_VALUE
    private var lastUs = Long.MIN_VALUE
    private var latest: FramingCrop? = null

    fun observe(crop: FramingCrop, timestampUs: Long) {
        if (timestampUs <= lastUs) return
        if (reference?.near(crop, .02f) != true) {
            reference = crop
            firstUs = timestampUs
        }
        latest = crop
        lastUs = timestampUs
    }

    fun settled(): FramingCrop? = latest?.takeIf { lastUs - firstUs >= 90_000L }
}

internal data class SensorRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f
}

/** Convert between the upright preview and Camera2's active array, which is in sensor orientation. */
internal class SensorFraming(
    private val active: SensorRect,
    private val streamAspect: Float,
    private val rotation: Int,
) {
    private fun outputSize(region: SensorRect): Pair<Float, Float> = Pair(
        minOf(region.width.toFloat(), region.height * streamAspect),
        minOf(region.height.toFloat(), region.width / streamAspect)
    )

    private val output = outputSize(active)

    fun request(crop: FramingCrop, limit: Float): SensorRect {
        if (crop == FramingCrop.FULL) return active
        val (x, y) = when (rotation) {
            90 -> crop.centerY to 1f - crop.centerX
            180 -> 1f - crop.centerX to 1f - crop.centerY
            270 -> 1f - crop.centerY to crop.centerX
            else -> crop.centerX to crop.centerY
        }
        // Camera2 enforces a minimum crop width and height using the active array dimensions.
        val w = maxOf(output.first * crop.span, active.width / limit).roundToInt()
        val h = maxOf(output.second * crop.span, active.height / limit).roundToInt()
        val left = (active.centerX + (x - .5f) * output.first - w / 2f).roundToInt()
            .coerceIn(active.left, active.right - w)
        val top = (active.centerY + (y - .5f) * output.second - h / 2f).roundToInt()
            .coerceIn(active.top, active.bottom - h)
        return SensorRect(left, top, left + w, top + h)
    }

    fun upright(actual: SensorRect): FramingCrop {
        val x = .5f + (actual.centerX - active.centerX) / output.first
        val y = .5f + (actual.centerY - active.centerY) / output.second
        val (u, v) = when (rotation) {
            90 -> 1f - y to x
            180 -> 1f - x to 1f - y
            270 -> y to 1f - x
            else -> x to y
        }
        val span = (outputSize(actual).first / output.first).coerceIn(.01f, 1f)
        return FramingCrop((u - span / 2f).coerceIn(0f, 1f - span),
            (v - span / 2f).coerceIn(0f, 1f - span), span)
    }
}

/** All positions refer to the upright, visible camera frame, excluding preview bars. */
internal object WicketFraming {
    fun observe(pixels: IntArray, width: Int, height: Int, x: Int, y: Int, fullWidth: Int, fullHeight: Int,
                infer: () -> List<Joint>?): WicketObservation? =
        sight(pixels, width, height, x, y, fullWidth, fullHeight, infer)?.wicket

    fun sight(pixels: IntArray, width: Int, height: Int, x: Int, y: Int, fullWidth: Int, fullHeight: Int,
              infer: () -> List<Joint>?): WicketSight? {
        if (width !in 10..640 || height !in 24..640 || pixels.size != width * height ||
            fullWidth < x + width || fullHeight < y + height || x < 0 || y < 0) return null
        val aspect = width.toFloat() / height
        val pose = infer()?.let { batter(it, width, height) }
        var local = WicketDetector.inspect(pixels, width, height) { pose }
        if (pose != null && local != null && !pose.near(local.wicket, aspect)) {
            local = if (local.partial) null else WicketDetector.inspectWithBatter(pixels, width, height, pose)
        }
        if (pose != null && local == null) {
            // Horizontal net strands break otherwise continuous posts. Preserve spacing across columns.
            val radius = ((pose.ankleY - pose.hipY) * height * .12f).toInt().coerceIn(2,9)
            val filtered = smoothColumns(pixels, width, height, radius)
            local = WicketDetector.inspectWithBatter(filtered, width, height, pose)?.copy(measured = false)
        }
        val fullPose = pose?.let {
            fun px(v: Float) = (x + width * v) / fullWidth
            fun py(v: Float) = (y + height * v) / fullHeight
            WicketBatter(px(it.hipX), py(it.hipY), px(it.ankleX), py(it.ankleY), px(it.leftX), px(it.rightX), py(it.shoulderY))
        }
        val fullAspect = fullWidth.toFloat() / fullHeight
        val guide = local?.takeIf { pose?.near(it.wicket, aspect) != false }?.let { detected ->
            inFrame(detected.wicket, x, y, width, height, fullWidth, fullHeight)?.let {
                WicketObservation(it, fullPose, fullAspect, detected.partial, detected.measured)
            }
        }
        if (guide == null && fullPose == null) return null
        return WicketSight(guide, fullPose, fullAspect)
    }

    private fun smoothColumns(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val result = IntArray(pixels.size)
        val sums = IntArray(width)
        val divisor = (radius * 2 + 1) * 256
        fun addRow(y: Int, sign: Int) {
            val row = y.coerceIn(0, height - 1) * width
            for (x in 0 until width) {
                val c = pixels[row + x]
                sums[x] += sign * (77 * (c shr 16 and 255) + 150 * (c shr 8 and 255) + 29 * (c and 255))
            }
        }
        for (y in -radius until radius) addRow(y, 1)
        for (y in 0 until height) {
            addRow(y + radius, 1)
            for (x in 0 until width) result[y*width+x] = ((sums[x] + divisor/2) / divisor) * 0x010101
            addRow(y - radius, -1)
        }
        return result
    }

    /** Undo square padding before comparing pose coordinates with the detector's tile. */
    fun batter(joints: List<Joint>, width: Int, height: Int): WicketBatter? {
        if (joints.size != 17 || width <= 0 || height <= 0) return null
        val side = maxOf(width, height).toFloat()
        val pose = PoseFrame(0, joints.map {
            Joint(.5f + (it.x - .5f) * side / width, .5f + (it.y - .5f) * side / height, it.confidence)
        })
        fun pair(index: Int, confidence: Float) = (index..index+1).mapNotNull {
            pose.visibleJoint(it, confidence)
        }
        val shoulders = pair(5, .35f)
        val hips = pair(11, .35f)
        val knees = pair(13, .30f)
        val feet = pair(15, .30f)
        if (shoulders.isEmpty() || hips.isEmpty() || knees.isEmpty() || feet.isEmpty()) return null
        if ((5..16).count { pose.visibleJoint(it, .35f) != null } < 6) return null
        fun List<Joint>.x() = (first().x + last().x) / 2
        fun List<Joint>.y() = (first().y + last().y) / 2
        val torso = hips.y() - shoulders.y()
        val leg = feet.y() - hips.y()
        val aspect = width.toFloat() / height
        val lower = hips + knees + feet
        val left = lower.minOf { it.x }
        val right = lower.maxOf { it.x }
        if (leg * height < .045f * side || leg / torso !in .65f..3.5f ||
            (knees.y() - hips.y()) / leg !in .12f.. .88f ||
            abs(shoulders.x() - hips.x()) * aspect > .95f * leg ||
            (right - left) * aspect > 1.6f * leg ||
            abs(feet.first().y - feet.last().y) > .36f * leg) return null
        return WicketBatter(hips.x(), hips.y(), feet.x(), feet.y(), left, right, shoulders.y())
    }

    /** Fit the striker and stump area, with enough room for the bat above and to either side. */
    fun crop(sight: WicketSight, current: FramingCrop, limit: Float, freeform: Boolean): FramingCrop {
        if (limit <= 1f || !limit.isFinite() || sight.aspect <= 0f || !sight.aspect.isFinite())
            return FramingCrop.FULL
        val batter = sight.batter
        // A wicket found beside a reliably tracked person is useful as a guide. The
        // person determines the fit, including when all the stumps are out of sight.
        val wicket = if (batter == null) sight.measuredWicket else null
        val base = wicket?.let { (it.left.y + it.right.y) / 2f }
        val stumpHeight = base?.let { it - wicket.top.y } ?: 0f
        val foot = maxOf(base ?: 0f, batter?.ankleY ?: 0f)
        val leg = batter?.let { it.ankleY - it.hipY } ?: 0f
        val body = batter?.let { it.ankleY - it.shoulderY } ?: 0f
        val x = wicket?.let { (it.left.x + it.right.x) / 2f } ?: batter?.ankleX ?: return current
        // Use the larger estimate so the raised bat and follow-through remain inside the frame.
        val top = minOf(base?.minus(3.2f * stumpHeight) ?: 1f, batter?.shoulderY?.minus(.90f * leg) ?: 1f)
        val bottom = foot + maxOf(.45f * stumpHeight, .35f * leg)
        val swing = maxOf(1.28f * stumpHeight, .62f * body) / sight.aspect
        val left = minOf(x, batter?.leftX ?: x) - swing
        val right = maxOf(x, batter?.rightX ?: x) + swing

        val l = current.x + left * current.span
        val r = current.x + right * current.span
        val t = current.y + top * current.span
        val b = current.y + bottom * current.span
        val extent = if (freeform) maxOf(r - l, b - t) else
            2f * maxOf(.5f - l, r - .5f, .5f - t, b - .5f)
        val span = maxOf(extent / .9f, 1f / limit).coerceAtMost(1f)
        val target = if (freeform) FramingCrop(
            ((l + r - span) / 2f).coerceIn(0f, 1f - span),
            ((t + b - span) / 2f).coerceIn(0f, 1f - span),
            span
        ) else FramingCrop.centered(1f / span)
        return if (current.near(target, .08f)) current else target
    }

    fun inFrame(w: Wicket, x: Int, y: Int, width: Int, height: Int, fullWidth: Int, fullHeight: Int): Wicket? {
        fun restore(p: Pin) = Pin((x + width*p.x)/fullWidth, (y + height*p.y)/fullHeight)
        return try { Wicket(restore(w.left),restore(w.right),restore(w.top)) }
        catch (_: IllegalArgumentException) { null }
    }

    fun agrees(a: Wicket?, b: Wicket?, shiftX: Float = 0f, shiftY: Float = 0f): Boolean {
        if (a == null || b == null) return false
        val dx = maxOf(.008f, (a.right.x - a.left.x) * .25f)
        val dy = maxOf(.008f, (a.left.y - a.top.y) * .14f)
        return abs(a.left.x+shiftX-b.left.x) <= dx && abs(a.right.x+shiftX-b.right.x) <= dx &&
            abs(a.left.y+shiftY-b.left.y) <= dy && abs(a.right.y+shiftY-b.right.y) <= dy &&
            abs(a.top.y+shiftY-b.top.y) <= dy
    }

    fun agreesAfterCrop(predicted: Wicket, observed: Wicket): Boolean {
        // A logical camera can switch physical lenses at the requested zoom and introduce parallax.
        val originalHeight = (predicted.left.y + predicted.right.y) / 2f - predicted.top.y
        val newHeight = (observed.left.y + observed.right.y) / 2f - observed.top.y
        val originalWidth = predicted.right.x - predicted.left.x
        val newWidth = observed.right.x - observed.left.x
        return abs(predicted.top.x - observed.top.x) <= .07f &&
            abs(predicted.top.y - observed.top.y) <= .07f &&
            newHeight / originalHeight in .7f..1.45f && newWidth / originalWidth in .7f..1.45f
    }
}
