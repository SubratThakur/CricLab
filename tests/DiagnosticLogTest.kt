package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("diagnostics").toFile()
    try {
        val log = DiagnosticLog(root)
        log.log(DiagnosticEvent.SESSION_STARTED)
        log.log(DiagnosticEvent.MIC_UNAVAILABLE)
        log.close()
        flush()
        val entries = DiagnosticLog.read(root)
        check(entries.map { it.event } == listOf(DiagnosticEvent.SESSION_STARTED, DiagnosticEvent.MIC_UNAVAILABLE))
        check(entries[1].nanos >= entries[0].nanos)
        check(DiagnosticAnalysis.explain(entries)!!.summary.contains("microphone"))
        check(DiagnosticAnalysis.explain(entries + DiagnosticEntry(0, DiagnosticEvent.CLIP_SAVED)) == null)
        check(DiagnosticAnalysis.explain(emptyList())!!.summary.contains("not enough"))
        check(DiagnosticAnalysis.explain(listOf(DiagnosticEntry(0, DiagnosticEvent.STANCE_NOT_SEEN)))!!.summary.contains("stance"))
        check(DiagnosticAnalysis.explain(listOf(DiagnosticEntry(0, DiagnosticEvent.PROCESSING_FAILED)))!!.summary.contains("processing"))
        val weak = List(15) { DiagnosticEntry(it.toLong(), DiagnosticEvent.STANCE_SEEN) } +
            DiagnosticEntry(0L,DiagnosticEvent.CALIBRATION,"Batting stance")
        check(DiagnosticAnalysis.observations(weak).single().contains("signal kept dropping"))
        val cancelled = List(2) { DiagnosticEntry(it.toLong(), DiagnosticEvent.WICKET_OPEN) }
        check(DiagnosticAnalysis.observations(cancelled).single().contains("without a save"))
        check(DiagnosticAnalysis.observations(cancelled + DiagnosticEntry(3, DiagnosticEvent.WICKET_SAVED)).isEmpty())
        check(DiagnosticAnalysis.explain(listOf(DiagnosticEntry(10,DiagnosticEvent.MIC_TRIAL)))!!.summary.contains("calibration"))
        val boundedDir = root.resolve("bounded").apply { mkdir() }
        val bounded = DiagnosticLog(boundedDir)
        repeat(500) { bounded.log(DiagnosticEvent.CANDIDATE_SKIPPED) }
        bounded.close()
        flush()
        check(DiagnosticLog.read(boundedDir).size == 500)
        check(boundedDir.diagnostics.deleteRecursively())
        val late = DiagnosticLog(boundedDir)
        check(boundedDir.diagnostics.delete())
        late.log(DiagnosticEvent.VIDEO_SAVED)
        flush()
        check(!boundedDir.diagnostics.exists())
        val store = SessionStore(root.resolve("practice").apply { mkdir() })
        val dir = store.newSession()
        val video = dir.diagnostics.apply { mkdir() }.resolve("101-9999.mp4").apply { writeText("test") }
        val sessionLog = DiagnosticLog(dir)
        sessionLog.log(DiagnosticEvent.VIDEO_STARTED, video.name, 10_000L)
        sessionLog.log(DiagnosticEvent.MARK_ACCEPTED, "Swing", 2_000_010_000L)
        sessionLog.close()
        flush()
        val timeline = DiagnosticLog.read(dir)
        check(timeline.last().videoMs(timeline.videoStart(video)!!) == 2000L)
        store.initialize()
        check(!store.discardEmptySession(dir))
        val empty = store.sessions().single()
        check(empty.clips.isEmpty() && personalPracticeSessions(listOf(empty)).isEmpty())
        check(dir.sessionVideos() == listOf(video))
        check(store.delete(empty))
        check(!dir.exists())
        println("Diagnostic log tests passed")
    } finally { root.deleteRecursively() }
}

private fun flush() {
    val latch = java.util.concurrent.CountDownLatch(1)
    DiagnosticLog.flush { latch.countDown() }
    check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
}
