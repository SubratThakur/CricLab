package org.netpractice.app

import java.io.File
import java.util.Properties
import java.util.UUID
import kotlin.math.abs

private const val EVALUATION_VERSION = "1"
internal const val UNGRADABLE_EVALUATION = "Cannot tell"
private const val REQUIRED_SESSIONS = 2
private const val REQUIRED_COMPARABLE = 12
private const val COVERAGE_TOLERANCE_PERCENT = 5
private const val MIN_GAIN_PERCENT = 10
private const val MIN_EXTRA_CORRECT = 2
private val evaluationLock = Any()

internal data class EvaluationBall(
    val clip: File, val original: String?, val candidate: String?, val actual: String? = null,
    val ungradable: Boolean = false, val excludedAfterLock: Boolean = false
)

internal data class EvaluationResult(val balls: List<EvaluationBall>) {
    private val labelled = balls.filter { it.actual != null && !it.excludedAfterLock }
    private val paired = labelled.filter { it.original != null && it.candidate != null }
    val sessions = balls.map { it.clip.parentFile }.distinct().size
    val labelledSessions = labelled.map { it.clip.parentFile }.distinct().size
    val count = labelled.size
    val reviewed = balls.count { it.actual != null || it.ungradable }
    val originalCoverage = labelled.count { it.original != null }
    val candidateCoverage = labelled.count { it.candidate != null }
    val originalCorrect = labelled.count { it.original == it.actual }
    val candidateCorrect = labelled.count { it.candidate == it.actual }
    val comparable = paired.size
    val originalComparableCorrect = paired.count { it.original == it.actual }
    val candidateComparableCorrect = paired.count { it.candidate == it.actual }

    // Require independent labels for each fixed delivery, matching coverage and improvement
    // on the intersection as well as across the full set.
    val rejection: String? get() {
        val gain = candidateComparableCorrect - originalComparableCorrect
        return when {
            balls.isEmpty() -> "The cohort is still waiting for later sessions."
            balls.any { it.excludedAfterLock } -> "A delivery was excluded after the cohort was fixed. Start a new evaluation."
            reviewed < balls.size -> "Finish the independent labels before adopting."
            labelledSessions < REQUIRED_SESSIONS -> "Label at least two later sessions."
            comparable < REQUIRED_COMPARABLE -> "At least 12 deliveries need predictions from both models."
            abs(originalCoverage - candidateCoverage) * 100 > count * COVERAGE_TOLERANCE_PERCENT ->
                "Model coverage must be within five percentage points."
            gain < MIN_EXTRA_CORRECT || gain * 100 < comparable * MIN_GAIN_PERCENT ||
                candidateCorrect <= originalCorrect ->
                "Require at least two more correct calls and a 10-point gain on shared predictions, with a gain across all labels."
            else -> null
        }
    }
}

private fun File.evaluationFile(hand: BattingHand) = File(this, ".shot-evaluation-${hand.name}")
private fun File.sessionStart() = name.substringBefore('-').toLongOrNull()
private fun Properties.lockedAt() = getProperty("lockedAt")?.toLongOrNull()
private fun Properties.generation() = getProperty("generation", "")

private fun Properties.frozenModel(prefix: String): List<Pair<StrokeMotion, String>> =
    stringPropertyNames().filter { it.startsWith("$prefix.") }.sorted().mapNotNull { key ->
        val fields = getProperty(key).split('|')
        if (fields.size != 3 || fields[0] !in calibrationShots) return@mapNotNull null
        runCatching {
            StrokeMotion(fields[1].toBooleanStrict(), fields[2].split(',').map { it.toFloat() }) to fields[0]
        }.getOrNull()
    }

private fun Properties.setModel(prefix: String, model: List<Pair<StrokeMotion, String>>) {
    keys.removeAll { (it as? String)?.startsWith("$prefix.") == true }
    model.forEachIndexed { i, (motion, label) ->
        setProperty("$prefix.$i", "$label|${motion.atContact}|${motion.positions.joinToString(",")}")
    }
}

private fun Properties.cohort(root: File): EvaluationResult {
    val balls = stringPropertyNames().filter { it.startsWith("ball.") }.sorted().mapNotNull { key ->
        val file = key.removePrefix("ball.").split('/', limit = 2)
        if (file.size != 2 || file[0].startsWith('.') || '/' in file[1] || !file[1].endsWith(".mp4")) return@mapNotNull null
        val clip = File(File(root, file[0]), file[1])
        val values = getProperty(key).split('|', limit = 3)
        if (values.size != 3) return@mapNotNull null
        EvaluationBall(clip, values[0].takeIf { it in matchStrokes }, values[1].takeIf { it in matchStrokes },
            values[2].takeIf { it in matchStrokes }, values[2] == UNGRADABLE_EVALUATION, clip.isExcluded())
    }
    return EvaluationResult(balls)
}

internal fun isHeldOutSession(dir: File): Boolean {
    val root = dir.parentFile ?: return false
    val hand = dir.battingHand ?: return false
    if (dir.guestSession || dir.verificationMode) return false
    val start = dir.sessionStart() ?: return false
    val data = runCatching { root.evaluationFile(hand).properties() }.getOrNull() ?: return false
    if (data.stringPropertyNames().any { it.startsWith("hold.${dir.name}.") }) return true
    val lockedAt = data.lockedAt() ?: return false
    // Prospective sessions cannot contribute before the two-session split is known.
    return data.getProperty("cohortReady") == null && start > lockedAt
}

internal fun File.mayLearnFrom(history: File): Boolean {
    if (guestSession) return this == history
    val hand = battingHand
    if (history.guestSession || history.battingHand != hand || history.parentFile != parentFile) return false
    if (hand == null) return true
    val root = parentFile ?: return false
    val data = runCatching { root.evaluationFile(hand).properties() }.getOrNull() ?: return false
    val started = history.sessionStart() ?: return false
    val resetAt = data.getProperty("resetAt")?.toLongOrNull()
    if (resetAt != null && started <= resetAt) return false
    val lockedAt = data.lockedAt()
    return lockedAt == null || data.getProperty("adopted") == "true" || started <= lockedAt
}

internal fun SessionStore.learningGeneration(hand: BattingHand): String =
    runCatching { root.evaluationFile(hand).properties().generation() }.getOrDefault("")

internal fun SessionStore.activeLearningModel(hand: BattingHand): List<Pair<StrokeMotion, String>>? {
    val data = runCatching { root.evaluationFile(hand).properties() }.getOrNull() ?: return emptyList()
    return when (data.getProperty("active")) {
        null -> null // Existing installations retain their previous behaviour until validation or reset.
        "approved" -> data.frozenModel("approved")
        else -> emptyList()
    }
}

internal data class EvaluationStatus(val started: Boolean, val adopted: Boolean, val result: EvaluationResult)

internal fun SessionStore.evaluationStatus(hand: BattingHand): EvaluationStatus = synchronized(evaluationLock) {
    val data = runCatching { root.evaluationFile(hand).properties() }.getOrElse { Properties() }
    EvaluationStatus(data.lockedAt() != null, data.getProperty("adopted") == "true", data.cohort(root))
}

internal fun SessionStore.lockEvaluation(hand: BattingHand, now: Long = System.currentTimeMillis()): Boolean =
    synchronized(evaluationLock) {
        runCatching {
            check(activeSession == null)
            val file = root.evaluationFile(hand)
            val data = file.properties()
            check(data.lockedAt() == null || data.getProperty("adopted") == "true")
            val candidate = examples(hand).filter { (it.clip.parentFile?.sessionStart() ?: Long.MAX_VALUE) <= now }
                .map { it.motion to it.label }
            check(candidate.size >= 3)
            data.setModel("candidate", candidate)
            data.keys.removeAll { (it as? String)?.startsWith("ball.") == true }
            data.remove("cohortReady")
            data.remove("adopted")
            data.setProperty("version", EVALUATION_VERSION)
            data.setProperty("lockedAt", now.toString())
            data.putIfAbsent("active", "original")
            file.save(data)
        }.isSuccess
    }

private fun SessionStore.laterSessions(hand: BattingHand, lockedAt: Long) = sessions().filter { session ->
    val dir = session.directory
    session.hand == hand && !session.guest && dir?.verificationMode == false &&
        dir != activeSession && (dir.sessionStart() ?: 0) > lockedAt
}.sortedBy { it.directory?.name }.take(REQUIRED_SESSIONS)

internal fun SessionStore.evaluationFilesNeedingAnalysis(hand: BattingHand): List<File> {
    val data = runCatching { root.evaluationFile(hand).properties() }.getOrNull() ?: return emptyList()
    if (data.getProperty("cohortReady") != null) return emptyList()
    val lockedAt = data.lockedAt() ?: return emptyList()
    val sessions = laterSessions(hand, lockedAt)
    if (sessions.size < REQUIRED_SESSIONS) return emptyList()
    return sessions.flatMap { session ->
        session.clips.filterIndexed { i, file -> file.isFile && session.rawAnalysis(i) == null }
    }
}

internal fun SessionStore.freezeEvaluation(hand: BattingHand, analysisAttempted: Boolean = false): Boolean = synchronized(evaluationLock) {
    runCatching {
        val file = root.evaluationFile(hand)
        val data = file.properties()
        val lockedAt = data.lockedAt() ?: return true
        if (data.getProperty("cohortReady") != null) return true
        check(data.getProperty("version") == EVALUATION_VERSION)
        val cohort = laterSessions(hand, lockedAt)
        if (cohort.size < REQUIRED_SESSIONS || (!analysisAttempted && cohort.any { session ->
                session.clips.indices.any { session.clips[it].isFile && session.rawAnalysis(it) == null }
            })) return true
        val model = data.frozenModel("candidate")
        // An existing approved model is the challenger baseline on subsequent evaluations.
        val approved = data.frozenModel("approved")
        cohort.forEach { session ->
            data.setProperty("hold.${session.directory?.name}.locked", "true")
            session.clips.forEachIndexed { index, clip ->
                val report = session.rawAnalysis(index)?.technique
                val original = report?.matchStroke()
                val motion = report?.strokeMotion
                val baseline = motion?.let { learnedStrokeFromMotion(it, approved) } ?: original
                val candidate = motion?.let { learnedStrokeFromMotion(it, model) } ?: original
                data.setProperty("ball.${clip.parentFile?.name}/${clip.name}", "${baseline.orEmpty()}|${candidate.orEmpty()}|")
            }
        }
        data.setProperty("cohortReady", "true")
        file.save(data)
    }.isSuccess
}

internal fun SessionStore.labelEvaluation(hand: BattingHand, clip: File, label: String): Boolean =
    synchronized(evaluationLock) {
        runCatching {
            check((label in matchStrokes || label == UNGRADABLE_EVALUATION) && clip.parentFile?.parentFile == root &&
                (clip.isFile || label == UNGRADABLE_EVALUATION) && !clip.isExcluded())
            val file = root.evaluationFile(hand)
            val data = file.properties()
            check(data.getProperty("adopted") != "true")
            val key = "ball.${clip.parentFile?.name}/${clip.name}"
            val existing = checkNotNull(data.getProperty(key))
            check(existing.substringAfterLast('|').isEmpty())
            data.setProperty(key, existing + label)
            file.save(data)
        }.isSuccess
    }

internal fun SessionStore.adoptEvaluation(hand: BattingHand): Boolean = synchronized(evaluationLock) {
    runCatching {
        val file = root.evaluationFile(hand)
        val data = file.properties()
        check(data.getProperty("version") == EVALUATION_VERSION && data.getProperty("adopted") != "true")
        check(data.cohort(root).rejection == null)
        data.setModel("approved", data.frozenModel("candidate"))
        data.setProperty("active", "approved")
        data.setProperty("adopted", "true")
        file.save(data)
    }.isSuccess
}

internal fun SessionStore.resetPersonalLearning(hand: BattingHand): Boolean = synchronized(evaluationLock) {
    runCatching {
        check(activeSession == null)
        val file = root.evaluationFile(hand)
        val data = file.properties()
        data.keys.removeAll { (it as? String)?.startsWith("hold.") != true }
        data.setProperty("active", "original")
        data.setProperty("generation", UUID.randomUUID().toString())
        data.setProperty("resetAt", System.currentTimeMillis().toString())
        file.save(data)
    }.isSuccess
}

internal fun SessionStore.closeEvaluation(hand: BattingHand): Boolean = synchronized(evaluationLock) {
    runCatching {
        val file = root.evaluationFile(hand)
        val data = file.properties()
        check(data.lockedAt() != null)
        val cohort = data.cohort(root)
        // Retire prospective recordings too if the evaluation is ended early.
        laterSessions(hand, data.lockedAt() ?: error("Evaluation not started")).forEach {
            data.setProperty("hold.${it.directory?.name}.locked", "true")
        }
        cohort.balls.mapNotNull { it.clip.parentFile?.name }.distinct().forEach {
            data.setProperty("hold.$it.locked", "true")
        }
        data.keys.removeAll { (it as? String)?.let { key ->
            key.startsWith("candidate.") || key.startsWith("ball.") || key in
                listOf("lockedAt", "cohortReady", "adopted")
        } == true }
        file.save(data)
    }.isSuccess
}
