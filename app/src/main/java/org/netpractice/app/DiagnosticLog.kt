package org.netpractice.app

import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Only fixed application events may be recorded. No free-form text is accepted. */
enum class DiagnosticEvent {
    SESSION_STARTED, CAPTURE_STARTED, CAPTURE_START_FAILED,
    STANCE_SEEN, STANCE_NOT_SEEN, MIC_READY, MIC_UNAVAILABLE,
    IMPACT_DETECTED, CANDIDATE_SKIPPED, PROCESSING_STARTED, PROCESSING_FAILED,
    CLIP_SAVED, SESSION_STOPPED, VIDEO_STARTED, VIDEO_SAVED, VIDEO_FAILED,
    PAUSED, MODE_CHANGED, STANCE_HINT, CAMERA_MOVED, WICKET_OPEN, WICKET_SAVED,
    MANUAL_START, MANUAL_STOP, MARK_TAPPED, RECOVERY, UI_ACTION, CALIBRATION,
    MIC_TRIAL, MARK_ACCEPTED, CAMERA_STATUS, SESSION_RESUMED
}

data class DiagnosticEntry(val nanos: Long, val event: DiagnosticEvent, val detail: String = "")
data class DiagnosticExplanation(val summary: String, val action: String)

/** Fixed events and app-defined status identifiers only; never pass user text. */
class DiagnosticLog(private val dir: File) : AutoCloseable {
    // Create once. Late callbacks must never recreate a log removed from Manage.
    init { if (dir.isDirectory) dir.diagnostics.mkdir() }
    private val accepted = AtomicInteger(0)
    @Volatile private var closed = false

    fun log(event: DiagnosticEvent, detail: String = "", nanos: Long = System.nanoTime()) {
        if (closed) return
        // Restrict details to short, app-defined identifiers, with no record delimiters.
        if (detail.length > 100 || !detail.all { it.isLetterOrDigit() && it.code < 128 || it in " _.-" }) return
        if (accepted.getAndIncrement() >= MAX_EVENTS) return
        writer.execute {
            try {
                if (!dir.isDirectory) return@execute
                val diagnostics = File(dir, "diagnostics")
                if (!diagnostics.isDirectory) return@execute
                val file = File(diagnostics, "events.tsv")
                if (file.length() < MAX_READ_BYTES - 256) {
                    file.appendText("$nanos\t${event.name}\t$detail\n", Charsets.UTF_8)
                }
            } catch (_: Exception) { /* Diagnostics never interrupt capture. */ }
        }
    }

    /** Queued writes continue after close; call only after all producers finish. */
    override fun close() { closed = true }

    companion object {
        private const val MAX_EVENTS = 30_000
        private const val MAX_READ_BYTES = 4_194_304L
        // One bounded background queue across sessions keeps capture threads free of I/O.
        private val writer = ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue<Runnable>(1024),
            { task -> Thread(task, "diagnostic-log").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardPolicy()
        )

        /** Callback runs on the diagnostic worker after earlier queued writes. */
        fun flush(callback: () -> Unit) { writer.execute { callback() } }

        fun read(dir: File): List<DiagnosticEntry> {
            val file = File(File(dir, "diagnostics"), "events.tsv")
            return try {
                if (!file.isFile || file.length() > MAX_READ_BYTES) return emptyList()
                file.readLines(Charsets.UTF_8).take(MAX_EVENTS).mapNotNull { line ->
                    val parts = line.split('\t', limit = 3)
                    if (parts.size != 3) return@mapNotNull null
                    val timestamp = parts[0].toLongOrNull() ?: return@mapNotNull null
                    val event = try { DiagnosticEvent.valueOf(parts[1]) } catch (_: IllegalArgumentException) { return@mapNotNull null }
                    DiagnosticEntry(timestamp, event, parts[2])
                }
            } catch (_: Exception) { emptyList() }
        }
    }
}

/** Evidence-based hints, deliberately phrased as possibilities where evidence is incomplete. */
object DiagnosticAnalysis {
    fun observations(entries: List<DiagnosticEntry>): List<String> = buildList {
        val opened = entries.count { it.event == DiagnosticEvent.WICKET_OPEN }
        val aligned = entries.count { it.event == DiagnosticEvent.WICKET_SAVED }
        if (opened >= 2 && aligned == 0) add("Wicket alignment opened $opened times without a save. Fit the box, then use Save guide.")
        val locks = entries.count { it.event == DiagnosticEvent.STANCE_SEEN }
        val swings = entries.count { it.event == DiagnosticEvent.MARK_ACCEPTED && it.detail == "Swing" }
        if (locks >= 12 && locks > 10 * swings && entries.any { it.event == DiagnosticEvent.CALIBRATION && it.detail == "Batting stance" })
            add("The stance signal kept dropping. Keep both gloves and the feet in view. Tap Mark ball if a swing is missed.")
        val attempts = entries.count { it.event == DiagnosticEvent.CALIBRATION && !it.detail.startsWith("Machine ready") }
        if (attempts >= 3) add("Detection started $attempts times. Wait for Stance ready before each delivery.")
        entries.filter { it.event == DiagnosticEvent.CANDIDATE_SKIPPED }.groupingBy { it.detail }
            .eachCount().forEach { (reason, count) -> add("$count skipped · $reason") }
        if (entries.any { it.event == DiagnosticEvent.VIDEO_FAILED || it.event == DiagnosticEvent.VIDEO_SAVED && !it.detail.endsWith(".mp4") })
            add("A full recording stopped early. Check the log and available storage.")
    }

    fun explain(entries: List<DiagnosticEntry>): DiagnosticExplanation? {
        val events = entries.map { it.event }.toSet()
        if (DiagnosticEvent.CLIP_SAVED in events) return null
        val manual = entries.lastOrNull { it.event == DiagnosticEvent.MODE_CHANGED }?.detail == "Manual"
        return when {
            entries.any { it.detail == "Low storage" } -> DiagnosticExplanation(
                "The phone was low on free space.", "Remove older recordings in Manage. Keep enough room for the next clip.")
            DiagnosticEvent.CAPTURE_START_FAILED in events -> DiagnosticExplanation(
                "Recording could not start.", "Check camera and microphone permissions, then try a short calibration recording.")
            DiagnosticEvent.PROCESSING_FAILED in events -> DiagnosticExplanation(
                "A candidate reached processing, but processing failed.", "Check available storage and try another short calibration recording.")
            manual && DiagnosticEvent.MANUAL_START !in events -> DiagnosticExplanation(
                "No manual recording was started.", "Tap Start ball before the delivery and Stop ball after the swing.")
            DiagnosticEvent.CAMERA_MOVED in events && DiagnosticEvent.WICKET_SAVED !in events -> DiagnosticExplanation(
                "The camera moved during practice.", "Secure the phone and check alignment before the next delivery.")
            DiagnosticEvent.CANDIDATE_SKIPPED in events -> DiagnosticExplanation(
                "At least one candidate was skipped, and no clip was saved.", "Review the camera setup and calibration, then try a few clear shots.")
            DiagnosticEvent.MIC_UNAVAILABLE in events -> DiagnosticExplanation(
                "The microphone was unavailable during this session.", "Allow microphone access and check that another app is not using it, then calibrate again.")
            DiagnosticEvent.STANCE_NOT_SEEN in events && DiagnosticEvent.STANCE_SEEN !in events -> DiagnosticExplanation(
                "The batter's stance was not detected.", "Place the camera so the full batter is visible, check the stance guide, and calibrate again.")
            DiagnosticEvent.IMPACT_DETECTED in events -> DiagnosticExplanation(
                "An impact was detected, but no clip was saved.", "Try a short calibration recording and check that processing finishes before leaving the session.")
            DiagnosticEvent.MIC_TRIAL in events && entries.none { it.detail.startsWith("Machine ready") } -> DiagnosticExplanation(
                "Machine calibration did not finish.", "Keep a steady guard and play three trial balls with a clear click and bat impact. Mark ball works during calibration.")
            DiagnosticEvent.STANCE_SEEN in events && DiagnosticEvent.MARK_ACCEPTED !in events -> DiagnosticExplanation(
                "The batter was ready, but no delivery was marked.", "Recalibrate in Options. Tap Mark ball or press a volume key at contact as a backup.")
            DiagnosticEvent.CAPTURE_STARTED in events -> DiagnosticExplanation(
                "Recording started, but the trace does not show why no clips were saved.", "Check the camera framing and microphone, then run a short calibration with clear shots.")
            else -> DiagnosticExplanation(
                "There is not enough diagnostic information to explain why no clips were saved.", "Check camera and microphone permissions and run a short calibration recording.")
        }
    }
}

internal val File.diagnostics get() = File(this, "diagnostics")
internal fun File.sessionVideos(): List<File> = diagnostics.listFiles().orEmpty().filter {
    it.isFile && it.extension == "mp4" && it.length() > 0
}.sortedBy { it.name }

internal fun List<DiagnosticEntry>.videoStart(file: File): Long? =
    firstOrNull { it.event == DiagnosticEvent.VIDEO_STARTED && it.detail == file.name }?.nanos
        ?: file.nameWithoutExtension.substringAfterLast('-').toLongOrNull()

internal fun DiagnosticEntry.videoMs(start: Long) = (nanos - start) / 1_000_000L
