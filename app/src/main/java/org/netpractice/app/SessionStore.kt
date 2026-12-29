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

    internal fun analysis(index: Int): ClipAnalysis? = scoring.analyses[clips[index].name]
    internal fun call(index: Int) = scoring.calls[clips[index].name]
    fun isEstimated(index: Int): Boolean = clips[index].name in scoring.estimated && shot(index) != null
    fun shot(index: Int): Shot? = storedShot(index)?.shot
    fun result(index: Int): String? = outcome(index)?.result
    fun outcome(index: Int): ShotOutcome? = storedShot(index)?.outcome
    internal fun displayResult(index: Int): String? = when (call(index)) {
        BallCall.WIDE -> "WD"
        BallCall.HEIGHT -> result(index)?.let { "NBH+$it" } ?: "NBH"
        null -> result(index)
    }
    fun shotField(index: Int): List<FieldPosition>? = storedShot(index)?.field

    fun deliveryField(index: Int) = scoring.atMark(clips[index])
    fun scorecard(): Scorecard {
        val state = scoring
        val results = clips.indices.mapNotNull { storedShot(it, state)?.outcome?.result }
        val calls = clips.mapNotNull { state.calls[it.name] }
        return Scorecard(
            runs = results.sumOf { it.toIntOrNull() ?: 0 },
            wickets = results.count { it == "W" },
            scoredBalls = clips.indices.count { clips[it].name in state.calls || storedShot(it, state) != null },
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
        storedShot(index, scoring, flight)?.outcome

    private fun storedShot(index: Int, state: SessionScoring = scoring,
                           flight: String? = state.edits[clips[index].name]?.flight): ScoredShot? {
        val saved = state.shots[clips[index].name] ?: return null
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
        val drill = session.battingHand?.takeUnless { session.guestSession || session.verificationMode }
            ?.let { calibrationTarget(it) }?.let { "-drill${calibrationShots.indexOf(it)}" }.orEmpty()
        val layout = revision?.let { "-field-$it" }.orEmpty()
        return File(session, "${System.currentTimeMillis()}-${UUID.randomUUID()}$drill$layout$ball$suffix.mp4")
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

    fun deleteVideos(entry: PracticeSession, indices: Set<Int>): Int = synchronized(lock) {
        val dir = entry.clips.firstOrNull()?.parentFile ?: return 0
        if (dir.parentFile != root || activeSession == dir || clips(dir) != entry.clips) return 0
        indices.count { index ->
            val file = entry.clips.getOrNull(index) ?: return@count false
            if (!file.isFile) return@count false
            try {
                // Publish first. A crash between these operations still leaves one playable delivery.
                val created = file.marker.createNewFile()
                if (!created && !file.marker.isFile) return@count false
                file.delete().also { if (!it && created) file.marker.delete() }
            } catch (_: IOException) { false }
        }
    }

    fun sessions(): List<PracticeSession> = synchronized(lock) {
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.getDefault())
        root.listFiles().orEmpty().sortedByDescending { it.name }.mapNotNull { dir ->
            val start = dir.name.substringBefore('-').toLongOrNull() ?: return@mapNotNull null
            val files = clips(dir)
            if (files.isEmpty() && !FieldTestStore.exists(dir)) return@mapNotNull null
            PracticeSession(format.format(Date(start)), files, dir).apply {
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
            if (shot == null) return@updateScoring current.copy(
                shots = current.shots - clip.name, estimated = current.estimated - clip.name,
                cleared = current.cleared + clip.name)
            val normalized = shot.copy(angle = normalizeAngle(shot.angle))
            val layout = previewField ?: if (useCurrentField) current.field else current.atMark(clip)
            if (!validField(layout, entry.boundaryMeters ?: DEFAULT_BOUNDARY_METERS)) return@updateScoring null
            val outcome = evaluateShot(normalized, layout, entry.boundaryMeters ?: DEFAULT_BOUNDARY_METERS)
            val reviewed = ScoredShot(normalized, layout, outcome)
            // A manual score becomes the new baseline. Retire a conflicting flight override
            // so it cannot silently replace the user's latest choice after a restart.
            val prior = current.edits[clip.name]
            val reconciled = if (prior?.flight != null && prior.flight != shot.flightLabel)
                current.withEdits(clip.name, prior.copy(flight = null)) else current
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
            if (clip.name !in current.analyses || (!clip.isFile && !clip.marker.isFile)) return@updateScoring null
            current.withEdits(clip.name, edits)
        }
    }

    internal fun snapshot(clip: File): SessionScoring? = synchronized(lock) {
        val dir = clip.parentFile ?: return null
        if (dir.parentFile != root || (!clip.isFile && !clip.marker.isFile)) return null
        readScoringOrNull(dir)
    }

    /** Re-read under the session lock so a late result never replaces a human edit or clear. */
    internal fun recordAnalysis(clip: File, analysis: ClipAnalysis): Boolean {
        val entry = PracticeSession("", listOf(clip))
        return updateScoring(entry) { current ->
            val key = clip.name
            if (!clip.isFile) return@updateScoring null
            val old = current.analyses[key]
            if (old != null) {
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
            if (shot == null || !shot.isValid() || key in current.shots || key in current.cleared) {
                return@updateScoring measured
            }
            val layout = current.atMark(clip)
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

    fun delete(entry: PracticeSession): Boolean = synchronized(lock) {
        val dir = entry.directory ?: return false
        if (dir.parentFile != root || activeSession == dir || !containsOnly(dir, entry.clips)) return false
        removeDirectory(dir)
    }

    fun discardEmptySession(dir: File): Boolean = synchronized(lock) {
        if (dir.parentFile != root || activeSession == dir || FieldTestStore.exists(dir) || !containsOnly(dir, emptyList())) return false
        removeDirectory(dir)
    }

    private fun containsOnly(dir: File, clips: List<File>): Boolean =
        dir.listFiles()?.filterNot { it.isFile && it.name in metadataFiles }?.map { it.delivery() }?.toSet() == clips.toSet()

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
                    (it.isFile && (it.name in temporaryMetadata || (it.extension == "mp4" && it.length() == 0L)))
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
        val temporaryMetadata = setOf(FieldTestStore.TEMP, "calibration.properties.new", SCORE_TEMP_FILE, "wicket.txt.new", "${MatchLedger.FILE}.new")
        val metadataFiles = temporaryMetadata + setOf(FieldTestStore.FILE, "calibration.properties", SCORE_FILE, "wicket.txt", MatchLedger.FILE)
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
