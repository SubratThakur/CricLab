package org.netpractice.app

import java.io.File
import java.nio.file.Files

fun main() {
    val dir = Files.createTempDirectory("field-test").toFile()
    try {
        fun ns(ms: Long) = ms * NANOS_PER_MS
        val test = FieldTestStore.open(dir, "Observer's \"phone\", Android", 60, "Bowler", ns(10_000))
        check(FieldTestStore.exists(dir))
        check(test.marked == 0)
        listOf(12_000L, 15_000L, 18_000L, 21_000L, 24_000L, 24_900L).forEach { check(test.mark(ns(it))) }
        check(test.label(1, "Drive"))
        check(test.label(2, "Sweep"))
        check(test.label(3, "No shot"))
        check(test.label(4, "Drive"))
        check(test.label(5, "Defensive block"))
        check(test.label(6, "Other"))
        check(test.label(6, null))
        check(!test.label(7, "Drive"))
        check(!test.label(1, "Unknown label"))

        fun attempt(name: String, event: Long, trigger: Long, save: Long? = trigger + 600, success: Boolean = true): File {
            val file = File(dir, "$name.mp4")
            check(test.started(file, ns(event), ns(trigger), "bowler"))
            if (save != null) check(test.finished(file, ns(save), success))
            return file
        }

        attempt("first", 11_850, 12_300, 12_900)
        attempt("duplicate", 12_300, 12_500)
        attempt("second", 14_800, 14_900, 15_700)
        attempt("third", 18_100, 18_210)
        attempt("failure", 21_005, 21_080, success = false)
        attempt("unfinished", 21_050, 21_056, save = null)
        attempt("recovered", 23_950, 24_100, save = null).writeText("published clip")
        attempt("nearest", 24_200, 24_250)
        attempt("outside", 27_000, 27_200)
        check(!test.started(File(dir, "first.mp4"), ns(11_851), ns(12_304), "bowler"))
        val reloaded = checkNotNull(FieldTestStore.existing(dir))
        check(reloaded.marked == 6)
        val predictions = mapOf("first.mp4" to FieldTestPrediction("Sweep"), "second.mp4" to FieldTestPrediction("Sweep"),
            "third.mp4" to FieldTestPrediction(null))
        val report = reloaded.report(predictions)
        check(report.matched == 4 && report.missed == 2 && report.duplicates == 2)
        check(report.unpaired.single().clip == "outside.mp4")
        check(report.unsuccessful.map { it.outcome }.toSet() == setOf(FieldTestOutcome.FAILED, FieldTestOutcome.UNFINISHED))
        check(report.deliveries[0].primary?.clip == "first.mp4")
        check(report.deliveries[0].triggerDelayMs(checkNotNull(report.deliveries[0].primary)) == 300L)
        check(report.deliveries[1].triggerDelayMs(checkNotNull(report.deliveries[1].primary)) == -100L)
        check(report.deliveries[4].primary?.outcome == FieldTestOutcome.RECOVERED)
        check(report.deliveries[4].primary?.saveLatencyMs == null)
        check(report.deliveries[5].primary == null && report.deliveries[5].observation.expected == null)
        check(report.correct == 1 && report.incorrect == 1 && report.unreviewed == 1)
        check(report.unclassified == 1 && report.awaitingAnalysis == 1)
        check(report.medianTriggerDelayMs == 155L && report.medianSaveLatencyMs == 600L)

        check(reloaded.contact(1, "first.mp4", 0))
        check(reloaded.contact(2, "second.mp4", 1100))
        check(reloaded.contact(3, "third.mp4", 700))
        check(reloaded.conditions("Low sun · loud background"))
        check(reloaded.freezePredictions(mapOf(
            "first.mp4" to FieldTestPrediction("Sweep", 20), "second.mp4" to FieldTestPrediction("Sweep", 1080),
            "third.mp4" to FieldTestPrediction(null)
        )))
        check(reloaded.freezePredictions(mapOf("first.mp4" to FieldTestPrediction("Drive", 50))))
        check(reloaded.reveal())
        check(!reloaded.contact(1, "first.mp4", 50) && !reloaded.label(1, "Sweep"))
        val frozen = reloaded.report(emptyMap())
        check(frozen.setup.revealed && frozen.setup.conditions == "Low sun · loud background")
        check(frozen.contactReferences == 3 && frozen.predictedContacts == 2)
        check(frozen.meanAbsoluteContactErrorMs == 20.0 && frozen.medianSignedContactErrorMs == 0L)
        check(frozen.deliveries[0].contactErrorMs == 20L && frozen.deliveries[1].contactErrorMs == -20L)
        check(frozen.csv().contains("\"incorrect\",0,20,20"))
        val falseStart = File(dir, "first.mp4").apply { writeText("published") }
        check(falseStart.setExcluded(true))
        val afterExclusion = reloaded.report(emptyMap())
        check(afterExclusion.unpaired.any { it.clip == falseStart.name && it.excluded })
        check(afterExclusion.contactReferences == 2 && afterExclusion.predictedContacts == 1)
        check(afterExclusion.incorrect == 0)
        val csv = report.csv()
        check(csv.contains("\"Observer's \"\"phone\"\", Android\""))
        check(csv.contains("\"missed_delivery\",,,4,11000,\"Drive\""))
        check(csv.contains("\"matched_delivery\",,,1,2000,\"Drive\",\"first.mp4\",\"bowler\",\"saved\",1850,2300,2900,-150,300,600,\"classified\",\"Sweep\",\"incorrect\""))
        check(csv.contains("\"summary\",\"requested_fps\",60"))
        check(csv.contains("\"summary\",\"match_window_ms\",1250"))

        val boundary = fieldTestReport(report.setup, 0, listOf(FieldTestObservation(1, ns(4_000), null)),
            listOf(FieldTestAttempt("inside", ns(5_250), ns(5_250), ns(5_251), "bowler", FieldTestOutcome.SAVED),
                FieldTestAttempt("outside", ns(5_250) + 1, ns(5_251), ns(5_252), "bowler", FieldTestOutcome.SAVED)),
            emptyMap())
        check(boundary.matched == 1 && boundary.unpaired.single().clip == "outside")
    } finally {
        dir.deleteRecursively()
    }
    println("PASS: field-test persistence, timing, misses, duplicates, unpaired and failed saves, shot labels and CSV")
}
