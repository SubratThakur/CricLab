package org.netpractice.app

internal val ClipAnalysis.needsReviewRefresh get() = technique?.needsRefresh != false || frameAspect == null

internal val timingOptions = listOf("Early", "Perfect", "Late")
internal val runOptions = listOf(0, 1, 2, 3, 4, 6)
internal val flightOptions = listOf("Grounded", "Lofted")
internal val Shot.flightLabel get() = if (aerial) "Lofted" else "Grounded"

// Null restores the underlying estimate. Names with a training profile stay in its original ledger.
internal data class ShotEdits(
    val name: String? = null, val timing: String? = null, val power: Int? = null, val flight: String? = null,
    val contactMs: Long? = null, val runs: Int? = null
) {
    fun valid() = (name == null || name in matchStrokes) && (timing == null || timing in timingOptions) &&
        (power == null || power in 0..100) && (flight == null || flight in flightOptions) &&
        (contactMs == null || contactMs in 0..MAX_REVIEW_CONTACT_MS) &&
        (runs == null || runs in runOptions)
    fun encode() = listOf(name, timing, power, flight, contactMs, runs)
        .take(if (runs != null) 6 else if (contactMs != null) 5 else 4)
        .joinToString("|") { it?.toString().orEmpty() }
    companion object {
        fun decode(value: String): ShotEdits? {
            val parts = value.split('|').map { it.ifEmpty { null } }
            if (parts.size !in 4..6) return null
            val power = parts[2]?.let { it.toIntOrNull() ?: return null }
            val contactMs = parts.getOrNull(4)?.let { it.toLongOrNull() ?: return null }
            val runs = parts.getOrNull(5)?.let { it.toIntOrNull() ?: return null }
            return ShotEdits(parts[0], parts[1], power, parts[3], contactMs, runs).takeIf { it.valid() }
        }
    }
}

// Contact edits are clip-relative and independent of the frozen model input.
internal const val MAX_REVIEW_CONTACT_MS = 3_600_000L

internal class ContactReviewCache {
    private data class Entry(val raw: ClipAnalysis, val contact: Long, val reviewed: ClipAnalysis)
    private val entries = mutableMapOf<String, Entry>()

    @Synchronized fun reviewed(clip: java.io.File, raw: ClipAnalysis, contact: Long): ClipAnalysis {
        entries[clip.name]?.takeIf { it.raw === raw && it.contact == contact }?.let { return it.reviewed }
        val wicket = clip.name.substringBefore('-').toLongOrNull()?.let { WicketHistory.read(clip.parentFile ?: return@let null, it) }
        val reason = if (raw.deflectionMs != null) "Reviewed bat contact at $contact ms." else raw.reason
        val selected = raw.copy(contactMs = contact, deflectionMs = null, reason = reason)
        val report = analyzeTechnique(raw.poses, selected, wicket, contact, raw.frameAspect ?: 1f, reviewedContact = true)
        val reviewed = selected.copy(technique = report.copy(needsRefresh = raw.technique?.needsRefresh != false))
        entries[clip.name] = Entry(raw, contact, reviewed)
        return reviewed
    }
}

internal fun PracticeSession.reviewedAnalysis(index: Int, raw: ClipAnalysis, cache: ContactReviewCache = ContactReviewCache()): ClipAnalysis =
    scoring.edits[clips[index].name]?.contactMs?.let { cache.reviewed(clips[index], raw, it) } ?: raw

internal data class ShotReview(
    val edits: ShotEdits, val suggested: String?, val metrics: ShotMetrics?, val transfer: WeightTransferShot?,
    val savedFlight: String? = null, val connection: String? = null, val estimateNote: String? = null,
    val wristTiming: String? = null, val swingEffort: SwingEffort? = null,
    val swingPower: Int? = null, val markerOffsetMs: Int? = null,
    val swingSource: String = "wrist", val swingFlight: String? = null,
) {
    val name get() = edits.name ?: suggested ?: "Unclassified"
    val timingEstimate get() = metrics?.timing ?: wristTiming
    val timing get() = edits.timing ?: timingEstimate
    val timingSource get() = when {
        edits.timing != null -> "rating"
        metrics?.timing != null -> "bat-track estimate"
        markerOffsetMs != null -> "swing vs marker"
        else -> "$swingSource estimate"
    }
    val powerEstimate get() = metrics?.power ?: swingPower
    val power get() = edits.power ?: powerEstimate
    val powerSource get() = when {
        edits.power != null -> "rating"
        metrics?.power != null -> "ball-track estimate"
        else -> "$swingSource swing estimate"
    }
    val flightEstimate get() = savedFlight ?: metrics?.flight ?: swingFlight
    val flight get() = edits.flight ?: flightEstimate
    val flightSource get() = when {
        edits.flight != null -> "rating"
        savedFlight != null -> "virtual score"
        metrics?.flight != null -> "ball-track estimate"
        else -> "$swingSource estimate"
    }
    private val timingSummary get() = if (edits.timing == null && markerOffsetMs != null)
        when {
            markerOffsetMs < 0 -> "Peak ${-markerOffsetMs} ms before marker"
            markerOffsetMs > 0 -> "Peak $markerOffsetMs ms after marker"
            else -> "Peak near marker"
        }
        else timing?.let { "$it ($timingSource)" }
    val summary get() = listOfNotNull(if (edits.name != null) name else suggested?.let { "Possible $it" }
        ?: "Unclassified", timingSummary, power?.let { "Power $it/100 ($powerSource)" },
        swingEffort?.takeIf { power == null }?.let { "Swing effort ${it.band.label.lowercase()} (pose estimate)" },
        flight, metrics?.batSpeed?.let { "Bat estimate $it" })
        .joinToString("  ·  ")
}

internal fun PracticeSession.reviews(calibration: CalibrationSummary, indices: Iterable<Int> = clips.indices): List<ShotReview> {
    val dir = clips.firstOrNull()?.parentFile ?: return emptyList()
    val ledger = if (dir.verificationMode) MatchLedger.records(dir) else emptyMap()
    return indices.map { i ->
        val clip = clips[i]
        val entry = ledger[clip.name]
        val saved = scoring.edits[clip.name] ?: ShotEdits()
        val edits = saved.copy(name = entry?.actualStroke ?: calibration.label(this, i) ?: saved.name)
        // A frozen abstention must remain an abstention after a later technique refresh.
        val personal = if (entry == null) calibration.learned(this, i) else null
        val original = if (entry != null) entry.suggestedStroke else personal ?: analysis(i)?.technique?.matchStroke()
        val analysis = analysis(i)
        val playable = call(i) != BallCall.WIDE && edits.name != "No shot"
        val inputs = if (playable) evidence(i) else null
        val tracked = inputs?.metrics
        val observation = inputs?.swing
        val motion = observation?.suggestion
        val projection = if (clip.name !in scoring.shots) shot(i) else null
        val suggestion = when {
            !playable -> null
            personal != null -> personal
            projection == null -> original ?: motion?.family
            else -> {
                val angle = wheelAngle(projection.angle, hand)
                when {
                    angle in 67.5..112.5 -> "Cut or pull"
                    angle in 247.5..292.5 -> if (motion?.family == "Sweep") "Sweep" else "Cut or pull"
                    angle < 67.5 || angle > 292.5 ->
                        if (motion?.family == "Defensive block") "Defensive block" else "Drive"
                    else -> motion?.family ?: original
                }
            }
        }
        val connection = when {
            !playable || analysis == null -> null
            edits.contactMs != null -> "Marked"
            analysis.deflectionMs != null -> "Deflection"
            analysis.contactMs != null && analysis.shot != null -> "Tracked"
            inputs?.side != null -> "Possible contact · ball changed direction near bat"
            observation != null -> "Unconfirmed"
            else -> null
        }
        val swingEffort = observation?.effort?.takeIf { tracked?.power == null }
        val note = if (observation == null) null else buildList {
            if (inputs.side != null && analysis?.contactMs == null)
                add("The ball turn near the bat gives a possible contact time.")
            else if (projection != null) add("Direction and distance use swing motion and assume contact.")
            if (observation.markerOffsetMs != null && edits.timing == null)
                add("Swing timing compares peak speed with the capture marker. Ball contact is unconfirmed.")
            else if (edits.timing == null && tracked?.timing == null && observation.timing != null)
                add("Timing compares peak swing speed with the contact frame.")
        }.takeIf { it.isNotEmpty() }?.joinToString(" ", prefix = "Low confidence · ")
        val transfer = analysis?.frameAspect?.let { aspect ->
            val event = analysis.technique?.eventMs ?: analysis.contactMs ?: return@let null
            WeightTransferShot(edits.name ?: suggestion, analysis.poses, event, aspect)
        }
        val savedFlight = scoring.shots[clip.name]?.shot?.takeUnless { clip.name in scoring.estimated }?.flightLabel
        ShotReview(edits, suggestion, tracked, transfer, savedFlight, connection, note, observation?.timing, swingEffort,
            observation?.power, observation?.markerOffsetMs, observation?.source?.label ?: "wrist", observation?.flight)
    }
}

internal fun List<ShotReview>.reviewSummary(): String {
    val ratings = filter { it.edits.timing != null }
    val estimates = filter { it.edits.timing == null && it.markerOffsetMs == null }
    val markers = filter { it.edits.timing == null && it.markerOffsetMs != null }
    fun timingCounts(group: List<ShotReview>) = timingOptions.joinToString("   ") { option ->
        "$option ${group.count { it.timing == option }}"
    }
    fun powerSummary(source: String, powers: List<Int>) = if (powers.isEmpty()) null
        else "Mean power $source ${kotlin.math.round(powers.average()).toInt()}/100 · ${powers.size} balls"
    val flight = flightOptions.joinToString("   ") { option -> "$option ${count { it.flight == option }}" }
    val efforts = mapNotNull { it.swingEffort }
    val bands = SwingEffortBand.entries.joinToString("   ") { band ->
        "${band.label} ${efforts.count { it.band == band }}"
    }
    return listOfNotNull(
        if (ratings.isNotEmpty()) "Timing ratings · ${timingCounts(ratings)}" else null,
        if (estimates.any { it.timing != null }) "Timing estimates · ${timingCounts(estimates)}" else null,
        if (markers.isNotEmpty()) "Swing peak · Before ${markers.count { it.markerOffsetMs!! < 0 }}   " +
            "Near marker ${markers.count { it.markerOffsetMs == 0 }}   After ${markers.count { it.markerOffsetMs!! > 0 }}" else null,
        if (any { it.flight != null }) flight else null,
        if (efforts.isNotEmpty()) "Swing effort · $bands" else null,
        powerSummary("rating", mapNotNull { it.edits.power }),
        powerSummary("from swing", filter { it.edits.power == null && it.metrics?.power == null }.mapNotNull { it.swingPower }),
        powerSummary("estimate", filter { it.edits.power == null }.mapNotNull { it.metrics?.power })
    ).joinToString("\n")
}

internal fun PracticeSession.nameOptions() =
    if (!guest && hand != null && directory?.verificationMode != true) calibrationShots + "No shot" else matchStrokes

@Synchronized internal fun SessionStore.saveReview(
    session: PracticeSession, index: Int, edits: ShotEdits, expected: ShotEdits? = null,
    expectedScore: ScoredShot? = session.clips.getOrNull(index)?.let { session.scoring.shots[it.name] }
): Boolean {
    val clip = session.clips.getOrNull(index) ?: return false
    val dir = clip.parentFile ?: return false
    if (!edits.valid() || edits.name != null && edits.name !in session.nameOptions()) return false
    session.scoring = snapshot(clip) ?: return false
    if (expected != null && session.scoring.shots[clip.name] != expectedScore) return false
    val prior = session.scoring.edits[clip.name] ?: ShotEdits()
    val localName = !dir.verificationMode && (session.guest || session.hand == null)
    val oldName = when {
        localName -> prior.name
        dir.verificationMode -> MatchLedger.records(dir)[clip.name]?.actualStroke
        else -> prior.name ?: dir.shotLabels()[clip.name]
    }
    if (expected != null && prior.copy(name = oldName) != expected) return false
    if (dir.verificationMode && oldName != edits.name) {
        if (session.rawAnalysis(index) == null ||
            MatchLedger.prepare(clip, session.scoring, session.boundaryMeters ?: DEFAULT_BOUNDARY_METERS) == null)
            return false
    }
    // Save the name with the rating as well as the learning example. The
    // projection must see the correction immediately and after process restart.
    val next = if (dir.verificationMode) edits.copy(name = null) else edits
    if (next != prior && !saveEdits(session, index, next)) return false
    if (localName || oldName == edits.name) return true
    val saved = if (dir.verificationMode) MatchLedger.confirmStroke(clip, edits.name)
        else labelShot(clip, edits.name?.takeUnless { it == "No shot" })
    // Labels belong to the existing local learning ledgers. Roll back the other changes
    // if that separate write fails, then show the state actually persisted on disk.
    if (!saved && next != prior) saveEdits(session, index, prior)
    return saved
}

// Legacy single-code records only. Use verifiedMatchSummary for sessions with structured scores.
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
