package org.netpractice.app

/** Playback only. Keep the original video and all scoring records unchanged. */
internal data class ReplayOutcome(val code: String?, val source: String) {
    val corner = if (code == null) source else "$code  ·  $source"
    val headline = when (code) {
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

internal fun replayOutcome(entry: MatchEntry?, virtual: ShotOutcome?, estimated: Boolean, call: BallCall? = null): ReplayOutcome {
    entry?.actual?.let { return ReplayOutcome(it, "Match") }
    if (call == BallCall.WIDE) return ReplayOutcome(call.code, "Nets")
    if (call == BallCall.HEIGHT) {
        if (virtual == null) return ReplayOutcome(call.code, "Nets")
        return ReplayOutcome(virtual.result, if (estimated) "NBH · Estimate" else "NBH · Nets")
    }
    // A possible nick or a model's wicket suggestion is never an adjudication.
    if (virtual?.rule == ShotRule.CONFIRMED_WICKET && !estimated)
        return ReplayOutcome("W", "Nets")
    entry?.suggestion?.let {
        return if (it == "W") ReplayOutcome(null,"Review") else ReplayOutcome(it,"Prediction")
    }
    return when (virtual?.result) {
        null -> ReplayOutcome(null,"Unscored")
        "W" -> ReplayOutcome(null,"Review")
        else -> ReplayOutcome(virtual.result, if (estimated) "Estimate" else "Nets")
    }
}
