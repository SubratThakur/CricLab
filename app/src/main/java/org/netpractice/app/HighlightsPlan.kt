package org.netpractice.app

import java.io.File

/** Snapshot the same outcome as replay. Includes the projected path when the session has one. */
internal data class Highlight(
    val file: File, val session: String, val ball: Int, val hand: BattingHand?,
    val boundary: Int, val field: List<FieldPosition>, val shot: Shot?,
    val result: ReplayOutcome, val stroke: String?, val projected: Boolean
) {
    val outcome get() = result.outcome
    fun selectionLabel(showSession: Boolean): String {
        val source = if (result.code != null) "  ·  ${result.source}" else ""
        val score = "Ball $ball  ·  $outcome$source"
        if (showSession) return "$session\n$score"
        val path = shot?.takeIf { it.distance > 0 }?.let {
            "${it.flightLabel}  ·  ${cricketRegion(wheelAngle(it.angle, hand))}"
        } ?: "No shot path"
        return "$score\n$path"
    }
}

internal fun highlightChoices(sessions: List<PracticeSession>): List<Highlight> =
    sessions.sortedBy { it.directory?.name }.flatMap { session ->
        val dir = session.directory ?: return@flatMap emptyList()
        val ledger = if (dir.verificationMode) MatchLedger.records(dir) else emptyMap()
        val labels = dir.shotLabels()
        val mode = when {
            FieldTestStore.exists(dir) -> "Field test"
            session.guest -> "Guest"
            dir.verificationMode -> "Match"
            else -> "Nets"
        }
        session.clips.mapIndexedNotNull { i, file ->
            if (!file.isFile || file.length() == 0L) return@mapIndexedNotNull null
            val record = ledger[file.name]
            Highlight(file, "$mode  ·  ${session.title}", i+1, session.hand,
                session.boundaryMeters ?: DEFAULT_BOUNDARY_METERS,
                session.shotField(i) ?: session.deliveryField(i), session.shot(i),
                replayOutcome(record, session.outcome(i), session.isEstimated(i), session.call(i), dir.verificationMode),
                record?.actualStroke ?: labels[file.name] ?: session.scoring.edits[file.name]?.name,
                session.isProjected(i))
        }
    }.distinctBy { it.file }

internal const val HIGHLIGHT_FPS = 30
internal const val CARD_FRAMES = 69

/** Resample high-speed recordings without changing playback speed. Retain gaps in the source. */
internal class HighlightClock {
    private var origin: Long? = null
    private var last = -1L
    private fun ticks(us: Long) = (us * HIGHLIGHT_FPS + 500_000) / 1_000_000

    fun frame(timeUs: Long, durationUs: Long): Long? {
        val start = origin ?: timeUs.also { origin = it }
        // Round to the nearest slot so small timing jitter at 30 fps does not drop every other frame.
        val tick = ticks(timeUs - start)
        if (durationUs > 0 && tick >= ticks(durationUs) && last >= 0) return null
        if (tick <= last) return null
        last = tick
        return tick
    }

    fun cardStart(durationUs: Long): Long {
        check(last >= 0) { "No video frames" }
        return maxOf(last + 1, ticks(durationUs))
    }
}
