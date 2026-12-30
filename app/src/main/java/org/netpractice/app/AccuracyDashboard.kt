package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.concurrent.thread

/** Summarises only deliveries for which the user supplied a ground truth. */
internal fun showAccuracy(activity: Activity, store: SessionStore, openBall: (java.io.File) -> Unit) {
    val density = activity.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(16))
    }
    fun text(value: String, size: Float = 14f, bold: Boolean = false): TextView =
        TextView(activity).apply {
            this.text = value
            textSize = size
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(5), 0, dp(5))
        }
    content.addView(text("Loading verified deliveries…"))
    val dialog = AlertDialog.Builder(activity).setTitle("Prediction accuracy")
        .setView(ScrollView(activity).apply { addView(content) })
        .setPositiveButton("Close", null).show()

    thread(name = "accuracy-dashboard") {
        data class Example(val title: String, val file: java.io.File, val entry: MatchEntry)
        val samples = store.sessions().filterNot { it.guest }.flatMap { session ->
            val dir = session.clips.firstOrNull()?.parentFile
            if (dir == null || !dir.verificationMode) emptyList()
            else {
                val entries = MatchLedger.records(dir)
                session.clips.mapIndexedNotNull { i, file ->
                    entries[file.name]?.let { Example("${session.title} · Ball ${i+1}", file, it) }
                }
            }
        }
        val metrics = matchLearningMetrics(samples.map { it.entry })
        activity.runOnUiThread {
            if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            content.removeAllViews()
            content.addView(Button(activity).apply {
                text = "Validate personal learning"
                isAllCaps = false
                minHeight = dp(48)
                setOnClickListener {
                    AlertDialog.Builder(activity).setTitle("Choose your batting profile")
                        .setItems(BattingHand.entries.map { it.label }.toTypedArray()) { _, index ->
                            showPersonalEvaluation(activity, store, BattingHand.entries[index])
                        }.setNegativeButton("Cancel", null).show()
                }
            })
            val shots = metrics.stroke.displayed
            val outcomes = metrics.outcome.displayed
            if (shots.verified + outcomes.verified == 0) {
                content.addView(text("No verified deliveries yet", 17f, true))
                content.addView(text("Select Match verification before recording. Confirm the outcome or label the shot after a delivery. You can also do this later from Sessions."))
                return@runOnUiThread
            }
            fun label(value: String?): String = matchOutcomes[value] ?: value ?: "No prediction"
            fun percentage(value: Double?) = value?.let { String.format(Locale.getDefault(), "%.0f%%", it * 100) } ?: "—"
            fun headline(name: String, values: PredictionMetrics) {
                if (values.verified == 0) return
                content.addView(text("$name · ${values.correct} correct from ${values.verified} labelled",17f,true).apply {
                    setTextColor(Color.rgb(197,249,101))
                })
                val accuracy = if (values.predicted == 0) "No predictions"
                    else "${percentage(values.accuracy)} accuracy (${values.correct}/${values.predicted})"
                content.addView(text("$accuracy  ·  ${percentage(values.coverage)} coverage (${values.predicted}/${values.verified})\n${values.predicted-values.correct} incorrect  ·  ${values.abstained} unknown"))
            }
            headline("Shots",shots)
            headline("Outcomes",outcomes)
            content.addView(text("Accuracy counts correct suggestions among predictions. Coverage measures how often the app made a prediction. For match accuracy, wickets take priority, then wides and no-balls, byes and leg byes, and batter runs."))
            content.addView(text("Original predictions come from the app. Suggestions include local learning. Tap a count in a table to review those balls."))
            val paired = metrics.personal
            content.addView(text("Historical personal predictions", 16f, true))
            if (paired.labelled == 0) {
                content.addView(text("No labelled match deliveries have a saved personal prediction yet."))
            } else {
                content.addView(text("${paired.labelled} labelled balls with a personal prediction · original ${paired.originalCorrect}/${paired.labelled} correct (${percentage(paired.originalCorrect.toDouble() / paired.labelled)}) · personal ${paired.personalCorrect}/${paired.labelled} correct (${percentage(paired.personalCorrect.toDouble() / paired.labelled)})"))
                content.addView(text("Original coverage ${paired.originalPredicted}/${paired.labelled} · ${percentage(paired.originalPredicted.toDouble() / paired.labelled)} · personal coverage ${paired.labelled}/${paired.labelled} · 100%. Unknown original predictions count as not correct in this comparison."))
                paired.byFamily.forEach { family ->
                    content.addView(text("${label(family.family)} · ${family.labelled} labelled · original ${family.originalCorrect}/${family.labelled} · personal ${family.personalCorrect}/${family.labelled} · original coverage ${family.originalPredicted}/${family.labelled} (${percentage(family.originalPredicted.toDouble() / family.labelled)})"))
                }
                content.addView(text("Only labelled match balls where the personal model made a prediction are included. Small samples and which balls you label can skew the result."))
            }
            if (shots.verified == 0) content.addView(text("Label actual shots from Sessions to see the shot matrix."))
            if (outcomes.verified == 0) content.addView(text("Verify outcomes from Sessions to see the outcome matrix."))
            fun section(title: String, metrics: PredictionMetrics, byShot: Boolean = false, original: Boolean = false) {
                if (metrics.verified == 0) return
                content.addView(text(title, 16f, true).apply {
                    setTextColor(Color.rgb(197, 250, 103))
                    setPadding(0, dp(18), 0, dp(4))
                })
                val detail = if (metrics.predicted == 0) "No predictions · 0% coverage"
                    else "${metrics.correct}/${metrics.predicted} correct · ${percentage(metrics.accuracy)} accuracy · ${percentage(metrics.coverage)} coverage (${metrics.predicted}/${metrics.verified})"
                content.addView(text("${metrics.verified} labelled · ${metrics.abstained} unknown\n$detail"))
                val actuals = metrics.confusion.map { it.actual }.distinct().sorted()
                val predicted = metrics.confusion.map { it.predicted }.distinct().sortedWith(compareBy(nullsLast()) { it })
                val table = TableLayout(activity)
                fun cell(value: String, header: Boolean) = text(value, 13f, header).apply {
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                }
                table.addView(TableRow(activity).apply {
                    addView(cell("Actual", true))
                    predicted.forEach { addView(cell(label(it), true)) }
                })
                actuals.forEach { actual ->
                    table.addView(TableRow(activity).apply {
                        addView(cell(label(actual), true))
                        predicted.forEach { prediction ->
                            val count = metrics.confusion.firstOrNull { it.actual == actual && it.predicted == prediction }?.count ?: 0
                            addView(cell(count.toString(), false).apply {
                                gravity = android.view.Gravity.CENTER
                                if (actual == prediction) setBackgroundColor(Color.argb(40, 197, 250, 103))
                                contentDescription = "Actual ${label(actual)}, predicted ${label(prediction)}, $count deliveries"
                                minWidth = dp(48)
                                minHeight = dp(48)
                                if (count > 0) {
                                    isFocusable = true
                                    setOnClickListener {
                                        val balls = samples.filter { sample ->
                                            val item = sample.entry
                                            val observed = if (byShot) item.actualStroke else item.actual
                                            val guess = if (byShot) {
                                                if (original) item.rawStroke else item.suggestedStroke
                                            } else if (original) item.raw else item.suggestion
                                            observed == actual && guess == prediction
                                        }
                                        AlertDialog.Builder(activity).setTitle("${label(actual)} · predicted ${label(prediction)}")
                                            .setItems(balls.map { it.title + if (it.file.isFile) "" else " · Video removed" }.toTypedArray()) { _, i ->
                                                dialog.dismiss()
                                                openBall(balls[i].file)
                                            }.setNegativeButton("Back",null).show()
                                    }
                                }
                            })
                        }
                    })
                }
                if (byShot) {
                    actuals.forEach { actual ->
                        val entries = metrics.confusion.filter { it.actual == actual }
                        val attempted = entries.filter { it.predicted != null }.sumOf { it.count }
                        val correct = entries.filter { it.predicted == actual }.sumOf { it.count }
                        val accuracy = if (attempted == 0) null else correct.toDouble() / attempted
                        val total = entries.sumOf { it.count }
                        val score = if (attempted == 0) "$total unknown · 0% coverage" else
                            "$correct/$attempted correct · ${percentage(accuracy)} accuracy · $attempted/$total coverage (${percentage(attempted.toDouble() / total)}) · ${total - attempted} unknown"
                        content.addView(text("${label(actual)} · $score"))
                    }
                }
                content.addView(text("Actual ↓  /  Predicted → · Scroll sideways for more", 14f, true))
                content.addView(HorizontalScrollView(activity).apply {
                    isFillViewport = false
                    addView(table, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                })
            }
            section("Shot · suggested", shots, true)
            section("Shot · original", metrics.stroke.raw, true, original = true)
            section("Outcome · suggested", metrics.outcome.displayed)
            section("Outcome · original", metrics.outcome.raw, original = true)
        }
    }
}


private fun showPersonalEvaluation(activity: Activity, store: SessionStore, hand: BattingHand) {
    val density = activity.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(16))
    }
    val view = ScrollView(activity).apply { addView(content) }
    val dialog = AlertDialog.Builder(activity).setTitle("Personal evaluation · ${hand.label}")
        .setView(view).setNegativeButton("Close", null).show()
    fun text(value: String) {
        content.addView(TextView(activity).apply {
            text = value
            textSize = 15f
            setPadding(0, dp(6), 0, dp(6))
        })
    }
    fun action(title: String, enabled: Boolean = true, run: () -> Unit) {
        content.addView(Button(activity).apply {
            text = title
            isAllCaps = false
            isEnabled = enabled
            minHeight = dp(48)
            setOnClickListener { run() }
        })
    }
    fun notify(value: String) = Toast.makeText(activity, value, Toast.LENGTH_LONG).show()
    fun draw() {
        if (!dialog.isShowing) return
        content.removeAllViews()
        val status = store.evaluationStatus(hand)
        val result = status.result
        if (!status.started || status.adopted) {
            if (status.adopted) text("The validated snapshot is active for this batting profile.")
            val count = store.examples(hand).size
            text("$count usable training examples. Lock the candidate before recording two later personal nets sessions. Use this screen to label at least 12 comparable deliveries across both sessions.")
            if (!status.adopted && store.activeLearningModel(hand) == null)
                text("The first evaluation uses the original app model for live suggestions until a candidate passes.")
            action("Lock candidate", count >= 3) {
                if (store.lockEvaluation(hand)) draw() else notify("Couldn’t lock the candidate")
            }
        }
        if (status.started && result.balls.isEmpty()) {
            text("The first two completed personal nets sessions after the lock form the test set. Record both sessions, then open this report after processing.")
            action("Load later sessions") {
                val pending = store.evaluationFilesNeedingAnalysis(hand)
                if (pending.isEmpty()) {
                    if (!store.freezeEvaluation(hand)) notify("Couldn’t read the evaluation cohort")
                    draw()
                } else {
                    content.removeAllViews()
                    text("Preparing ${pending.size} clips for review…")
                    var remaining = pending.size
                    pending.forEach { clip ->
                        VisionQueue.enqueue(store, clip) {
                            remaining--
                            if (remaining == 0) {
                                if (!store.freezeEvaluation(hand, analysisAttempted = true))
                                    notify("Couldn’t read the evaluation cohort")
                                draw()
                            }
                        }
                    }
                }
            }
        }
        if (result.balls.isNotEmpty()) {
            text("${result.sessions} locked sessions · ${result.reviewed}/${result.balls.size} independent labels")
            if (result.reviewed < result.balls.size && !status.adopted) {
                text("Label the observed shot from the video. Predictions stay hidden until these labels are complete.")
                result.balls.filter { it.actual == null && !it.ungradable && !it.excludedAfterLock }.forEach { ball ->
                    val session = result.balls.map { it.clip.parentFile }.distinct().indexOf(ball.clip.parentFile) + 1
                    val number = result.balls.filter { it.clip.parentFile == ball.clip.parentFile }.indexOf(ball) + 1
                    val title = "Session $session · Ball $number"
                    action(title) {
                        val choices = if (ball.clip.isFile) matchStrokes + UNGRADABLE_EVALUATION else listOf(UNGRADABLE_EVALUATION)
                        showBlindShotLabel(activity, ball.clip, title, choices) { label ->
                            store.labelEvaluation(hand, ball.clip, label).also { if (it) draw() }
                        }
                    }
                }
                if (result.balls.any { it.excludedAfterLock })
                    text("A delivery was excluded after the cohort was fixed. End this evaluation before trying again.")
            } else {
                text("On the ${result.comparable} balls with predictions from both models\nCurrent model ${result.originalComparableCorrect}/${result.comparable} correct · Candidate ${result.candidateComparableCorrect}/${result.comparable} correct")
                text("Across ${result.count} gradable balls\nCurrent model ${result.originalCoverage}/${result.count} coverage, ${result.originalCorrect} correct\nCandidate ${result.candidateCoverage}/${result.count} coverage, ${result.candidateCorrect} correct")
                if (!status.adopted) {
                    text(result.rejection ?: "This candidate met the adoption threshold.")
                    action("Adopt candidate", result.rejection == null) {
                        if (store.adoptEvaluation(hand)) draw() else notify("Candidate does not meet the adoption threshold")
                    }
                }
            }
        }
        if (status.started && !status.adopted) action("End evaluation") {
            AlertDialog.Builder(activity).setTitle("End this evaluation?")
                .setMessage("The recorded evaluation sessions stay excluded from training.")
                .setPositiveButton("End") { _, _ ->
                    if (store.closeEvaluation(hand)) draw() else notify("Couldn’t end this evaluation")
                }.setNegativeButton("Cancel", null).show()
        }
        action("Reset personal learning") {
            AlertDialog.Builder(activity).setTitle("Reset ${hand.label.lowercase()} learning?")
                .setMessage("This removes the active model, training examples and test results for this profile. Video, shot labels and match scorecards stay available.")
                .setPositiveButton("Reset") { _, _ ->
                    if (store.resetPersonalLearning(hand)) draw() else notify("Couldn’t reset this profile")
                }.setNegativeButton("Cancel", null).show()
        }
    }
    draw()
}
