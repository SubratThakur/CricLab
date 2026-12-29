package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.roundToInt

/** The player stays paused at the reviewed frame while a tag or the field is being edited. */
internal class ScoreReview(private val activity: Activity, private val store: SessionStore) {
    private val ink = Color.rgb(9, 23, 27)
    private val lime = Color.rgb(197, 250, 103)
    private val muted = Color.rgb(187, 206, 205)
    private var dialog: AlertDialog? = null

    fun close() {
        dialog?.dismiss()
        dialog = null
    }

    fun editShot(session: PracticeSession, index: Int, onSaved: () -> Unit) {
        val previous = session.shot(index)
        val estimate = session.isEstimated(index)
        val analysis = session.analysis(index)
        val boundary = session.boundaryMeters ?: DEFAULT_BOUNDARY_METERS
        val captured = session.deliveryField(index)
        val saved = session.shotField(index)
        var layout = saved ?: captured
        val correction = session.scoring.edits[session.clips[index].name]?.flight
        var shot = previous ?: Shot(aerial = correction == "Lofted")
        val content = column()
        val preview = label("", 21, lime, true).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val reason = label("")
        val plot = WagonWheelView(activity).apply {
            battingHand = session.hand
            allowBeyondRope = true
            contentDescription = "${wheelDirectionDescription(session.hand)} Tap a destination or use the sliders."
        }
        val ground = RadioButton(activity).apply { id = View.generateViewId(); text = "Ground" }
        val aerial = RadioButton(activity).apply { id = View.generateViewId(); text = "Aerial" }
        val types = RadioGroup(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ground, RadioGroup.LayoutParams(0, -2, 1f))
            addView(aerial, RadioGroup.LayoutParams(0, -2, 1f))
            check(if (shot.aerial) aerial.id else ground.id)
        }
        val wicket = CheckBox(activity).apply {
            text = "Mark wicket"
            isChecked = shot.wicket
            isEnabled = session.call(index) != BallCall.HEIGHT
        }
        val direction = label("")
        val distance = label("")
        val angleBar = slider("Direction in degrees clockwise from straight", 359)
        val distanceBar = slider("Shot distance in metres", 100)

        fun refresh() {
            val outcome = evaluateShot(shot, layout, boundary)
            preview.text = resultName(outcome)
            reason.text = outcome.reason
            angleBar.progress = normalizeAngle(shot.angle).roundToInt() % 360
            distanceBar.progress = shot.distance.roundToInt()
            direction.text = "${zones[wheelZone(wheelAngle(angleBar.progress.toDouble(), session.hand))]}  ·  ${angleBar.progress}°"
            distance.text = "Distance  ·  ${distanceBar.progress} m"
            plot.bind(boundary, layout, listOf(shot), listOf(outcome.result))
        }
        plot.onShot = { angle, metres ->
            shot = shot.copy(angle = (angle.roundToInt() % 360).toDouble(), distance = metres.roundToInt().toDouble())
            refresh()
        }
        val changes = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                shot = if (bar === angleBar) shot.copy(angle = value.toDouble()) else shot.copy(distance = value.toDouble())
                refresh()
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        }
        angleBar.setOnSeekBarChangeListener(changes)
        distanceBar.setOnSeekBarChangeListener(changes)
        types.setOnCheckedChangeListener { _, id -> shot = shot.copy(aerial = id == aerial.id); refresh() }
        wicket.setOnCheckedChangeListener { _, checked -> shot = shot.copy(wicket = checked); refresh() }
        refresh()
        content.addView(preview)
        content.addView(reason)
        val layouts = listOfNotNull(saved?.let { "Keep saved field" to it },
            "Field at capture" to captured, "Rescore using the latest field" to session.field).distinctBy { it.second }
        if (layouts.size > 1) {
            content.addView(label("Virtual field", 14, lime))
            val choices = RadioGroup(activity)
            layouts.forEach { (title, field) ->
                choices.addView(RadioButton(activity).apply {
                    id = View.generateViewId()
                    text = title
                    minHeight = dp(48)
                    isChecked = layout == field
                    setOnCheckedChangeListener { _, checked -> if (checked) { layout = field; refresh() } }
                })
            }
            content.addView(choices)
        }
        if (estimate) content.addView(label("Check the estimate. Confirm it as shown or correct the shot below.", 14, lime))
        else content.addView(label("Tap the shot or use the sliders. Choose 0 m for a dot."))
        if (analysis != null) {
            content.addView(trackingSummary(activity, analysis))
            if ((!estimate || correction != null) && analysis.shot != null) {
                val original = analysis.shot
                content.addView(label("Original estimate  ·  ${if (original.aerial) "Aerial" else "Ground"}  ·  ${normalizeAngle(original.angle).roundToInt() % 360}°  ·  ${original.distance.roundToInt()} m"))
            }
        }
        content.addView(plot, plotParams())
        content.addView(types)
        content.addView(label("Saving sets the flight shown in shot review. Verified match results stay separate.", 13))
        content.addView(wicket)
        content.addView(direction)
        content.addView(angleBar)
        content.addView(distance)
        content.addView(distanceBar)
        content.addView(label("Ground shots can be stopped within 3 m of a fielder. Aerial shots within 5 m of a fielder prompt review. Mark a wicket only if you confirm a catch. Reaching the rope scores four on the ground or six in the air.", 13))
        val builder = AlertDialog.Builder(activity)
            .setTitle("Score ball ${index + 1}")
            .setView(scroll(content))
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (estimate) "Confirm" else "Save", null)
        if (previous != null) builder.setNeutralButton("Clear", null)
        val editor = builder.create()
        fun save(value: Shot?) {
            if (!store.saveShot(session, index, value, previewField = layout)) return writeError()
            onSaved()
            editor.dismiss()
        }
        editor.setOnShowListener {
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save(shot) }
            if (previous != null) editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(null) }
        }
        show(editor)
    }

    fun showCard(session: PracticeSession, play: (Int) -> Unit) {
        val card = session.scorecard()
        val boundary = session.boundaryMeters ?: DEFAULT_BOUNDARY_METERS
        val content = column()
        val scored = session.clips.indices.filter { session.shot(it) != null }
        val shots = scored.map { requireNotNull(session.shot(it)) }
        val results = scored.map { requireNotNull(session.result(it)) }
        val faced = card.scoredBalls - card.wides
        val rate = if (faced == 0) "—" else String.format(Locale.getDefault(), "%.1f", 100.0 * card.runs / faced)
        val dir = session.clips.firstOrNull()?.parentFile
        val ledger = dir?.takeIf { it.verificationMode }?.let { MatchLedger.records(it) }
        val actual = ledger?.let { records -> session.clips.map { records[it.name]?.actual } }
        content.addView(label("Virtual  ${card.runs}/${card.wickets}  ·  ${card.scoredBalls} scored", 21, lime, true))
        if (card.extras > 0) {
            content.addView(label(card.extraSummary, 14, Color.WHITE))
            content.addView(label("${card.runs} bat runs + ${card.extras} extras  ·  ${card.overs} legal overs",14,lime))
        }
        if (actual != null) {
            content.addView(label(verifiedSummary(actual.filterNotNull()), 15, Color.WHITE, true))
            content.addView(label("Extras count deliveries with an extra. Extra runs are unknown.", 13))
        }
        content.addView(label("${card.totalBalls} balls  ·  ${card.totalBalls - card.scoredBalls} awaiting review", 15, Color.WHITE))
        val estimates = scored.count { session.isEstimated(it) }
        if (estimates > 0) content.addView(label("Estimated results in totals  ·  $estimates. Open a ball to confirm or correct it.", 14, lime))
        val strip = column().apply { setPadding(0, dp(8), 0, dp(6)) }
        content.addView(strip)
        val dots = results.count { it == "0" }
        content.addView(label("Virtual scoring breakdown", 17, Color.WHITE, true))
        content.addView(AnalysisBars(activity, listOf(
            "Dots" to dots,
            "1–3" to results.count { it in listOf("1", "2", "3") },
            "Fours" to card.fours,
            "Sixes" to card.sixes,
            "Wickets" to card.wickets
        )))
        content.addView(label("Practice strike rate  $rate   ·   $boundary m ${if (session.boundaryMeters == null) "default" else "boundary"}"))
        content.addView(label("Wagon wheel", 19, Color.WHITE, true))
        if (shots.isEmpty()) content.addView(label("Choose a clip below, then tap Score ball to plot a shot."))
        val plot = WagonWheelView(activity).apply {
            battingHand = session.hand
            contentDescription = "Wagon wheel showing ${shots.size} scored balls. ${wheelDirectionDescription(session.hand)}"
            bind(boundary, session.field, shots, results)
        }
        content.addView(plot, plotParams())
        val ballRows = mutableListOf<View>()
        content.addView(wheelLegend(activity, plot, results) { selected ->
            ballRows.forEachIndexed { i, row ->
                row.visibility = if (selected.includes(session.result(i))) View.VISIBLE else View.GONE
            }
        })
        content.addView(label("The current field is shown. Saved scores use the original field until you rescore the ball.", 13))
        val reviews = session.reviews(CalibrationSummary(store))
        content.addView(label("Timing, flight and power", 19, Color.WHITE, true))
        content.addView(label(reviews.reviewSummary()))
        content.addView(label("Includes estimates and edits. Missing readings are excluded. Flight corrections apply to the virtual score.", 13))
        content.addView(WeightTransferView(activity, reviews.mapNotNull { it.transfer }))
        content.addView(label("Ball by ball", 19, Color.WHITE, true))
        val builder = AlertDialog.Builder(activity)
            .setTitle("Session scorecard")
            .setView(scroll(content))
            .setPositiveButton("Close", null)
            .setNeutralButton("Edit field", null)
        val summary = builder.create()
        bindStrip(strip, session, actual) { index -> summary.dismiss(); play(index) }
        summary.setOnShowListener {
            summary.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                editField(activity, boundary, session.field, session.hand) { positions ->
                    if (store.saveField(session, positions)) plot.bind(boundary, session.field, shots, results)
                    else writeError()
                }
            }
        }
        session.clips.indices.forEach { index ->
            val shot = session.shot(index)
            val outcome = session.outcome(index)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(52)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply { setColor(ink); cornerRadius = dp(10).toFloat() }
                isFocusable = true
                setOnClickListener { summary.dismiss(); play(index) }
            }
            val icon = if (session.clips[index].isFile) "▶" else "•"
            val result = listOfNotNull(session.call(index)?.let { "${it.label} +1" }, outcome?.let { resultName(it) })
                .joinToString(" · ").ifEmpty { "Awaiting review" }
            row.addView(label("$icon   Ball ${index + 1}  ·  Virtual · $result", 15, lime, true))
            if (actual != null) row.addView(label("Match · ${matchOutcomes[actual[index]] ?: "Unverified"}", 14, Color.WHITE, true))
            row.addView(label(reviews[index].summary,14,Color.WHITE))
            if (shot != null && outcome != null) {
                row.addView(label("Virtual · ${if (shot.aerial) "Aerial" else "Ground"}  ·  ${normalizeAngle(shot.angle).roundToInt() % 360}°  ·  ${shot.distance.roundToInt()} m", 14, Color.WHITE))
                val source = if (session.isEstimated(index)) "Estimated" else "Reviewed"
                row.addView(label("$source  ·  ${outcome.reason}", 13))
            }
            ballRows.add(row)
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        show(summary)
    }

    private fun bindStrip(container: LinearLayout, session: PracticeSession, actual: List<String?>?, play: (Int) -> Unit) {
        val count = session.clips.size
        if (count == 0) return
        val last = (count - 1) / 6
        var page = last
        val header = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val earlier = label("‹", 26, lime, true)
        val later = label("›", 26, lime, true)
        val range = label("", 15, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        header.addView(earlier, LinearLayout.LayoutParams(dp(48),dp(48)))
        header.addView(range, LinearLayout.LayoutParams(0,-2,1f))
        header.addView(later, LinearLayout.LayoutParams(dp(48),dp(48)))
        container.addView(header)
        val cells = LinearLayout(activity)
        val scroller = HorizontalScrollView(activity).apply { addView(cells); isFillViewport = true }
        container.addView(scroller)
        container.addView(label(if (actual == null) "Tap a ball to review · ~ estimate · — unscored"
            else "V virtual · M verified match · ~ estimate · — pending", 13))
        fun render() {
            val start = page * 6
            val end = minOf(start + 6, count)
            range.text = "Balls ${start+1}–$end of $count"
            earlier.isEnabled = page > 0
            later.isEnabled = page < last
            for (arrow in listOf(earlier, later)) arrow.alpha = if (arrow.isEnabled) 1f else .3f
            cells.removeAllViews()
            scroller.scrollTo(0,0)
            for (index in start until end) {
                val result = session.displayResult(index)
                val estimate = session.isEstimated(index)
                val virtual = (if (estimate) "~" else "") + (result ?: "—")
                val text = if (actual == null) virtual else "V $virtual\nM ${actual[index] ?: "—"}"
                val cell = label("${index+1}\n$text", 14, if (result == null) muted else lime, true).apply {
                    gravity = Gravity.CENTER
                    minWidth = dp(48)
                    minHeight = dp(54)
                    background = GradientDrawable().apply { setColor(ink); cornerRadius = dp(8).toFloat() }
                    contentDescription = "Ball ${index+1}, virtual ${if (estimate) "estimate" else "score"} " +
                        (result?.let { matchOutcomes[it] ?: it } ?: "pending") +
                        (if (actual == null) "" else ", match ${matchOutcomes[actual[index]] ?: "unverified"}")
                    isFocusable = true
                    setOnClickListener { play(index) }
                }
                cells.addView(cell, LinearLayout.LayoutParams(-2,-2,1f).apply { marginEnd = dp(3) })
            }
        }
        earlier.contentDescription = "Previous six balls"
        later.contentDescription = "Next six balls"
        earlier.gravity = Gravity.CENTER
        later.gravity = Gravity.CENTER
        earlier.isFocusable = true
        later.isFocusable = true
        earlier.setOnClickListener { page--; render() }
        later.setOnClickListener { page++; render() }
        render()
    }

    private fun resultName(outcome: ShotOutcome) = when (outcome.result) {
        "W" -> if (outcome.rule == ShotRule.VIRTUAL_CATCH) "Virtual catch" else "Wicket"
        "0" -> "Dot ball"
        "1" -> "1 run"
        else -> "${outcome.result} runs"
    }

    private fun writeError() = Toast.makeText(activity, "Couldn’t save changes. Check free space and try again.", Toast.LENGTH_LONG).show()

    private fun show(next: AlertDialog) {
        close()
        dialog = next
        next.setOnDismissListener { if (dialog === next) dialog = null }
        next.show()
        next.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(Color.rgb(16, 38, 43))
            cornerRadius = dp(18).toFloat()
        })
    }

    private fun label(value: String, size: Int = 14, color: Int = muted, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        setPadding(0, dp(5), 0, dp(5))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun slider(description: String, limit: Int) = SeekBar(activity).apply {
        max = limit
        minimumHeight = dp(48)
        contentDescription = description
    }

    private fun column() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(10), dp(20), dp(14))
    }

    private fun plotParams() = LinearLayout.LayoutParams(-1, -2).apply { gravity = Gravity.CENTER_HORIZONTAL }
    private fun scroll(content: View) = ScrollView(activity).apply { addView(content) }
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()
}
