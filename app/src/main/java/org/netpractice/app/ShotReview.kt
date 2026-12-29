package org.netpractice.app

internal val ClipAnalysis.needsReviewRefresh get() = technique?.needsRefresh != false || frameAspect == null

internal val timingOptions = listOf("Early", "Perfect", "Late")
internal val flightOptions = listOf("Grounded", "Lofted")
internal val Shot.flightLabel get() = if (aerial) "Lofted" else "Grounded"

// Null restores the underlying estimate. Names with a training profile stay in its original ledger.
internal data class ShotEdits(
    val name: String? = null, val timing: String? = null, val power: Int? = null, val flight: String? = null
) {
    fun valid() = (name == null || name in matchStrokes) && (timing == null || timing in timingOptions) &&
        (power == null || power in 0..100) && (flight == null || flight in flightOptions)
    fun encode() = listOf(name, timing, power, flight).joinToString("|") { it?.toString().orEmpty() }
    companion object {
        fun decode(value: String): ShotEdits? {
            val parts = value.split('|').map { it.ifEmpty { null } }
            if (parts.size != 4) return null
            val power = parts[2]?.let { it.toIntOrNull() ?: return null }
            return ShotEdits(parts[0], parts[1], power, parts[3]).takeIf { it.valid() }
        }
    }
}

internal data class ShotReview(
    val edits: ShotEdits, val suggested: String?, val metrics: ShotMetrics?, val transfer: WeightTransferShot?,
    val savedFlight: String? = null
) {
    val name get() = edits.name ?: suggested ?: "Unclassified"
    val timing get() = edits.timing ?: metrics?.timing
    val power get() = edits.power ?: metrics?.power
    val flight get() = edits.flight ?: savedFlight ?: metrics?.flight
    val summary get() = listOfNotNull(if (edits.name != null) name else suggested?.let { "Possible $it" }
        ?: "Unclassified", timing, power?.let { "Power $it/100" }, flight, metrics?.batSpeed?.let { "Bat $it" })
        .joinToString("  ·  ")
}

internal fun PracticeSession.reviews(drills: CalibrationSummary, indices: Iterable<Int> = clips.indices): List<ShotReview> {
    val dir = clips.firstOrNull()?.parentFile ?: return emptyList()
    val ledger = if (dir.verificationMode) MatchLedger.records(dir) else emptyMap()
    return indices.map { i ->
        val clip = clips[i]
        val entry = ledger[clip.name]
        val saved = scoring.edits[clip.name] ?: ShotEdits()
        val edits = saved.copy(name = entry?.actualStroke ?: drills.label(this, i) ?: saved.name)
        // A frozen abstention must remain an abstention after a later technique refresh.
        val suggestion = if (entry != null) entry.suggestedStroke else drills.estimate(this, i)
        val analysis = analysis(i)
        val metrics = analysis?.let {
            val wicket = clip.name.substringBefore('-').toLongOrNull()?.let { at -> WicketHistory.read(dir, at) }
            shotMetrics(it, wicket)
        }
        val transfer = analysis?.frameAspect?.let { aspect ->
            val event = analysis.technique?.eventMs ?: analysis.contactMs ?: return@let null
            WeightTransferShot(edits.name ?: suggestion, analysis.poses, event, aspect)
        }
        val savedFlight = scoring.shots[clip.name]?.shot?.takeUnless { isEstimated(i) }?.flightLabel
        ShotReview(edits, suggestion, metrics, transfer, savedFlight)
    }
}

internal fun List<ShotReview>.reviewSummary(): String {
    val power = mapNotNull { it.power }
    val counts = (timingOptions + flightOptions).joinToString("   ") { option ->
        "$option ${count { it.timing == option || it.flight == option }}"
    }
    return counts + if (power.isEmpty()) "\nPower unavailable"
        else "\nMean power ${kotlin.math.round(power.average()).toInt()}/100 · ${power.size} rated"
}

internal fun PracticeSession.nameOptions() =
    if (!guest && hand != null && clips.first().parentFile?.verificationMode != true) calibrationShots else matchStrokes

@Synchronized internal fun SessionStore.saveReview(
    session: PracticeSession, index: Int, edits: ShotEdits, expected: ShotEdits? = null,
    expectedScore: ScoredShot? = session.clips.getOrNull(index)?.let { session.scoring.shots[it.name] }
): Boolean {
    val clip = session.clips.getOrNull(index) ?: return false
    val dir = clip.parentFile ?: return false
    if (!edits.valid() || edits.name != null && edits.name !in session.nameOptions()) return false
    session.scoring = snapshot(clip) ?: return false
    if (session.analysis(index) == null) return false
    if (expected != null && session.scoring.shots[clip.name] != expectedScore) return false
    val prior = session.scoring.edits[clip.name] ?: ShotEdits()
    val localName = !dir.verificationMode && (session.guest || session.hand == null)
    val oldName = when {
        localName -> prior.name
        dir.verificationMode -> {
            val entry = MatchLedger.prepare(clip, session.scoring, session.boundaryMeters ?: DEFAULT_BOUNDARY_METERS)
                ?: return false
            entry.actualStroke
        }
        else -> dir.shotLabels()[clip.name]
    }
    if (expected != null && prior.copy(name = oldName) != expected) return false
    val next = if (localName) edits else edits.copy(name = null)
    if (next != prior && !saveEdits(session, index, next)) return false
    if (localName || oldName == edits.name) return true
    val saved = if (dir.verificationMode) MatchLedger.confirmStroke(clip, edits.name)
        else labelShot(clip, edits.name)
    // Labels belong to the existing local learning ledgers. Roll back the other changes
    // if that separate write fails, then show the state actually persisted on disk.
    if (!saved && next != prior) saveEdits(session, index, prior)
    return saved
}

// The ledger records the kind of extra, not how many runs the side received.
internal fun verifiedSummary(actual: List<String>): String {
    val logged = actual.filter { it in matchOutcomes }
    if (logged.isEmpty()) return "Verified · No results logged"
    val runs = logged.sumOf { it.toIntOrNull() ?: 0 }
    val wickets = logged.count { it == "W" }
    val extras = logged.count { it != "W" && it.toIntOrNull() == null }
    val illegal = logged.count { it == "WD" || it == "NB" || it == "NBH" }
    return "Verified · $runs bat runs · $wickets ${if (wickets == 1) "wicket" else "wickets"}" +
        (if (extras > 0) " · $extras ${if (extras == 1) "extra" else "extras"} recorded" else "") +
        " · ${logged.size} logged" +
        (if (illegal > 0) " · ${logged.size - illegal} legal" else "")
}
