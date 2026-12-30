package org.netpractice.app

internal enum class MatchCall(val label: String, val code: String?) {
    FAIR("Legal ball", null), WIDE("Wide (+1)", "WD"), NO_BALL("No-ball (+1)", "NB"),
    HEIGHT("Height no-ball (+1)", "NBH")
}
internal enum class RunningExtra(val label: String, val code: String?) {
    NONE("None", null), BYE("Byes", "B"), LEG_BYE("Leg byes", "LB")
}
internal enum class MatchBoundary(val label: String) {
    NONE("No boundary"), FOUR("Four"), SIX("Six"), OVERTHROW("Overthrow to boundary")
}
internal enum class Dismissal(val label: String) {
    NONE("No wicket"), RUN_OUT("Run out"), CAUGHT("Caught"), BOWLED("Bowled"), LBW("LBW"),
    STUMPED("Stumped"), HIT_WICKET("Hit wicket"), OBSTRUCTING("Obstructing the field"),
    HIT_TWICE("Hit the ball twice")
}
internal enum class BatterOut(val label: String) {
    NONE("Nobody"), STRIKER("Striker"), NON_STRIKER("Non-striker")
}

/** Wides and no-balls include their automatic one. Never include that run again in additional.
 * A no-ball can carry byes, leg byes or bat runs. A wide carries all runs as wides. */
internal data class MatchDelivery(
    val bat: Int = 0, val call: MatchCall = MatchCall.FAIR,
    val kind: RunningExtra = RunningExtra.NONE, val additional: Int = 0,
    val boundary: MatchBoundary = MatchBoundary.NONE, val dismissal: Dismissal = Dismissal.NONE,
    val out: BatterOut = BatterOut.NONE, val penalties: Int = 0
) {
    val legal get() = call == MatchCall.FAIR
    val extras get() = additional + penalties + if (legal) 0 else 1
    val total get() = bat + extras
    val wicket get() = dismissal != Dismissal.NONE
    // The recognizer predicts one class per delivery. Never convert a composite to team runs.
    val primary get() = if (wicket) "W" else call.code ?: kind.code ?: bat.toString()
    val short get() = listOfNotNull(
        if (bat > 0) bat.toString() else null,
        if (call == MatchCall.WIDE && additional > 0) "${additional + 1}WD" else call.code,
        kind.code?.let { "$additional$it" }, if (penalties > 0) "${penalties}P" else null,
        if (wicket) "W" else null
    ).joinToString("+").ifEmpty { "0" }
    val label get() = listOfNotNull(
        if (bat > 0) "$bat bat" else null,
        if (call == MatchCall.WIDE) "${additional + 1} wide" else call.code?.let { call.label },
        kind.code?.let { "$additional ${kind.label.lowercase()}" },
        if (penalties > 0) "$penalties penalty" else null,
        if (boundary != MatchBoundary.NONE) boundary.label else null,
        if (wicket) "${dismissal.label} · ${out.label.lowercase()}" else null
    ).joinToString(" · ").ifEmpty { "Dot ball" }

    fun problem(): String? = when {
        bat !in 0..99 || additional !in 0..99 || penalties !in 0..99 -> "Enter each run count from 0 to 99."
        penalties % 5 != 0 -> "Penalty runs must be a multiple of five."
        call == MatchCall.WIDE && (bat != 0 || kind != RunningExtra.NONE) -> "A wide allows only wide and penalty runs."
        call != MatchCall.WIDE && (kind == RunningExtra.NONE) != (additional == 0) -> "Choose byes or leg byes and enter their runs together."
        bat > 0 && additional > 0 -> "Bat runs cannot accompany byes or wide runs."
        wicket != (out != BatterOut.NONE) -> "Select both a dismissal and the batter out, or neither."
        out == BatterOut.NON_STRIKER && dismissal !in setOf(Dismissal.RUN_OUT, Dismissal.OBSTRUCTING) ->
            "Only the striker can be out that way."
        wicket && boundary != MatchBoundary.NONE -> "Choose either a boundary or a dismissal."
        wicket && dismissal !in setOf(Dismissal.RUN_OUT, Dismissal.OBSTRUCTING) && bat + additional > 0 ->
            "That dismissal cannot include completed runs."
        !legal && wicket && dismissal !in setOf(Dismissal.RUN_OUT, Dismissal.OBSTRUCTING) &&
            !(call == MatchCall.WIDE && dismissal in setOf(Dismissal.STUMPED, Dismissal.HIT_WICKET)) &&
            !(call != MatchCall.WIDE && dismissal == Dismissal.HIT_TWICE) -> "That dismissal is unavailable on this call."
        boundary == MatchBoundary.FOUR && bat + additional != 4 -> "A four needs four bat or additional extra runs."
        boundary == MatchBoundary.SIX && bat != 6 -> "A six needs six bat runs."
        boundary == MatchBoundary.OVERTHROW && bat + additional < 4 -> "Include the four overthrow runs in bat or extra runs."
        else -> null
    }

    fun encode() = listOf(bat, call, kind, additional, boundary, dismissal, out, penalties).joinToString(",")
    companion object {
        fun decode(value: String): MatchDelivery {
            val p = value.split(',')
            require(p.size == 8)
            return MatchDelivery(p[0].toInt(), MatchCall.valueOf(p[1]), RunningExtra.valueOf(p[2]),
                p[3].toInt(), MatchBoundary.valueOf(p[4]), Dismissal.valueOf(p[5]), BatterOut.valueOf(p[6]),
                p[7].toInt()).also { require(it.problem() == null) }
        }
    }
}

internal val MatchEntry.actualLabel get() = delivery?.label ?: matchOutcomes[actual]
internal val MatchEntry.actualShort get() = delivery?.short ?: actual
internal val MatchEntry.legal get() = delivery?.legal ?: actual?.let { it !in setOf("WD", "NB", "NBH") }
internal fun PracticeSession.matchEntries(): List<MatchEntry?> {
    val records = directory?.takeIf { it.verificationMode }?.let { MatchLedger.records(it) }.orEmpty()
    return clips.map { records[it.name] }
}

/** Unknown calls occupy one provisional legal slot. Recompute on every edit. */
internal fun PracticeSession.overPages(entries: List<MatchEntry?>? = null): List<List<Int>> {
    val matches = entries ?: if (directory?.verificationMode == true) matchEntries() else null
    val result = mutableListOf<List<Int>>()
    var start = 0
    var balls = 0
    for (i in clips.indices) {
        val legal = if (matches != null) matches[i]?.legal != false else call(i) == null
        if (legal && ++balls == 6) {
            result.add((start..i).toList())
            start = i + 1
            balls = 0
        }
    }
    if (start < clips.size) result.add((start until clips.size).toList())
    return result
}

internal data class IndependentScore(val runs: Int, val wickets: Int, val extras: Int, val legal: Int) {
    fun valid() = runs >= 0 && wickets >= 0 && extras in 0..runs && legal >= 0
    fun encode() = "$runs,$wickets,$extras,$legal"
    companion object {
        fun decode(text: String): IndependentScore {
            val p = text.split(',').map { it.toInt() }
            require(p.size == 4)
            return IndependentScore(p[0],p[1],p[2],p[3]).also { require(it.valid()) }
        }
    }
}

internal class MatchScorebook(entries: List<MatchEntry?>) {
    private val logged = entries.filterNotNull().filter { it.actual != null }
    private val deliveries = logged.mapNotNull { it.delivery }
    private val earlier = logged.filter { it.delivery == null }
    val pending = entries.size - logged.size
    val incomplete = earlier.count { it.actual?.toIntOrNull() == null }
    val bat = deliveries.sumOf { it.bat } + earlier.sumOf { it.actual?.toIntOrNull() ?: 0 }
    val extras = deliveries.sumOf { it.extras }
    val wickets = logged.count { it.actual == "W" }
    val legal = logged.count { it.legal == true }
    val runs = bat + extras
    val fours = deliveries.count { it.boundary == MatchBoundary.FOUR && it.bat == 4 }
    val sixes = deliveries.count { it.boundary == MatchBoundary.SIX }
    val summary get() = buildString {
        if (logged.isEmpty()) append("Verified · No results logged")
        else {
            append(if (pending + incomplete == 0) "Verified" else "Recorded so far")
            append(" · $runs/$wickets · $bat bat ${if (bat == 1) "run" else "runs"} + $extras ${if (extras == 1) "extra" else "extras"}")
            append("\n${legal / 6}.${legal % 6} overs · ${logged.size} logged")
        }
        if (pending > 0) append(" · $pending pending")
        if (incomplete > 0) append("\n$incomplete older calls lack run details. Review before comparing totals.")
    }
    val breakdown get() = buildString {
        append("Bat boundaries · $fours ${if (fours == 1) "four" else "fours"} · $sixes ${if (sixes == 1) "six" else "sixes"}")
        val unknown = earlier.count { it.actual == "4" || it.actual == "6" }
        if (unknown > 0) append(" · $unknown older 4/6 calls with unknown boundary type")
        append("\nExtras · WD ${deliveries.filter { it.call == MatchCall.WIDE }.sumOf { 1 + it.additional }}")
        append(" · NB ${deliveries.count { it.call == MatchCall.NO_BALL }} · NBH ${deliveries.count { it.call == MatchCall.HEIGHT }}")
        append(" · B ${deliveries.filter { it.kind == RunningExtra.BYE }.sumOf { it.additional }}")
        append(" · LB ${deliveries.filter { it.kind == RunningExtra.LEG_BYE }.sumOf { it.additional }}")
        append(" · Penalty ${deliveries.sumOf { it.penalties }}")
    }
    fun reconcile(reference: IndependentScore): String {
        if (incomplete + pending > 0) return "Complete the missing calls before comparing scores."
        val differences = listOf("runs" to runs - reference.runs, "wickets" to wickets - reference.wickets,
            "extras" to extras - reference.extras, "legal balls" to legal - reference.legal).filter { it.second != 0 }
        if (differences.isEmpty()) return "All four totals agree with the independent scorebook."
        return "CricLabs minus scorebook · " + differences.joinToString(" · ") { (key, delta) ->
            "$key ${if (delta > 0) "+" else ""}$delta"
        }
    }
}

internal fun verifiedMatchSummary(entries: List<MatchEntry?>) = MatchScorebook(entries).summary

internal fun MatchEntry?.needsMatchReview(): Boolean =
    this?.actual == null || (delivery == null && actual.toIntOrNull() == null)
