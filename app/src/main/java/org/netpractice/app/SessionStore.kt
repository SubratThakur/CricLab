package org.netpractice.app

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.UUID

// Capture metadata travels with the published file so an interrupted save leaves no orphan index.
// Phase 1 UUID names carry neither suffix and remain readable as manual clips.
internal enum class BattingHand(val label: String) {
    RIGHT("Right-handed"), LEFT("Left-handed")
}
internal val File.guestSession get() = "-guest-" in name
internal val File.battingHand get() = BattingHand.entries.firstOrNull { "-bat${it.name}-" in name }
internal val PracticeSession.guest get() = directory?.guestSession == true
internal val PracticeSession.hand get() = directory?.battingHand
internal val File.refreshAllowed get() = !verificationMode && !FieldTestStore.exists(this)

// Keep an all-missed field test visible without inventing a delivery or a video.
data class PracticeSession(val title: String, val clips: List<File>, val directory: File? = clips.firstOrNull()?.parentFile) {
    val boundaryMeters = directory?.recordedBoundary()
    @Volatile
    internal var scoring = SessionScoring(defaultField(boundaryMeters ?: DEFAULT_BOUNDARY_METERS))
    val field: List<FieldPosition> get() = scoring.field

    fun isAutomatic(index: Int) = clips[index].nameWithoutExtension.endsWith("-click") ||
        clips[index].nameWithoutExtension.endsWith("-swing") || impactDelayMs(index) != null
    fun impactDelayMs(index: Int) = clips[index].nameWithoutExtension.substringAfterLast("-hit-", "")
        .toIntOrNull()?.takeIf { it > 0 }
    val automaticCount = clips.indices.count { isAutomatic(it) }

    private val contactReview = ContactReviewCache()
    internal val practiceMode by lazy { directory?.refreshAllowed == true }
    private val evidence = mutableMapOf<Int, Pair<ClipAnalysis, ShotEvidence>>()

    // Cache observations, never the score. Ratings and field revisions stay reversible.
    @Synchronized internal fun evidence(index: Int, state: SessionScoring = scoring): ShotEvidence? {
        val clip = clips[index]
        val raw = state.analyses[clip.name] ?: return null
        val contact = state.edits[clip.name]?.contactMs
        val observed = contact?.let { contactReview.reviewed(clip, raw, it) } ?: raw
        evidence[index]?.takeIf { it.first === observed }?.let { return it.second }
        val wicket = clip.name.substringBefore('-').toLongOrNull()?.let { at ->
            clip.parentFile?.let { WicketHistory.read(it, at) }
        }
        val turn = if (practiceMode && observed.ball.size >= 5 && observed.bat.size >= 2)
            bladeTurn(observed, wicket, hand ?: BattingHand.RIGHT) else null
        val anchor = if (turn != null && observed.contactMs == null) observed.copy(contactMs = turn.timeMs) else observed
        val swing = if (practiceMode) observeSwing(anchor) else null
        return ShotEvidence(shotMetrics(observed, wicket, reviewedContact = contact != null), swing, turn?.side, turn?.timeMs)
            .also { evidence[index] = observed to it }
    }

    internal fun swingObservation(index: Int) = evidence(index)?.swing

    internal fun rawAnalysis(index: Int): ClipAnalysis? = scoring.analyses[clips[index].name]
    internal fun analysis(index: Int): ClipAnalysis? = rawAnalysis(index)?.let { reviewedAnalysis(index, it, contactReview) }
    internal var excluded: List<File> = emptyList()
    internal fun call(index: Int) = scoring.calls[clips[index].name]
    fun isEstimated(index: Int): Boolean = (clips[index].name in scoring.estimated || isProjected(index)) &&
        scoring.edits[clips[index].name]?.runs == null && shot(index) != null
    internal fun isProjected(index: Int) = clips[index].name !in scoring.shots && shot(index) != null
    fun shot(index: Int): Shot? = effectiveShot(index)?.shot
    fun result(index: Int): String? = outcome(index)?.result
    fun outcome(index: Int): ShotOutcome? = outcome(index, scoring)
    // A run correction has no implied direction, carry or landing point.
    private fun outcome(index: Int, state: SessionScoring): ShotOutcome? =
        reviewedRuns(index, state) ?: flightShot(index, state, state.edits[clips[index].name]?.flight)?.outcome

    private fun reviewedRuns(index: Int, state: SessionScoring): ShotOutcome? {
        val key = clips[index].name
        val runs = state.edits[key]?.runs ?: return null
        if (state.calls[key] == BallCall.WIDE || state.shots[key]?.outcome?.result == "W") return null
        return ShotOutcome(runs.toString(), ShotRule.REVIEWED_RUNS)
    }
    internal fun displayResult(index: Int): String? = when (call(index)) {
        BallCall.WIDE -> "WD"
        BallCall.HEIGHT -> result(index)?.let { "NBH+$it" } ?: "NBH"
        null -> result(index)
    }
    fun shotField(index: Int): List<FieldPosition>? = effectiveShot(index)?.field

    fun deliveryField(index: Int) = scoring.atMark(clips[index])
    fun scorecard(): Scorecard {
        val state = scoring
        val results = clips.indices.mapNotNull { outcome(it, state)?.result }
        val calls = clips.mapNotNull { state.calls[it.name] }
        return Scorecard(
            runs = results.sumOf { it.toIntOrNull() ?: 0 },
            wickets = results.count { it == "W" },
            scoredBalls = clips.indices.count { clips[it].name in state.calls || outcome(it, state) != null },
            totalBalls = clips.size,
            fours = results.count { it == "4" },
            sixes = results.count { it == "6" },
            wides = calls.count { it == BallCall.WIDE },
            heightNoBalls = calls.count { it == BallCall.HEIGHT }
        )
    }

    // Keep the saved score as a reversible baseline, including its field and any historical catch.
    // All consumers (individual shot, totals and wheels) read the same effective result.
    internal fun previewFlight(index: Int, flight: String?): ShotOutcome? =
        flightShot(index, scoring, flight)?.outcome

    internal fun previewRuns(index: Int, edits: ShotEdits): ShotOutcome? {
        val state = scoring
        val key = clips[index].name
        return flightShot(index, state.copy(edits = state.edits + (key to edits)), edits.flight)?.outcome
    }

    internal fun effectiveShot(index: Int, state: SessionScoring = scoring): ScoredShot? {
        val shot = flightShot(index, state, state.edits[clips[index].name]?.flight) ?: return null
        return reviewedRuns(index, state)?.let { shot.copy(outcome = it) } ?: shot
    }

    private fun flightShot(index: Int, state: SessionScoring, flight: String?): ScoredShot? {
        val clip = clips[index]
        val key = clip.name
        val saved = state.shots[key]
        if (state.calls[key] == BallCall.WIDE) return null
        if (practiceMode && (saved == null || key in state.estimated)) {
            val edits = state.edits[key] ?: ShotEdits()
            if (key in state.cleared || edits.name == "No shot") return null
            if (saved == null) {
                val shot = evidence(index, state)?.project(edits, flight, hand) ?: return null
                val field = state.atMark(clip)
                return ScoredShot(shot, field, evaluateShot(shot, field, boundaryMeters ?: DEFAULT_BOUNDARY_METERS))
            }
        }
        if (saved == null) return null
        // A manual call overrides the interpretation, never the underlying observation.
        when (state.calls[clips[index].name]) {
            BallCall.WIDE -> return null
            BallCall.HEIGHT -> if (saved.shot.wicket || saved.outcome.result == "W") return null
            null -> Unit
        }
        if (flight == null) return saved
        val aerial = flight == "Lofted"
        if (aerial == saved.shot.aerial) return saved
        val corrected = saved.shot.copy(aerial = aerial)
        return ScoredShot(corrected, saved.field,
            evaluateShot(corrected, saved.field, boundaryMeters ?: DEFAULT_BOUNDARY_METERS))
    }
}

internal data class ScoredShot(val shot: Shot, val field: List<FieldPosition>, val outcome: ShotOutcome)
internal data class SessionScoring(
    val field: List<FieldPosition>,
    val shots: Map<String, ScoredShot> = emptyMap(),
    val analyses: Map<String, ClipAnalysis> = emptyMap(),
    val estimated: Set<String> = emptySet(),
    val cleared: Set<String> = emptySet(),
    val revisions: Map<Int,List<FieldPosition>> = emptyMap(),
    val edits: Map<String, ShotEdits> = emptyMap(),
    val calls: Map<String, BallCall> = emptyMap()
) {
    fun atMark(clip: File) = revisions[clip.fieldRevision()] ?: field
    fun changingField(updated: List<FieldPosition>): SessionScoring {
        val next = (revisions.keys.maxOrNull() ?: 0) + 1
        return copy(field = updated, revisions = revisions + (next to updated))
    }
}

private fun File.recordedBoundary(): Int? = name.substringAfterLast("-boundary-", "")
    .toIntOrNull()?.takeIf { it in boundaries }

/** Each session is a private directory. A small marker preserves each delivery after video removal. */
internal class SessionStore(internal val root: File) {
    fun newSession(
        boundaryMeters: Int = NEW_BOUNDARY_METERS,
        field: List<FieldPosition> = defaultField(boundaryMeters),
        verify: Boolean = false,
        hand: BattingHand? = null,
        guest: Boolean = false
    ): File = synchronized(lock) {
        require(boundaryMeters in boundaries && validField(field, boundaryMeters))
        val batter = (if (guest) "-guest" else "") + (hand?.let { "-bat${it.name}" } ?: "")
        val mode = if (verify) "-verify" else ""
        val dir = File(root, "${System.currentTimeMillis()}-${UUID.randomUUID()}$batter$mode-boundary-$boundaryMeters")
        if (!dir.mkdirs()) throw IOException("Could not create a session folder")
        try {
            writeScoring(dir, SessionScoring(field.withNormalizedAngles(), revisions = mapOf(1 to field.withNormalizedAngles())))
        } catch (failure: IOException) {
            discardEmptySession(dir)
            throw failure
        }
        dir
    }

    fun nextClip(session: File, automatic: Boolean = false, delayMs: Int? = null, profile: BallProfile? = null, revision: Int? = null): File {
        require(delayMs == null || (automatic && delayMs > 0))
        val suffix = when {
            delayMs != null -> "-hit-$delayMs"
            automatic -> "-click"
            else -> ""
        }
        val ball = profile?.let { "-ball-${it.type.name}-${it.color.name}" }.orEmpty()
        val layout = revision?.let { "-field-$it" }.orEmpty()
        return File(session, "${System.currentTimeMillis()}-${UUID.randomUUID()}$layout$ball$suffix.mp4")
    }

    fun hasRoom(): Boolean = root.usableSpace >= 64L * 1024 * 1024

    @Volatile var activeSession: File? = null
    private val File.marker get() = File(parentFile, "$name.removed")
    private fun File.delivery() = if (isFile && name.endsWith(".mp4.removed"))
        File(parentFile, nameWithoutExtension) else this

    fun clips(session: File): List<File> = synchronized(lock) {
        session.listFiles().orEmpty().filter {
            it.isFile && (it.name.endsWith(".mp4.removed") || (it.extension == "mp4" && it.length() > 0))
        }.map { it.delivery() }.distinct().sortedBy { it.name }
    }

    // A score-only delivery uses the existing retained-score format. No synthetic video or prediction.
    internal fun recoverMiss(entry: PracticeSession, position: Int): File? = synchronized(lock) {
        val dir = entry.directory ?: return null
        if (dir.parentFile != root || dir == activeSession || FieldTestStore.exists(dir) ||
            dir.extraMisses() == 0 || position !in 0..entry.clips.size ||
            clips(dir).filterNot { it.isExcluded() } != entry.clips) return null
        fun timestamp(i: Int) = entry.clips.getOrNull(i)?.name?.substringBefore('-')?.toLongOrNull()
        val left = timestamp(position-1)
        val right = timestamp(position)
        val time = when {
            left != null && right != null -> left + (right - left) / 2
            right != null -> right - 1
            left != null -> left + 1
            else -> dir.name.substringBefore('-').toLongOrNull() ?: return null
        }
        // Use the preceding field snapshot, or the first known layout for a miss at the start.
        val adjacent = entry.clips.getOrNull(position - 1) ?: entry.clips.getOrNull(position)
        val revision = adjacent?.fieldRevision() ?: entry.scoring.revisions.keys.minOrNull()
        val layout = revision?.let { "-field-$it" }.orEmpty()
        val suffix = "${UUID.randomUUID()}$layout-scoreonly.mp4"
        val prefix = if (left != null && right != null && right - left in 0L..1L) {
            // Millisecond timestamps have no midpoint after repeated insertions. Sort a
            // fractional key just before the right clip instead of relying on UUID luck.
            val lower = if (left == right) entry.clips[position - 1].name.substringAfter('-') else ""
            val upper = entry.clips[position].name.substringAfter('-')
            val rank = betweenKeys(lower, upper) ?: return null
            "$right-$rank-"
        } else "$time-"
        val file = File(dir, prefix + suffix)
        if (entry.clips.count { it.name < file.name } != position) return null
        if (!runCatching { file.marker.createNewFile() }.getOrDefault(false)) return null
        if (!dir.adjustMisses(-1)) {
            file.marker.delete()
            return null
        }
        file
    }

    private fun betweenKeys(lower: String, upper: String): String? {
        // Printable ASCII before UUIDs, excluding path separators and metadata delimiters.
        val alphabet = "!#$%&()+,0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz~"
        val prefix = StringBuilder()
        var bounded = true
        while (prefix.length < 120) {
            val i = prefix.length
            val lo = lower.getOrNull(i) ?: Char.MIN_VALUE
            val hi = if (bounded) upper.getOrNull(i) ?: return null else Char.MAX_VALUE
            val options = alphabet.filter { it > lo && it < hi }
            if (options.isNotEmpty()) return prefix.append(options[options.length / 2]).toString()
            val next = if (lo == Char.MIN_VALUE) alphabet.first() else lo
            if (next > hi) return null
            prefix.append(next)
            if (next < hi) bounded = false
        }
        return null
    }

    fun deleteVideos(entry: PracticeSession, indices: Set<Int>): Int = synchronized(lock) {
        val dir = entry.clips.firstOrNull()?.parentFile ?: return 0
        if (dir.parentFile != root || activeSession == dir || clips(dir).filterNot { it.isExcluded() } != entry.clips) return 0
        indices.count { index ->
            val file = entry.clips.getOrNull(index) ?: return@count false
            if (!file.isFile || file.isFavourite()) return@count false
            try {
                // Publish first. A crash between these operations still leaves one playable delivery.
                val created = file.marker.createNewFile()
                if (!created && !file.marker.isFile) return@count false
                file.delete().also { deleted ->
                    if (deleted) file.swingAnchor.delete() else if (created) file.marker.delete()
                }
            } catch (_: IOException) { false }
        }
    }

    /** A display name never changes a directory, video path or the chronological sort key. */
    fun renameSession(session: PracticeSession, name: String): Boolean = synchronized(lock) {
        val dir = session.directory ?: return false
        if (dir.parentFile != root || !dir.isDirectory || dir == activeSession ||
            dir.name.substringBefore('-').toLongOrNull() == null) return false
        val title = name.trim()
        if (title.length > 60 || title.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }) return false
        val target = File(dir, TITLE_FILE)
        if (title.isEmpty()) return !target.exists() || target.delete()
        val tmp = File(dir, TITLE_TEMP)
        try {
            tmp.writeText(title)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE)
            true
        } catch (_: IOException) {
            tmp.delete()
            false
        }
    }

    private fun File.sessionTitle(): String? = try {
        val file = File(this, TITLE_FILE)
        if (file.length() in 1..240) file.readText().trim().takeIf { it.isNotEmpty() } else null
    } catch (_: IOException) { null }

    fun sessions(): List<PracticeSession> = synchronized(lock) {
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.getDefault())
        root.listFiles().orEmpty().sortedByDescending { it.name }.mapNotNull { dir ->
            val start = dir.name.substringBefore('-').toLongOrNull() ?: return@mapNotNull null
            val files = clips(dir)
            if (files.isEmpty() && !dir.diagnostics.isDirectory && !FieldTestStore.exists(dir) && dir.extraMisses() == 0) return@mapNotNull null
            val (hidden, included) = files.partition { it.isExcluded() }
            PracticeSession(dir.sessionTitle() ?: format.format(Date(start)), included, dir).apply {
                excluded = hidden
                readScoringOrNull(dir)?.let { scoring = it }
            }
        }
    }

    fun saveField(entry: PracticeSession, field: List<FieldPosition>): Boolean {
        if (!validField(field, entry.boundaryMeters ?: DEFAULT_BOUNDARY_METERS)) return false
        return updateScoring(entry) { it.changingField(field.withNormalizedAngles()) }
    }

    fun liveSettings(dir: File): SessionScoring? = synchronized(lock) {
        if (dir.parentFile != root || !dir.isDirectory) null else readScoringOrNull(dir)
    }

    fun changeLiveField(dir: File, positions: List<FieldPosition>): Int? {
        // The first ball may not yet exist.
        val entry = PracticeSession("", listOf(File(dir, "next")))
        if (!saveField(entry, positions)) return null
        return entry.scoring.revisions.keys.maxOrNull()
    }

    fun setCall(entry: PracticeSession, index: Int, call: BallCall?): Boolean {
        val clip = entry.clips.getOrNull(index) ?: return false
        if (clip.parentFile?.verificationMode == true) return false
        return updateScoring(entry) { current ->
            if (!clip.isFile && !clip.marker.isFile) return@updateScoring null
            val calls = if (call == null) current.calls - clip.name else current.calls + (clip.name to call)
            current.copy(calls = calls)
        }
    }

    fun saveShot(entry: PracticeSession, index: Int, shot: Shot?, useCurrentField: Boolean = false,
                 previewField: List<FieldPosition>? = null): Boolean {
        val clip = entry.clips.getOrNull(index) ?: return false
        if (shot != null && !shot.isValid()) return false
        return updateScoring(entry) { current ->
            if ((!clip.isFile || clip.length() == 0L) && !clip.marker.isFile) return@updateScoring null
            val call = current.calls[clip.name]
            if (shot != null && (call == BallCall.WIDE || call == BallCall.HEIGHT && shot.wicket)) return@updateScoring null
            val prior = current.edits[clip.name]
            val withoutRuns = if (prior?.runs != null) current.withEdits(clip.name, prior.copy(runs = null)) else current
            if (shot == null) return@updateScoring withoutRuns.copy(
                shots = current.shots - clip.name, estimated = current.estimated - clip.name,
                cleared = current.cleared + clip.name)
            val normalized = shot.copy(angle = normalizeAngle(shot.angle))
            val layout = previewField ?: if (useCurrentField) current.field else current.atMark(clip)
            if (!validField(layout, entry.boundaryMeters ?: DEFAULT_BOUNDARY_METERS)) return@updateScoring null
            val outcome = evaluateShot(normalized, layout, entry.boundaryMeters ?: DEFAULT_BOUNDARY_METERS)
            val reviewed = ScoredShot(normalized, layout, outcome)
            // A manual score becomes the new baseline. Retire a conflicting flight override
            // so it cannot silently replace the user's latest choice after a restart.
            val reconciled = if (prior?.flight != null && prior.flight != shot.flightLabel)
                current.withEdits(clip.name, prior.copy(flight = null, runs = null)) else withoutRuns
            reconciled.copy(shots = current.shots + (clip.name to reviewed),
                estimated = current.estimated - clip.name, cleared = current.cleared - clip.name)
        }
    }

    private fun SessionScoring.withEdits(key: String, value: ShotEdits) =
        copy(edits = if (value == ShotEdits()) edits - key else edits + (key to value))

    internal fun saveEdits(entry: PracticeSession, index: Int, edits: ShotEdits): Boolean {
        val clip = entry.clips.getOrNull(index) ?: return false
        if (!edits.valid()) return false
        return updateScoring(entry) { current ->
            if (!clip.isFile && !clip.marker.isFile) return@updateScoring null
            if (edits.runs != null && (clip.parentFile?.verificationMode == true ||
                current.shots[clip.name]?.outcome?.result == "W" || current.calls[clip.name] == BallCall.WIDE &&
                edits.runs != current.edits[clip.name]?.runs)) return@updateScoring null
            current.withEdits(clip.name, edits)
        }
    }

    internal fun snapshot(clip: File): SessionScoring? = synchronized(lock) {
        val dir = clip.parentFile ?: return null
        if (dir.parentFile != root || (!clip.isFile && !clip.marker.isFile)) return null
        readScoringOrNull(dir)
    }

    /** Re-read under the session lock so a late result never replaces a human edit or clear. */
    internal fun recordAnalysis(clip: File, analysis: ClipAnalysis, refresh: Boolean = false): Boolean {
        val entry = PracticeSession("", listOf(clip))
        return updateScoring(entry) { current ->
            val key = clip.name
            if (!clip.isFile) return@updateScoring null
            val old = current.analyses[key]
            if (refresh) {
                // A replay of a practice video cannot rewrite match predictions or field-test records.
                val dir = clip.parentFile ?: return@updateScoring null
                if (!dir.refreshAllowed) return@updateScoring null
                // Keep an earlier usable observation if decoding/inference or tracking regressed.
                // Keep the entire observation together: poses, event and path share the same timebase.
                if (old != null && (old.shot != null && analysis.shot == null ||
                    old.poses.isNotEmpty() && analysis.poses.isEmpty() ||
                    old.technique != null && analysis.technique == null ||
                    old.deflectionMs != null && analysis.deflectionMs == null && analysis.shot == null ||
                    old.ball.isNotEmpty() && analysis.ball.isEmpty() && analysis.shot == null))
                    return@updateScoring null
            } else if (old != null) {
                if (old.technique?.needsRefresh == false) {
                    if (old.frameAspect != null || analysis.frameAspect == null) return@updateScoring null
                    val enriched = old.copy(frameAspect = analysis.frameAspect)
                    return@updateScoring current.copy(analyses = current.analyses + (key to enriched))
                }
                if (analysis.technique?.needsRefresh != false) return@updateScoring null
                // Enrich legacy analysis without re-scoring or changing the original tracks.
                val enriched = old.copy(technique = analysis.technique, poses = analysis.poses, frameAspect = analysis.frameAspect ?: old.frameAspect)
                return@updateScoring current.copy(analyses = current.analyses + (key to enriched))
            }
            val measured = current.copy(analyses = current.analyses + (key to analysis))
            val shot = analysis.shot
            val replaceEstimate = refresh && key in current.estimated
            if (shot == null || !shot.isValid() || shot.wicket || key in current.shots && !replaceEstimate ||
                key in current.cleared || current.edits[key]?.name == "No shot") {
                return@updateScoring measured
            }
            val layout = current.shots[key]?.field ?: current.atMark(clip)
            val outcome = evaluateShot(shot, layout, entry.boundaryMeters ?: DEFAULT_BOUNDARY_METERS)
            measured.copy(shots = current.shots + (key to ScoredShot(shot, layout, outcome)),
                estimated = current.estimated + key)
        }
    }

    private fun updateScoring(
        entry: PracticeSession,
        change: (SessionScoring) -> SessionScoring?
    ): Boolean = synchronized(lock) {
        val dir = entry.clips.firstOrNull()?.parentFile ?: return false
        if (dir.parentFile != root || !dir.isDirectory) return false
        val current = readScoringOrNull(dir) ?: return false
        val updated = change(current) ?: return false
        try {
            writeScoring(dir, updated)
        } catch (_: IOException) {
            return false
        }
        entry.scoring = updated
        true
    }

    // Optimistic undo touches only the ball just edited. Preserve unrelated background writes.
    internal fun undoBall(entry: PracticeSession, index: Int, before: SessionScoring, after: SessionScoring): Boolean {
        val clip = entry.clips.getOrNull(index) ?: return false
        val key = clip.name
        fun <T> Map<String,T>.restore(prior: Map<String,T>) =
            if (key in prior) this + (key to prior.getValue(key)) else this - key
        fun Set<String>.restore(prior: Set<String>) = if (key in prior) this + key else this - key
        return updateScoring(entry) { state ->
            if (state.shots[key] != after.shots[key] || state.calls[key] != after.calls[key] ||
                state.edits[key] != after.edits[key] || (key in state.cleared) != (key in after.cleared) ||
                (key in state.estimated) != (key in after.estimated)) return@updateScoring null
            state.copy(shots = state.shots.restore(before.shots), calls = state.calls.restore(before.calls),
                estimated = state.estimated.restore(before.estimated), cleared = state.cleared.restore(before.cleared),
                edits = state.edits.restore(before.edits))
        }
    }

    fun delete(entry: PracticeSession): Boolean = synchronized(lock) {
        val dir = entry.directory ?: return false
        if (dir.parentFile != root || activeSession == dir || !containsOnly(dir, entry.clips + entry.excluded)) return false
        removeDirectory(dir)
    }

    fun discardEmptySession(dir: File): Boolean = synchronized(lock) {
        if (dir.parentFile != root || activeSession == dir || dir.diagnostics.isDirectory || FieldTestStore.exists(dir) || dir.extraMisses() > 0 || !containsOnly(dir, emptyList())) return false
        removeDirectory(dir)
    }

    private fun containsOnly(dir: File, clips: List<File>): Boolean =
        dir.listFiles()?.filterNot { it == dir.diagnostics && it.isDirectory || it.isFile && (it.name in metadataFiles ||
            it.name.endsWith(".mp4.excluded") || it.name.endsWith(".mp4.favourite") ||
            it.name.endsWith("-swing.mp4.anchor")) }?.map { it.delivery() }?.toSet() == clips.toSet()

    private fun removeDirectory(dir: File): Boolean {
        // Rename first so the library never displays a half-deleted session.
        val trash = File(root, ".deleting-${dir.name}")
        if (!dir.renameTo(trash)) return false
        trash.deleteRecursively() // Cold-start cleanup retries if interrupted.
        return true
    }

    fun initialize(): Unit = synchronized(lock) {
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Cannot access private storage")
        // A recreated Activity can overlap the previous Activity's last mux. Only clean at cold start.
        if (root in cleanedRoots) return@synchronized
        root.listFiles().orEmpty().filter { it.isDirectory }.forEach { dir ->
            if (dir.name.startsWith(".deleting-")) {
                dir.deleteRecursively()
                return@forEach
            }
            dir.listFiles().orEmpty().filter {
                (it.name.startsWith(".pending-") && it.name.endsWith(".mp4.tmp")) ||
                    (it.isFile && it.name.endsWith("-swing.mp4.anchor") && !File(dir, it.nameWithoutExtension).isFile) ||
                    (it.isFile && (it.name in temporaryMetadata || (it.extension == "mp4" && it.length() == 0L)))
            }.forEach { it.delete() }
            dir.diagnostics.listFiles().orEmpty().filter {
                it.name.startsWith(".pending-") && it.name.endsWith(".mp4.tmp")
            }.forEach { it.delete() }
            discardEmptySession(dir)
        }
        cleanedRoots.add(root)
    }

    private fun readScoringOrNull(dir: File): SessionScoring? = try {
        readScoring(dir)
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun readScoring(dir: File): SessionScoring {
        val boundary = dir.recordedBoundary() ?: DEFAULT_BOUNDARY_METERS
        val fallback = defaultField(boundary)
        val data = Properties()
        val file = File(dir, SCORE_FILE)
        if (file.exists()) file.inputStream().use { data.load(it) }
        val field = data.getProperty("field")?.let { decodeField(it, boundary) } ?: fallback
        val shots = data.stringPropertyNames().mapNotNull { key ->
            if (!key.startsWith(SHOT_PREFIX)) return@mapNotNull null
            val value = decodeShot(data.getProperty(key), boundary) ?: return@mapNotNull null
            key.removePrefix(SHOT_PREFIX) to value
        }.toMap()
        fun names(prefix: String) = data.stringPropertyNames().filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix) }.toSet()
        val analyses = names("vision.").mapNotNull { key ->
            AnalysisCodec.decode(data.getProperty("vision.$key"))?.let { key to it }
        }.toMap()
        val revisions = names("layout.").mapNotNull { key ->
            val id = key.toIntOrNull() ?: return@mapNotNull null
            decodeField(data.getProperty("layout.$key"), boundary)?.let { id to it }
        }.toMap()
        val edits = names("review.").mapNotNull { key ->
            ShotEdits.decode(data.getProperty("review.$key"))?.let { key to it }
        }.toMap()
        val calls = names("call.").mapNotNull { key ->
            BallCall.entries.firstOrNull { it.code == data.getProperty("call.$key") }?.let { key to it }
        }.toMap()
        return SessionScoring(field, shots, analyses, names("estimate.").intersect(shots.keys), names("cleared."), revisions, edits, calls)
    }

    private fun writeScoring(dir: File, scoring: SessionScoring) {
        val data = Properties()
        data.setProperty("field", encodeField(scoring.field))
        scoring.revisions.forEach { (id, positions) -> data.setProperty("layout.$id", encodeField(positions)) }
        for ((clip, scored) in scoring.shots) {
            val shot = scored.shot
            val fields = listOf(shot.angle, shot.distance, shot.aerial, shot.wicket,
                scored.outcome.result, scored.outcome.rule.name).joinToString(",")
            data.setProperty(SHOT_PREFIX + clip, "$fields|${encodeField(scored.field)}")
        }
        scoring.analyses.forEach { (key, value) -> data.setProperty("vision.$key", AnalysisCodec.encode(value)) }
        scoring.edits.forEach { (key, value) -> data.setProperty("review.$key", value.encode()) }
        scoring.calls.forEach { (key, call) -> data.setProperty("call.$key", call.code) }
        scoring.estimated.forEach { data.setProperty("estimate.$it", "1") }
        scoring.cleared.forEach { data.setProperty("cleared.$it", "1") }
        val staging = File(dir, SCORE_TEMP_FILE)
        try {
            FileOutputStream(staging).use {
                data.store(it, null)
                it.fd.sync()
            }
            Files.move(staging.toPath(), File(dir, SCORE_FILE).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            staging.delete()
        }
    }

    private fun encodeField(field: List<FieldPosition>): String =
        field.joinToString(";") { "${it.angle},${it.distance}" }

    private fun decodeField(value: String, boundary: Int): List<FieldPosition>? {
        if (value.isEmpty()) return emptyList()
        val field = value.split(';').map { position ->
            val parts = position.split(',')
            if (parts.size != 2) return null
            val angle = parts[0].toDoubleOrNull() ?: return null
            val distance = parts[1].toDoubleOrNull() ?: return null
            FieldPosition(angle, distance)
        }
        return field.takeIf { validField(it, boundary) }
    }

    private fun decodeShot(value: String, boundary: Int): ScoredShot? {
        val parts = value.split('|', limit = 2)
        if (parts.size != 2) return null
        val fields = parts[0].split(',')
        if (fields.size != 6) return null
        val angle = fields[0].toDoubleOrNull() ?: return null
        val distance = fields[1].toDoubleOrNull() ?: return null
        val aerial = fields[2].toBooleanStrictOrNull() ?: return null
        val wicket = fields[3].toBooleanStrictOrNull() ?: return null
        val shot = Shot(angle, distance, aerial, wicket).takeIf { it.isValid() } ?: return null
        val result = fields[4].takeIf { it in results } ?: return null
        val rule = ShotRule.entries.firstOrNull { it.name == fields[5] } ?: return null
        val field = decodeField(parts[1], boundary) ?: return null
        return ScoredShot(shot, field, ShotOutcome(result, rule))
    }

    private companion object {
        const val SCORE_FILE = "scoring.properties"
        const val SCORE_TEMP_FILE = "scoring.properties.new"
        const val SHOT_PREFIX = "shot."
        const val TITLE_FILE = "name.txt"
        const val TITLE_TEMP = "name.txt.new"
        val temporaryMetadata = setOf(TITLE_TEMP, "setup.properties.new", "misses.txt.new", "drill-goals.properties.new", FieldTestStore.TEMP, "calibration.properties.new", SCORE_TEMP_FILE, "wicket.txt.new", "${MatchLedger.FILE}.new")
        val metadataFiles = temporaryMetadata + setOf(TITLE_FILE, "setup.properties", "misses.txt", "drill-goals.properties", FieldTestStore.FILE, "calibration.properties", SCORE_FILE, "wicket.txt", MatchLedger.FILE)
        val results = setOf("W", "0", "1", "2", "3", "4", "6")
        val lock = Any()
        val cleanedRoots = mutableSetOf<File>()
    }
}

private fun List<FieldPosition>.withNormalizedAngles(): List<FieldPosition> =
    map { it.copy(angle = normalizeAngle(it.angle)) }

internal val Scorecard.overs get() = "${legalBalls / 6}.${legalBalls % 6}"

internal fun practiceTotals(sessions: List<PracticeSession>): Scorecard {
    val cards = sessions.filterNot { it.guest }.map { it.scorecard() }
    return Scorecard(cards.sumOf { it.runs }, cards.sumOf { it.wickets },
        cards.sumOf { it.scoredBalls }, cards.sumOf { it.totalBalls },
        cards.sumOf { it.fours }, cards.sumOf { it.sixes }, cards.sumOf { it.wides }, cards.sumOf { it.heightNoBalls })
}
