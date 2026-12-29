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
    val personalStroke: String? = null
)

/** Store exactly what was displayed, separately from the virtual score and any later edits.
 * The ledger lives inside the session so deleting a session forgets its examples. */
internal object MatchLedger {
    const val FILE = "verification.properties"
    private fun read(dir: File): Map<String,MatchEntry> {
        val file = File(dir,FILE)
        if (!file.isFile) return emptyMap()
        val p = Properties()
        file.inputStream().use { p.load(it) }
        return p.stringPropertyNames().associateWith { key ->
            val parts = p.getProperty(key).split('|')
            // Phase 11 entries have no shot prediction. Never backfill it after verification.
            require(parts.size == 4 || parts.size == 7 || parts.size == 8)
            fun outcome(i: Int) = parts[i].ifEmpty { null }?.also { require(it in matchOutcomes) }
            fun stroke(i: Int) = parts.getOrNull(i)?.ifEmpty { null }?.also { require(it in matchStrokes) }
            MatchEntry(parts[0],outcome(1),outcome(2),outcome(3),stroke(4),stroke(5),stroke(6),stroke(7))
        }
    }

    private fun write(dir: File, data: Map<String,MatchEntry>) {
        val p = Properties()
        data.forEach { (k,v) ->
            p.setProperty(k,listOf(v.context,v.raw,v.suggestion,v.actual,v.rawStroke,
                v.suggestedStroke,v.actualStroke,v.personalStroke).joinToString("|") { it.orEmpty() })
        }
        val temp = File(dir,"$FILE.new")
        try {
            temp.outputStream().use { p.store(it,null); it.fd.sync() }
            Files.move(temp.toPath(),File(dir,FILE).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    @Synchronized fun records(dir: File) = runCatching { read(dir) }.getOrDefault(emptyMap())

    private fun File.deliveryDirectory(): File? = parentFile?.takeIf { dir ->
        dir.isDirectory && !dir.name.startsWith(".") && dir.verificationMode &&
            (isFile || File(dir,"$name.removed").isFile)
    }

    @Synchronized fun prepare(clip: File, state: SessionScoring, boundary: Int): MatchEntry? {
        val dir = clip.deliveryDirectory() ?: return null
        return try {
            val current = read(dir)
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
                .flatMap { if (it == dir) current.values else records(it).values }
                .filter { it.context == context }
            // Learn run counts only. A lack of evidence, extras and dismissals never become wickets.
            val votes = if (raw == null) emptyList() else history.filter { it.raw == raw }.mapNotNull { it.actual }
            val best = votes.groupingBy { it }.eachCount().maxByOrNull { it.value }
            val adjusted = best?.takeIf { it.key.toIntOrNull() != null && it.value >= 3 && it.value * 4 >= votes.size * 3 }?.key
            val matchedStroke = if (rawStroke == null) analysis?.technique?.strokeMotion?.let { motion ->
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
            write(dir,current + (clip.name to entry))
            entry
        } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
    }

    fun confirm(clip: File, actual: String): Boolean =
        actual in matchOutcomes && update(clip) { it.copy(actual = actual) }

    fun confirmStroke(clip: File, actual: String?): Boolean =
        (actual == null || actual in matchStrokes) && update(clip) { it.copy(actualStroke = actual) }

    @Synchronized private fun update(clip: File, change: (MatchEntry) -> MatchEntry): Boolean {
        val dir = clip.deliveryDirectory() ?: return false
        return try {
            val data = read(dir)
            val old = data[clip.name] ?: return false
            write(dir,data + (clip.name to change(old)))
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
