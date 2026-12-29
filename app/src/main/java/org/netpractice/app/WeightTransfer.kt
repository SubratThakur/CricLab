package org.netpractice.app

import java.util.Locale
import kotlin.math.abs

/** Image-plane hip movement relative to the feet; this does not measure pressure. */
internal data class WeightTransferShot(
    val family: String?, val poses: List<PoseFrame>, val eventMs: Long, val aspectRatio: Float
)
internal data class WeightTransferGroup(val family: String, val count: Int, val median: Float)

internal fun transferFamily(label: String?): String? {
    val name = label?.lowercase(Locale.US) ?: return null
    return when {
        "loft" in name -> "Lofted drive"
        "drive" in name -> "Drive"
        "scoop" in name -> "Scoop"
        "glance" in name -> "Leg glance"
        "sweep" in name -> "Sweep"
        "cut" in name || "pull" in name || "cross-bat" in name -> "Cut / pull"
        "block" in name || "defen" in name -> "Defense"
        else -> null
    }
}

internal fun compareWeightTransfer(shots: List<WeightTransferShot>): List<WeightTransferGroup> =
    shots.mapNotNull { shot ->
        val family = transferFamily(shot.family) ?: return@mapNotNull null
        val shift = measureTechnique(shot.poses, emptyList(), shot.eventMs, shot.aspectRatio).hipShift
            ?: return@mapNotNull null
        if (!shift.isFinite()) return@mapNotNull null
        family to abs(shift)
    }.groupBy({ it.first }, { it.second }).map { (family, values) ->
        val ordered = values.sorted()
        WeightTransferGroup(family, ordered.size,
            (ordered[(ordered.size - 1) / 2] + ordered[ordered.size / 2]) / 2f)
    }.sortedBy { it.family }
