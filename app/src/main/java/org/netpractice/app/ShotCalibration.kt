package org.netpractice.app

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

// Stable order: the drill number travels with the clip, even if analysis finishes later.
internal val calibrationShots = listOf("Drive", "Cut or pull", "Sweep", "Defensive block", "Leg glance", "Scoop")
internal val File.drillTarget: String? get() = nameWithoutExtension.substringAfter("-drill", "")
    .substringBefore('-').toIntOrNull()?.let { calibrationShots.getOrNull(it) }

private const val LABELS = "calibration.properties"
private fun File.properties() = Properties().also { p -> if (exists()) inputStream().use { p.load(it) } }
private fun File.save(p: Properties) {
    val staging = File(parentFile, "$name.new")
    try {
        staging.outputStream().use { p.store(it, null); it.fd.sync() }
        Files.move(staging.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally { staging.delete() }
}
private fun SessionStore.targetFile(hand: BattingHand) = File(root, ".drill-${hand.name}")
internal fun SessionStore.calibrationTarget(hand: BattingHand): String? =
    runCatching { targetFile(hand).properties().getProperty("shot") }.getOrNull()?.takeIf { it in calibrationShots }

@Synchronized internal fun SessionStore.selectDrill(hand: BattingHand, shot: String?): Boolean = runCatching {
    require(shot == null || shot in calibrationShots)
    targetFile(hand).save(Properties().apply { if (shot != null) setProperty("shot", shot) })
}.isSuccess

// Each source clip contributes at most one example. Removing its session removes the entire record.
@Synchronized internal fun SessionStore.labelShot(clip: File, label: String?): Boolean = runCatching {
    val dir = requireNotNull(clip.parentFile)
    require(dir.battingHand != null && !dir.guestSession && !dir.verificationMode)
    val state = requireNotNull(snapshot(clip))
    val index = File(dir, LABELS)
    val data = index.properties()
    if (label == null) data.remove(clip.name) else {
        require(label in calibrationShots)
        val motion = state.analyses[clip.name]?.technique?.strokeMotion
        // A human label belongs in the scorebook even if the pose was obscured.
        // Only a complete measured motion can be used as a recognition example.
        data.setProperty(clip.name, if (motion == null) label
            else "$label|${motion.atContact}|${motion.positions.joinToString(",")}")
    }
    index.save(data)
}.isSuccess

internal fun File.shotLabels(): Map<String,String> {
    if (guestSession || verificationMode || battingHand == null) return emptyMap()
    val data = runCatching { File(this,LABELS).properties() }.getOrNull() ?: return emptyMap()
    return data.stringPropertyNames().associateWith { data.getProperty(it).substringBefore('|') }
        .filterValues { it in calibrationShots }
}

internal data class CalibrationExample(val clip: File, val motion: StrokeMotion, val label: String)

internal fun SessionStore.examples(hand: BattingHand): List<CalibrationExample> =
    root.listFiles().orEmpty().asSequence().filter {
        it.battingHand == hand && !it.name.startsWith(".") && !it.guestSession && !it.verificationMode
    }.flatMap { dir ->
        val p = runCatching { File(dir, LABELS).properties() }.getOrNull() ?: return@flatMap emptySequence()
        p.stringPropertyNames().asSequence().mapNotNull { key ->
            runCatching {
                require(key.endsWith(".mp4") && '/' !in key)
                val clip = File(dir, key)
                require(clip.isFile || File(dir, "$key.removed").isFile)
                val fields = p.getProperty(key).split('|')
                if (fields.size != 3) return@mapNotNull null
                val (label, contact, points) = fields
                require(label in calibrationShots)
                CalibrationExample(clip, StrokeMotion(contact.toBooleanStrict(), points.split(',').map { it.toFloat() }), label)
            }.getOrNull()
        }
    }.toList()

internal fun personalPrediction(clip: File, motion: StrokeMotion): String? {
    val dir = clip.parentFile ?: return null
    if (dir.guestSession) return null
    val hand = dir.battingHand ?: return null
    val store = SessionStore(dir.parentFile ?: return null)
    return learnedStrokeFromMotion(motion, store.examples(hand).filter { it.clip != clip }.map { it.motion to it.label })
}

internal fun PracticeSession.personalReport(index: Int): TechniqueReport? {
    val report = analysis(index)?.technique ?: return null
    val clip = clips[index]
    val dir = clip.parentFile ?: return report
    if (guest || hand == null) return report
    val label = if (dir.verificationMode) {
        val entry = MatchLedger.records(dir)[clip.name] ?: return report
        entry.suggestedStroke?.takeUnless { it == entry.rawStroke }
    } else report.strokeMotion?.let { personalPrediction(clip, it) }
    return if (label == null) report else report.copy(
        stroke = "Possible ${label.lowercase(java.util.Locale.ROOT)}",
        evidence = "Personal estimate from labelled examples. Contact is not confirmed by a motion match. Original estimate · ${report.displayStroke}."
    )
}

/** One profile read per hand for the entire analysis page, independent of delivery count. */
internal class CalibrationSummary(private val store: SessionStore) {
    private val byHand = mutableMapOf<BattingHand, Map<File, CalibrationExample>>()
    private fun profile(session: PracticeSession): Map<File, CalibrationExample> {
        if (session.guest || session.clips.firstOrNull()?.parentFile?.verificationMode == true) return emptyMap()
        val hand = session.hand ?: return emptyMap()
        return byHand.getOrPut(hand) { store.examples(hand).associateBy { it.clip } }
    }

    private val labels = mutableMapOf<File, Map<String,String>>()
    fun label(session: PracticeSession, index: Int): String? {
        val clip = session.clips[index]
        val dir = clip.parentFile ?: return null
        return labels.getOrPut(dir) { dir.shotLabels() }[clip.name]
    }

    fun estimate(session: PracticeSession, index: Int): String? {
        val report = session.analysis(index)?.technique ?: return null
        val motion = report.strokeMotion ?: return report.matchStroke()
        val clip = session.clips[index]
        val examples = profile(session).values.filter { it.clip != clip }.map { it.motion to it.label }
        return learnedStrokeFromMotion(motion, examples) ?: report.matchStroke()
    }
}
