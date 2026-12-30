package org.netpractice.app

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

internal val matchOutcomes = linkedMapOf("0" to "Dot ball", "1" to "1 run", "2" to "2 runs",
    "3" to "3 runs", "4" to "4 runs", "5" to "5 runs", "6" to "6 runs", "W" to "Wicket",
    "WD" to "Wide", "NB" to "No ball", "NBH" to "Height no-ball", "B" to "Byes", "LB" to "Leg byes")
internal val File.verificationMode get() = name.contains("-verify-boundary-")

// Compare both recognizers at the family level. A pose-only drive has no direction.
internal val matchStrokes = listOf("Drive", "Cut or pull", "Sweep", "Defensive block",
    "Leg glance", "Scoop", "Other", "No shot")
internal fun TechniqueReport.matchStroke(): String? =
    when (stroke?.removePrefix("Possible ") ?: posePattern) {
        "straight drive", "angled drive", "lofted drive", "drive" -> "Drive"
        "cut or pull" -> "Cut or pull"
        "sweep" -> "Sweep"
        "defensive block" -> "Defensive block"
        "leg glance" -> "Leg glance"
        "scoop" -> "Scoop"
        else -> null
    }

internal data class MatchEntry(
    val context: String, val raw: String?, val suggestion: String?, val actual: String? = null,
    val rawStroke: String? = null, val suggestedStroke: String? = null, val actualStroke: String? = null,
    val personalStroke: String? = null, val delivery: MatchDelivery? = null, val prior: MatchFeedback? = null
) {
    val feedback get() = MatchFeedback(actual, delivery, actualStroke)
}

internal data class MatchFeedback(val actual: String?, val delivery: MatchDelivery?, val stroke: String?)


/** Store exactly what was displayed, separately from the virtual score and any later edits.
 * The ledger lives inside the session so deleting a session forgets its examples. */
internal object MatchLedger {
    const val FILE = "verification.properties"
    private const val REFERENCE = "independent.total"
    private data class Ledger(val entries: Map<String,MatchEntry> = emptyMap(), val reference: IndependentScore? = null)

    private fun read(dir: File): Ledger {
        val file = File(dir,FILE)
        if (!file.isFile) return Ledger()
        val p = Properties()
        file.inputStream().use { p.load(it) }
        val reference = p.getProperty(REFERENCE)?.let { IndependentScore.decode(it) }
        val entries = (p.stringPropertyNames() - REFERENCE).associateWith { key ->
            val parts = p.getProperty(key).split('|')
            // Preserve abstentions and partial older outcomes. Rewriting never guesses extra runs.
            require(parts.size in setOf(4, 7, 8, 9, 12))
            fun value(i: Int) = parts.getOrNull(i)?.ifEmpty { null }
            fun outcome(i: Int) = value(i)?.also { require(it in matchOutcomes) }
            fun stroke(i: Int) = value(i)?.also { require(it in matchStrokes) }
            fun feedback(actual: Int, detail: Int, label: Int): MatchFeedback {
                val delivery = value(detail)?.let { MatchDelivery.decode(it) }
                if (delivery == null) outcome(actual) else require(value(actual) == delivery.primary)
                return MatchFeedback(value(actual),delivery,stroke(label))
            }
            val now = feedback(3,8,6)
            val prior = if (parts.size == 12) feedback(9,10,11) else null
            MatchEntry(parts[0],outcome(1),outcome(2),now.actual,stroke(4),stroke(5),now.stroke,stroke(7),now.delivery,prior)
        }
        return Ledger(entries,reference)
    }

    private fun write(dir: File, data: Ledger) {
        val p = Properties()
        data.reference?.let { p.setProperty(REFERENCE,it.encode()) }
        data.entries.forEach { (k,v) ->
            val parts = mutableListOf(v.context,v.raw,v.suggestion,v.actual,v.rawStroke,
                v.suggestedStroke,v.actualStroke,v.personalStroke,v.delivery?.encode())
            v.prior?.let { parts.addAll(listOf(it.actual,it.delivery?.encode(),it.stroke)) }
            p.setProperty(k,parts.joinToString("|") { it.orEmpty() })
        }
        val temp = File(dir,"$FILE.new")
        try {
            temp.outputStream().use { p.store(it,null); it.fd.sync() }
            Files.move(temp.toPath(),File(dir,FILE).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    private fun Ledger.active(dir: File) = entries.filterKeys { !File(dir, it).isExcluded() }

    @Synchronized fun records(dir: File) = runCatching { read(dir).active(dir) }.getOrDefault(emptyMap())

    @Synchronized fun reference(dir: File) = runCatching { read(dir).reference }.getOrNull()

    @Synchronized fun setReference(dir: File, value: IndependentScore?): Boolean {
        if (!dir.isDirectory || !dir.verificationMode || dir.name.startsWith(".") || value?.valid() == false) return false
        return try {
            write(dir,read(dir).copy(reference = value))
            true
        } catch (_: IOException) { false } catch (_: IllegalArgumentException) { false }
    }

    private fun File.deliveryDirectory(): File? = parentFile?.takeIf { dir ->
        dir.isDirectory && !dir.name.startsWith(".") && dir.verificationMode && !isExcluded() &&
            (isFile || File(dir,"$name.removed").isFile)
    }

    @Synchronized fun prepare(clip: File, state: SessionScoring, boundary: Int): MatchEntry? {
        val dir = clip.deliveryDirectory() ?: return null
        return try {
            val ledger = read(dir)
            val current = ledger.active(dir)
            current[clip.name]?.let { return it }
            val analysis = state.analyses[clip.name]
            val shot = analysis?.shot
            val rawStroke = analysis?.technique?.matchStroke()
            val prediction = shot?.let { evaluateShot(it,state.atMark(clip),boundary) }
            val raw = prediction?.result
            val context = when {
                shot != null -> "$boundary:${prediction?.rule}:${shot.aerial}:${(normalizeAngle(shot.angle + 30) / 60).toInt()}:${(shot.distance/10).toInt()}"
                rawStroke != null -> "pose"
                else -> ""
            }
            val history = if (context.isEmpty()) emptyList() else dir.parentFile?.listFiles().orEmpty()
                .filter { it.isDirectory && it.verificationMode && !it.name.startsWith(".") }
                .filter { it == dir || (!dir.guestSession && !it.guestSession && dir.battingHand == it.battingHand) }
                .filter { dir.mayLearnFrom(it) }
                .flatMap { if (it == dir) current.values else records(it).values }
                .filter { it.context == context }
            // Learn run counts only. A lack of evidence, extras and dismissals never become wickets.
            val votes = if (raw == null) emptyList() else history.filter { it.raw == raw }.mapNotNull { it.actual }
            val best = votes.groupingBy { it }.eachCount().maxByOrNull { it.value }
            val adjusted = best?.takeIf { it.key in matchOutcomes && it.key.toIntOrNull() != null && it.value >= 3 && it.value * 4 >= votes.size * 3 }?.key
            val matchedStroke = if (rawStroke == null && dir.mayLearnFrom(dir)) analysis?.technique?.strokeMotion?.let { motion ->
                val examples = current.mapNotNull { (name, entry) ->
                    val label = entry.actualStroke ?: return@mapNotNull null
                    val example = state.analyses[name]?.technique?.strokeMotion ?: return@mapNotNull null
                    example to label
                }
                learnedStrokeFromMotion(motion, examples)
            } else null
            // Freeze the personal model output before feedback for this delivery exists.
            val personal = analysis?.technique?.strokeMotion?.let { personalPrediction(clip, it) }
            val entry = MatchEntry(context,raw,adjusted ?: raw,rawStroke = rawStroke,
                suggestedStroke = personal ?: learnedStroke(context,rawStroke,history) ?: matchedStroke,
                personalStroke = personal)
            write(dir,ledger.copy(entries = ledger.entries + (clip.name to entry)))
            entry
        } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
    }

    fun confirm(clip: File, actual: String): Boolean =
        actual in matchOutcomes && update(clip) { it.copy(actual = actual, delivery = null, prior = null) }

    fun confirmStroke(clip: File, actual: String?): Boolean =
        (actual == null || actual in matchStrokes) && update(clip) { it.copy(actualStroke = actual, prior = it.prior?.copy(stroke = actual)) }

    /** One atomic change for all score components and the optional shot label. */
    fun save(clip: File, expected: MatchEntry, delivery: MatchDelivery?, stroke: String?): Boolean {
        if (delivery?.problem() != null || (stroke != null && stroke !in matchStrokes)) return false
        return update(clip) { old ->
            require(old == expected)
            val next = old.copy(actual = delivery?.primary, delivery = delivery, actualStroke = stroke)
            if (old == next) old else next.copy(prior = old.feedback)
        }
    }

    fun saveLabel(clip: File, expected: MatchEntry, stroke: String?): Boolean = update(clip) { old ->
        require(old == expected && (stroke == null || stroke in matchStrokes))
        if (old.actualStroke == stroke) old else old.copy(actualStroke = stroke, prior = old.feedback)
    }

    fun undo(clip: File, expected: MatchEntry): Boolean = update(clip) { old ->
        require(old == expected)
        val previous = requireNotNull(old.prior)
        old.copy(actual = previous.actual, delivery = previous.delivery, actualStroke = previous.stroke, prior = null)
    }

    @Synchronized private fun update(clip: File, change: (MatchEntry) -> MatchEntry): Boolean {
        val dir = clip.deliveryDirectory() ?: return false
        return try {
            val data = read(dir)
            val old = data.entries[clip.name] ?: return false
            write(dir,data.copy(entries = data.entries + (clip.name to change(old))))
            true
        } catch (_: IOException) { false } catch (_: IllegalArgumentException) { false }
    }

    fun summary(dir: File): String {
        val results = records(dir).values.filter { it.actual != null }
        val rated = results.filter { it.suggestion != null }
        val correct = rated.count { it.actual == it.suggestion }
        return "Match · ${results.size} logged · " + if (rated.isEmpty()) "No predictions rated" else "$correct/${rated.size} correct"
    }
}
