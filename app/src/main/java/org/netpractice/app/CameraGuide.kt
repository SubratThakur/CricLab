package org.netpractice.app

import kotlin.math.max

/** Square sampling area in preview pixels. Ignore letterboxing and keep room for the follow-through. */
internal data class BatterWindow(val x: Float, val y: Float, val size: Float)

internal fun batterWindow(left: Float, top: Float, width: Float, height: Float, wicket: Wicket?): BatterWindow {
    val longest = max(width, height)
    val full = BatterWindow(left+(width-longest)/2, top+(height-longest)/2, longest)
    if (wicket == null) return full
    val base = (wicket.left.y+wicket.right.y)/2
    val stump = (base-wicket.top.y)*height
    // Limit magnification of small or imprecise markings.
    val side = max(4.2f*stump, longest*.45f)
    if (side >= longest) return full
    val center = left+(wicket.left.x+wicket.right.x)*width/2
    return BatterWindow(center-side/2, top+base*height-side*.79f, side)
}

/** Camera timestamps can use a different clock. Trust only a plausible preview age. */
internal fun frameTime(stamp: Long, now: Long, elapsed: Long): Long {
    val age = minOf(now-stamp, elapsed-stamp)
    if (age in 0L..350_000_000L) return now-age
    return if (elapsed-stamp in 0L..350_000_000L) now-(elapsed-stamp) else now
}

internal fun framingHint(pose: PoseFrame, brightness: Int): String? {
    if (brightness < 37) return "Low light · brighten the crease or use 30 fps"
    if (brightness > 236) return "Glare · face away from bright light"
    val j = pose.joints
    fun visible(i: Int) = j.getOrNull(i)?.let { it.confidence >= .28f && it.x in 0f..1f && it.y in 0f..1f } == true
    if (!(visible(5) || visible(6)) || !(visible(11) || visible(12)))
        return "Centre one batter · show head to feet"
    if ((5..16).any { visible(it) && (j[it].x !in .04f.. .96f || j[it].y !in .04f.. .96f) })
        return "Leave room around the feet and swing"
    if (!visible(15) && !visible(16)) return "Tilt down to include both feet"
    if (!visible(9) && !visible(10)) return "Keep the gloves visible"
    val height = (15..16).filter(::visible).maxOf { j[it].y } -
        (5..6).filter(::visible).minOf { j[it].y }
    if (height < .22f) return "Batter looks small · move closer and keep feet and bat in view"
    return null
}

/** Keep a landscape encoder stream upright, including on a landscape-natural tablet. */
internal fun portraitDisplayRotation(sensor: Int, display: Int): Int =
    if ((sensor - display + 360) % 180 == 90) display else if (sensor % 180 == 0) 90 else 0
