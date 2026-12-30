package org.netpractice.app

import java.nio.file.Files
import kotlin.random.Random

fun main() {
    val root = Files.createTempDirectory("match-test").toFile()
    try {
        val store = SessionStore(root)
        val dir = store.newSession(70,emptyList(),true)
        val shot = Shot(30.0,35.0)
        fun record(where: java.io.File, value: Shot? = shot): java.io.File {
            val file = store.nextClip(where).apply { writeText("data") }
            check(store.recordAnalysis(file,ClipAnalysis(shot=value)))
            return file
        }
        fun prediction(file: java.io.File) = MatchLedger.prepare(file,checkNotNull(store.snapshot(file)),70)
        val files = List(3) {
            val f = record(dir)
            check(prediction(f)?.suggestion == "2")
            check(MatchLedger.confirm(f,"1"))
            f
        }
        check(MatchLedger.records(dir).size == 3)
        check(!MatchLedger.confirm(files.first(),"bad"))
        val next = store.newSession(70,emptyList(),true)
        val fourth = record(next)
        check(prediction(fourth)?.suggestion == "1")
        check(MatchLedger.confirm(fourth,"1"))
        check(MatchLedger.confirm(files.first(),"W"))
        check(prediction(fourth)?.suggestion == "1") // frozen
        check(prediction(record(next,shot.copy(angle=175.0)))?.suggestion == "2")
        val missed = record(next,null)
        check(prediction(missed)?.suggestion == null && MatchLedger.confirm(missed,"4"))
        check("1/1 correct" in MatchLedger.summary(next))
        check(store.snapshot(fourth)?.shots?.get(fourth.name)?.outcome?.result == "2")
        check(store.delete(store.sessions().first { it.clips.first().parentFile == dir }))
        check(prediction(record(next))?.suggestion == "2")
        check(prediction(record(store.newSession())) == null)
        println("PASS: match feedback, conservative local calibration, corrections, abstentions, deletion and score isolation")

        val report = TechniqueReport(null, "Evidence", null, null, null, null,
            "Feedback", "Drill", 500, 3, posePattern = "drive")
        fun poseClip(where: java.io.File): java.io.File {
            val file = store.nextClip(where).apply { writeText("data") }
            check(store.recordAnalysis(file,ClipAnalysis(technique = report)))
            return file
        }
        val practice = store.newSession(70, emptyList(), true)
        val examples = List(3) {
            val file = poseClip(practice)
            check(prediction(file)?.suggestedStroke == "Drive")
            check(MatchLedger.confirmStroke(file, "Sweep"))
            check(prediction(file)?.actual == null)
            file
        }
        val learned = poseClip(next)
        val frozen = checkNotNull(prediction(learned))
        check(frozen.rawStroke == "Drive" && frozen.suggestedStroke == "Sweep" && frozen.suggestion == null)
        check(MatchLedger.confirm(learned,"WD") && MatchLedger.confirmStroke(learned,"Sweep"))
        check(!MatchLedger.confirmStroke(learned,"not a shot"))
        check(MatchLedger.confirmStroke(examples.first(),null))
        check(MatchLedger.confirmStroke(examples.last(),"Drive"))
        check(prediction(learned) == frozen.copy(actual = "WD", actualStroke = "Sweep"))
        check(prediction(poseClip(next))?.suggestedStroke == "Drive")
        val oldState = checkNotNull(store.snapshot(examples.first()))
        check(store.delete(store.sessions().first { it.clips.first().parentFile == practice }))
        check(MatchLedger.prepare(examples.first(),oldState,70) == null)
        check(!MatchLedger.confirmStroke(examples.first(),"Drive") && !practice.exists())

        val legacy = store.newSession(70, emptyList(), true)
        val oldClip = record(legacy)
        java.io.File(legacy, MatchLedger.FILE).writeText("${oldClip.name}=old|2|1|4\n")
        check(prediction(oldClip) == MatchEntry("old","2","1","4"))
        check(MatchLedger.confirmStroke(oldClip,"Other"))
        check(prediction(oldClip) == MatchEntry("old","2","1","4",actualStroke = "Other"))
        val tracked = store.nextClip(legacy).apply { writeText("data") }
        check(store.recordAnalysis(tracked,ClipAnalysis(shot = shot,
            technique = report.copy(stroke = "Possible lofted drive", posePattern = null))))
        check(prediction(tracked)?.rawStroke == "Drive")
        check(MatchLedger.confirmStroke(tracked,"Scoop"))
        check(store.snapshot(tracked)?.shots?.get(tracked.name)?.outcome?.result == "2")
        println("PASS: independent shot feedback, frozen learned shots, clearing, legacy migration and score isolation")
    } finally { root.deleteRecursively() }

    val detector = MountCheck()
    var clockMs = 0L
    fun changed(frame: IntArray): Boolean {
        clockMs += 400
        return detector.shifted(frame, clockMs)
    }
    val rng = Random(90)
    val base = IntArray(48*64) { rng.nextInt(25,195)*0x010101 }
    check(!changed(base))
    val swing = base.mapIndexed { i,c -> if (i%48 in 12..35 && i/48 in 16..47) 0 else c+0x202020 }.toIntArray()
    repeat(4) { check(!changed(swing)) }
    val shifted = IntArray(base.size) { base[(it+3)%base.size] }
    repeat(2) { check(!changed(shifted)) }
    check(!changed(base))
    repeat(8) { check(!changed(shifted)) }
    check(changed(shifted))
    detector.reset()
    repeat(5) { check(!changed(shifted)) }
    println("PASS: camera displacement, central swing, brightness changes, short disturbance and realignment")
}
