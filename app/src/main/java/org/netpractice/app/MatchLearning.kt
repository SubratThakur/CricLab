package org.netpractice.app

import kotlin.math.hypot

/** Use at least three close, agreeing examples from the current match. */
internal fun learnedStrokeFromMotion(motion: StrokeMotion, history: List<Pair<StrokeMotion, String>>): String? {
    val votes = history.asSequence()
        .filter { (example, _) ->
            example.atContact == motion.atContact && (0..4 step 2).all { i ->
                hypot(
                    (example.positions[i] - motion.positions[i]).toDouble(),
                    (example.positions[i + 1] - motion.positions[i + 1]).toDouble()
                ) <= .45
            }
        }.map { it.second }.groupingBy { it }.eachCount()
    val best = votes.maxByOrNull { it.value } ?: return null
    return best.key.takeIf {
        it in matchStrokes && it != "Other" && it != "No shot" &&
            best.value >= 3 && best.value * 4L >= votes.values.sumOf { count -> count.toLong() } * 3L
    }
}

/** Calibrate within the same context and raw shot label using only verified shots. */
internal fun learnedStroke(context: String, rawStroke: String?, history: List<MatchEntry>): String? {
    if (rawStroke == null || context.isBlank()) return rawStroke
    val votes = history.asSequence()
        .filter { it.context == context && it.rawStroke == rawStroke }
        .mapNotNull { it.actualStroke }
        .groupingBy { it }
        .eachCount()
    val best = votes.maxByOrNull { it.value } ?: return rawStroke
    if (best.key == "Other" || best.key == "No shot") return rawStroke
    val total = votes.values.sumOf { it.toLong() }
    return if (best.value >= 3 && best.value * 4L >= total * 3L) best.key else rawStroke
}

internal data class ConfusionCell(val actual: String, val predicted: String?, val count: Int)

internal data class PredictionMetrics(
    val verified: Int,
    val predicted: Int,
    val correct: Int,
    val confusion: List<ConfusionCell>
) {
    val abstained: Int get() = verified - predicted
    val accuracy: Double? get() = if (predicted > 0) correct.toDouble() / predicted else null
    val coverage: Double? get() = if (verified > 0) predicted.toDouble() / verified else null
}

internal data class PredictionComparison(val raw: PredictionMetrics, val displayed: PredictionMetrics)
internal data class PersonalPairMetrics(
    val labelled: Int, val originalPredicted: Int, val originalCorrect: Int,
    val personalCorrect: Int, val byFamily: List<PersonalFamilyMetrics>
)
internal data class PersonalFamilyMetrics(val family: String, val labelled: Int, val originalPredicted: Int,
    val originalCorrect: Int, val personalCorrect: Int)
internal data class MatchLearningMetrics(val outcome: PredictionComparison, val stroke: PredictionComparison,
    val personal: PersonalPairMetrics)

/** Compare the frozen raw and displayed predictions against the latest verified labels. */
internal fun matchLearningMetrics(history: List<MatchEntry>): MatchLearningMetrics = MatchLearningMetrics(
    outcome = comparePredictions(history, MatchEntry::actual, MatchEntry::raw, MatchEntry::suggestion),
    stroke = comparePredictions(history, MatchEntry::actualStroke, MatchEntry::rawStroke, MatchEntry::suggestedStroke),
    personal = personalPairMetrics(history)
)

/** Only frozen personal outputs evaluated against independently supplied match labels qualify.
 * Older records lack this provenance; they cannot be reconstructed from the current profile. */
private fun personalPairMetrics(history: List<MatchEntry>): PersonalPairMetrics {
    val pairs = history.filter { it.actualStroke != null && it.personalStroke != null }
    val families = pairs.groupBy { requireNotNull(it.actualStroke) }.toSortedMap().map { (family, entries) ->
        PersonalFamilyMetrics(family, entries.size, entries.count { it.rawStroke != null },
            entries.count { it.rawStroke == it.actualStroke }, entries.count { it.personalStroke == it.actualStroke })
    }
    return PersonalPairMetrics(pairs.size, pairs.count { it.rawStroke != null },
        pairs.count { it.rawStroke == it.actualStroke }, pairs.count { it.personalStroke == it.actualStroke }, families)
}

private fun comparePredictions(
    history: List<MatchEntry>,
    actual: (MatchEntry) -> String?,
    raw: (MatchEntry) -> String?,
    displayed: (MatchEntry) -> String?
): PredictionComparison {
    val verified = history.mapNotNull { entry -> actual(entry)?.let { it to entry } }
    fun metrics(prediction: (MatchEntry) -> String?): PredictionMetrics {
        val observations = verified.map { (label, entry) -> label to prediction(entry) }
        val confusion = observations.groupingBy { it }.eachCount().map { (labels, count) ->
            ConfusionCell(labels.first, labels.second, count)
        }.sortedWith(compareBy({ it.actual }, { it.predicted == null }, { it.predicted }))
        return PredictionMetrics(
            verified = observations.size,
            predicted = observations.count { it.second != null },
            correct = observations.count { it.first == it.second },
            confusion = confusion
        )
    }
    return PredictionComparison(metrics(raw), metrics(displayed))
}
