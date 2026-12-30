package org.netpractice.app

/** Playback only. Keep the original video and all scoring records unchanged. */
internal data class ReplayOutcome(val code: String?, val source: String, val delivery: MatchDelivery? = null) {
    val rayCode = delivery?.let { if (it.wicket) "W" else it.bat.toString() } ?: code
    val outcome = delivery?.label ?: matchOutcomes[code] ?: source
    val description = if (code == null) source else "$outcome, $source"
    val corner = if (code == null) source else "${delivery?.short ?: code}  ·  $source"
    val headline = if (delivery != null) when {
        delivery.wicket -> "WICKET"
        delivery.boundary == MatchBoundary.FOUR -> "FOUR"
        delivery.boundary == MatchBoundary.SIX -> "SIX"
        delivery.bat in setOf(4,6) -> "${delivery.bat} RUNS"
        else -> null
    } else when (code) {
        "4" -> if (source == "Match") "4 RUNS" else "FOUR"
        "6" -> if (source == "Match") "6 RUNS" else "SIX"
        "W" -> "WICKET"
        else -> null
    }

    fun inCentre(position: Int, duration: Int, event: Long?, playing: Boolean): Boolean {
        if (!playing || headline == null || duration <= 0) return false
        val contact = event?.takeIf { it in 0L until duration.toLong() } ?: duration / 2L
        return position < duration && position.toLong() in (contact + 350) until (contact + 1300)
    }
}

internal fun replayOutcome(entry: MatchEntry?, virtual: ShotOutcome?, estimated: Boolean, call: BallCall? = null,
                           matchSession: Boolean = entry != null): ReplayOutcome {
    entry?.actual?.let { return ReplayOutcome(it, "Match", entry.delivery) }
    val source = if (matchSession) "Virtual" else "Nets"
    if (call == BallCall.WIDE) return ReplayOutcome(call.code, source)
    if (call == BallCall.HEIGHT) {
        if (virtual == null) return ReplayOutcome(call.code, source)
        return ReplayOutcome(virtual.result, if (estimated) "NBH · Estimate" else "NBH · $source")
    }
    // A possible nick or a model's wicket suggestion is never an adjudication.
    if (virtual?.rule == ShotRule.CONFIRMED_WICKET && !estimated)
        return ReplayOutcome("W", source)
    if (virtual != null) {
        return if (virtual.result == "W") ReplayOutcome(null, "Review")
        else ReplayOutcome(virtual.result, if (estimated) "Estimate" else source)
    }
    return when (val suggestion = entry?.suggestion) {
        null -> ReplayOutcome(null, "Unscored")
        "W" -> ReplayOutcome(null, "Review")
        else -> ReplayOutcome(suggestion, "Prediction")
    }
}
