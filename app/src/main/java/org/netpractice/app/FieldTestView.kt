package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Build
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal fun showFieldTestReport(
    activity: Activity, dir: File, predictions: () -> Map<String, FieldTestPrediction>, onExport: (String) -> Unit
) {
    val store = FieldTestStore.existing(dir) ?: return
    val density = activity.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(16))
    }
    val viewport = ScrollView(activity).apply { addView(content) }
    val dialog = AlertDialog.Builder(activity).setTitle("Field test report").setView(viewport)
        .setPositiveButton("Export CSV", null).setNegativeButton("Close", null)
        .setNeutralButton("Refresh", null).show()

    fun text(value: String, heading: Boolean = false) {
        content.addView(TextView(activity).apply {
            text = value
            textSize = if (heading) 16f else 14f
            setTextColor(if (heading) 0xffc5f965.toInt() else 0xffdfedec.toInt())
            if (heading) {
                setTypeface(typeface, Typeface.BOLD)
                if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            }
            setPadding(0, dp(if (heading) 12 else 4), 0, dp(4))
        })
    }

    fun load(): FieldTestReport? = runCatching {
        check(store.freezePredictions(predictions()))
        store.report(emptyMap())
    }.getOrNull()

    fun refresh() {
        val scrollY = viewport.scrollY
        content.removeAllViews()
        val report = load()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = report?.setup?.revealed == true
        if (report == null) {
            text("Could not read the field test. Refresh to try again.")
            return
        }
        val date = DateFormat.getDateTimeInstance().format(Date(report.setup.epochMillis))
        val settings = listOfNotNull(report.setup.deliverySource.takeIf(String::isNotBlank),
            report.setup.requestedFps?.let { "$it fps requested" }).joinToString(" · ")
        text(listOf(date, report.setup.device, settings).filter(String::isNotBlank).joinToString("\n"))
        val metrics = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Observed" to report.deliveries.size, "Matched" to report.matched, "Missed" to report.missed)
            .forEach { (name, count) ->
                val cell = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(0xff1f4142.toInt())
                    }
                    setPadding(dp(2), dp(10), dp(2), dp(10))
                    addView(TextView(activity).apply {
                        gravity = android.view.Gravity.CENTER
                        text = count.toString()
                        textSize = 23f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (name == "Missed" && count > 0) 0xffffb840.toInt() else 0xfff4f9f5.toInt())
                    })
                    addView(TextView(activity).apply { gravity = android.view.Gravity.CENTER; text = name; textSize = 13f })
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    contentDescription = "$name $count"
                }
                metrics.addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply {
                    if (metrics.childCount > 0) marginStart = dp(6)
                })
            }
        content.addView(metrics, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(6) })
        text("Duplicates  ${report.duplicates}     ·     Unpaired  ${report.unpaired.size}")
        fun action(title: String, perform: () -> Unit) {
            content.addView(Button(activity).apply {
                text = title
                isAllCaps = false
                minHeight = dp(48)
                setOnClickListener { perform() }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        action(report.setup.conditions.ifEmpty { "Log lighting and noise" }) {
            val input = android.widget.EditText(activity).apply {
                hint = "Lighting, background noise or setup"
                setText(report.setup.conditions)
                filters = arrayOf(android.text.InputFilter.LengthFilter(200))
            }
            AlertDialog.Builder(activity).setTitle("Test conditions").setView(input)
                .setPositiveButton("Save") { _, _ ->
                    if (store.conditions(input.text.toString())) refresh()
                }.setNegativeButton("Cancel", null).show()
        }
        if (report.unsuccessful.isNotEmpty()) {
            val failed = report.unsuccessful.count { it.outcome == FieldTestOutcome.FAILED }
            text("$failed failed clip saves · ${report.unsuccessful.size - failed} unfinished")
        }
        text("Shot labels", true)
        if (report.setup.revealed) {
            text("${report.correct}/${report.predictedShots} correct · ${report.predictedShots}/${report.labelledMatches} labelled clips with predictions\n" +
                "Unlabelled  ${report.unreviewed}  ·  Pending  ${report.awaitingAnalysis}  ·  Unclassified  ${report.unclassified}")
            val error = report.meanAbsoluteContactErrorMs?.let {
                String.format(Locale.getDefault(), "%.1f ms mean absolute error", it)
            } ?: "Error unavailable"
            val signed = report.medianSignedContactErrorMs?.let { " · $it ms median signed error" }.orEmpty()
            text("Contact · ${report.predictedContacts}/${report.contactReferences} references with predictions\n$error$signed")
        } else {
            text("${report.unreviewed} deliveries without shot labels · ${report.contactReferences} independent contact frames")
            action("Reveal results") {
                AlertDialog.Builder(activity).setTitle("Reveal test results?")
                    .setMessage("This locks the observer’s shot and contact labels. Mark any remaining visible deliveries first.")
                    .setPositiveButton("Reveal") { _, _ ->
                        if (load() != null && store.reveal()) refresh()
                        else Toast.makeText(activity, "Couldn’t lock this report", Toast.LENGTH_LONG).show()
                    }.setNegativeButton("Cancel", null).show()
            }
        }
        text("Delays", true)
        val trigger = report.medianTriggerDelayMs?.let { "$it ms" } ?: "Unavailable"
        val save = report.medianSaveLatencyMs?.let { "$it ms" } ?: "Unavailable"
        text("Median trigger delay · $trigger\nMedian clip save time · $save")
        text("Clips match the nearest tap within 1.25 seconds. A negative delay means the trigger came before the tap. Save time starts at the trigger.")
        if (report.deliveries.isEmpty()) text("No observer taps were logged.")
        report.deliveries.forEach { delivery ->
            val observation = delivery.observation
            val number = observation.number
            val elapsed = elapsedLabel(report.sessionMs(observation.atNanos))
            text("Delivery $number · $elapsed", true)
            val clip = delivery.primary
            if (clip == null) text("Missed")
            else {
                val capture = buildList {
                    add(when (val duplicates = delivery.clips.size - 1) {
                        0 -> "Recorded"
                        1 -> "Recorded · 1 duplicate clip"
                        else -> "Recorded · $duplicates duplicate clips"
                    })
                    add("${delivery.triggerDelayMs(clip)} ms trigger delay")
                    clip.saveLatencyMs?.let { add("$it ms to save") }
                }.joinToString(" · ")
                text(capture)
                if (report.setup.revealed && observation.expected != null) {
                    val prediction = when (delivery.shotResult) {
                        FieldTestShotResult.PENDING -> "Awaiting analysis"
                        FieldTestShotResult.UNCLASSIFIED -> "Unclassified"
                        FieldTestShotResult.CORRECT -> "${delivery.prediction?.shot} · Correct"
                        FieldTestShotResult.INCORRECT -> "${delivery.prediction?.shot} · Incorrect"
                        else -> null
                    }
                    if (prediction != null) text("App prediction · $prediction")
                }
            }
            val expected = observation.expected?.let { "Expected · $it" } ?: "Label expected shot"
            val file = clip?.let { File(dir, it.clip) }?.takeIf { it.isFile }
            if (report.setup.revealed) {
                observation.expected?.let { text("Expected · $it") }
                delivery.contactReference?.let { text("Observer contact · $it ms") }
                delivery.contactErrorMs?.let { text("Contact error · $it ms") }
            } else {
                action(expected) {
                    showBlindShotLabel(activity, file, "Expected shot · Delivery $number",
                        fieldTestShots + "Clear label") { label ->
                        store.label(number, label.takeUnless { it == "Clear label" }).also { if (it) refresh() }
                    }
                }
                if (file != null) {
                    action(delivery.contactReference?.let { "Observer contact · $it ms" } ?: "Mark observer contact") {
                        showContactFramePicker(activity, file, "Observer contact · Delivery $number",
                            delivery.contactReference, { ms -> store.contact(number, clip.clip, ms).also { if (it) refresh() } },
                            allowClear = delivery.contactReference != null)
                    }
                }
            }
        }
        viewport.post { viewport.scrollTo(0, scrollY) }
    }

    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { refresh() }
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val report = load()
        if (report != null) onExport(report.csv())
        else Toast.makeText(activity, "Could not read the field test", Toast.LENGTH_LONG).show()
    }
    refresh()
}

private fun elapsedLabel(ms: Long): String =
    String.format(Locale.ROOT, "%d:%02d.%03d", ms / 60_000, ms / 1_000 % 60, ms % 1_000)
