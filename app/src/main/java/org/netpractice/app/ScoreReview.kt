package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.Spinner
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
        var directionSet = previous != null && previous.distance > 0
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
            preview.text = if (shot.distance > 0 && !directionSet) "Set direction to preview score" else resultName(outcome)
            reason.text = if (shot.distance > 0 && !directionSet) "" else outcome.reason
            angleBar.progress = normalizeAngle(shot.angle).roundToInt() % 360
            distanceBar.progress = shot.distance.roundToInt()
            direction.text = if (directionSet) "${cricketRegion(wheelAngle(angleBar.progress.toDouble(), session.hand))}  ·  ${angleBar.progress}°"
                else "Direction not set · tap the wheel or adjust direction"
            distance.text = "Distance  ·  ${distanceBar.progress} m"
            val previewShots = if (shot.distance > 0 && !directionSet) emptyList() else listOf(shot)
            plot.bind(boundary, layout, previewShots, if (previewShots.isEmpty()) emptyList() else listOf(outcome.result))
        }
        plot.onShot = { angle, metres ->
            directionSet = metres > 0
            shot = shot.copy(angle = (angle.roundToInt() % 360).toDouble(), distance = metres.roundToInt().toDouble())
            refresh()
        }
        val changes = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (bar === angleBar) directionSet = true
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
        if (session.scoring.edits[session.clips[index].name]?.runs != null)
            content.addView(label("Saving this path replaces your runs edit with the field result shown above.", 13, lime))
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
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (shot.distance > 0 && !directionSet) {
                    Toast.makeText(activity, "Set a direction on the wheel or direction slider", Toast.LENGTH_LONG).show()
                } else save(shot)
            }
            if (previous != null) editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(null) }
        }
        show(editor)
    }

    fun showCard(session: PracticeSession, play: (Int) -> Unit) {
        val card = session.scorecard()
        val boundary = session.boundaryMeters ?: DEFAULT_BOUNDARY_METERS
        val content = column()
        val scored = session.clips.indices.filter { session.result(it) != null }
        val plotted = scored.filter { session.shot(it) != null }
        val shots = plotted.map { requireNotNull(session.shot(it)) }
        val results = scored.map { requireNotNull(session.result(it)) }
        val wheelResults = plotted.map { requireNotNull(session.result(it)) }
        val faced = scored.size
        val rate = if (faced == 0) "—" else String.format(Locale.getDefault(), "%.1f", 100.0 * card.runs / faced)
        val entries = if (session.directory?.verificationMode == true) session.matchEntries() else null
        val pending = session.clips.indices.filter { i ->
            if (entries != null) entries[i].needsMatchReview()
            else session.needsNetsReview(i)
        }.toSet()
        if (entries != null) content.addView(matchScorebookView(activity, session, entries))
        val savedTotal = if (card.scoredBalls == 0) "—" else "${card.runs}/${card.wickets}"
        content.addView(label("Runs  $savedTotal  ·  ${card.scoredBalls} scored", 21, lime, true))
        val reviews = session.reviews(CalibrationSummary(store))
        if (card.extras > 0) {
            content.addView(label(card.extraSummary, 14, Color.WHITE))
            content.addView(label("${card.runs} bat runs + ${card.extras} extras  ·  ${card.overs} legal overs",14,lime))
        }
        content.addView(label("${card.totalBalls} balls  ·  ${card.totalBalls - card.scoredBalls} without scores", 15, Color.WHITE))
        if (session.missedCount > 0) content.addView(label("${session.missedCount} missed · excluded from runs and overs",14,lime))
        val estimates = scored.count { session.isEstimated(it) }
        if (estimates > 0) content.addView(label("Estimated results in totals  ·  $estimates. Open a ball to confirm or correct it.", 14, lime))
        val strip = column().apply { setPadding(0, dp(8), 0, dp(6)) }
        content.addView(strip)
        val next = Button(activity).apply {
            text = "Next unresolved ball · ${pending.size} left"
            visibility = if (pending.isEmpty()) View.GONE else View.VISIBLE
        }
        content.addView(next)
        val dots = results.count { it == "0" }
        content.addView(label("Scoring breakdown", 17, Color.WHITE, true))
        content.addView(AnalysisBars(activity, listOf(
            "Dots" to dots,
            "1–3" to results.count { it in listOf("1", "2", "3") },
            "Fours" to card.fours,
            "Sixes" to card.sixes,
            "Wickets" to card.wickets
        )))
        content.addView(label("Practice strike rate  $rate   ·   $boundary m ${if (session.boundaryMeters == null) "default" else "boundary"}"))
        content.addView(label("Wagon wheel", 19, Color.WHITE, true))
        val plot = WagonWheelView(activity).apply {
            battingHand = session.hand
            showSectorShares = true
            contentDescription = "Wagon wheel showing ${shots.count { it.distance > 0 }} plotted balls. ${wheelDirectionDescription(session.hand)}"
            bind(boundary, session.field, shots, wheelResults)
        }
        content.addView(plot, plotParams())
        val ballRows = mutableListOf<View>()
        val pendingOnly = CheckBox(activity).apply {
            text = "Unresolved balls only · ${pending.size}"
            minimumHeight = dp(48)
            isEnabled = pending.isNotEmpty()
        }
        val count = label("",13).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        fun filterRows() {
            ballRows.forEachIndexed { i, row ->
                row.visibility = if ((!pendingOnly.isChecked || i in pending) && plot.filter.includes(session.result(i)))
                    View.VISIBLE else View.GONE
            }
            count.text = "${ballRows.count { it.visibility == View.VISIBLE }} of ${session.clips.size} balls ${if (wheelResults.isEmpty()) "" else "· includes wheel colour filter"}"
        }
        pendingOnly.setOnCheckedChangeListener { _, _ -> filterRows() }
        if (wheelResults.isNotEmpty()) content.addView(wheelLegend(activity, plot, wheelResults) { filterRows() })
        content.addView(label("The current field is shown. Saved scores use the original field until you rescore the ball.", 13))
        if (session.clips.isNotEmpty()) content.addView(Button(activity).apply {
            text = "Inspect saved fields by ball"
            setOnClickListener { inspectField(session, boundary) }
        })
        val battingReviews = reviews.filterIndexed { i, _ -> session.call(i) != BallCall.WIDE }
        content.addView(practiceTechniqueCards(activity, battingReviews),
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(12), 0, dp(12)) })
        content.addView(label("Ball by ball", 19, Color.WHITE, true))
        content.addView(pendingOnly)
        content.addView(count)
        val builder = AlertDialog.Builder(activity)
            .setTitle("Session scorecard")
            .setView(scroll(content))
            .setPositiveButton("Close", null)
            .setNeutralButton("Edit field", null)
        val summary = builder.create()
        next.setOnClickListener { pending.firstOrNull()?.let { summary.dismiss(); play(it) } }
        bindStrip(strip, session, entries) { index -> summary.dismiss(); play(index) }
        summary.setOnShowListener {
            summary.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                editField(activity, boundary, session.field, session.hand) { positions ->
                    if (store.saveField(session, positions)) plot.bind(boundary, session.field, shots, wheelResults)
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
            row.addView(label("$icon   Ball ${index + 1}  ·  $result", 15, lime, true))
            if (entries != null) {
                val record = entries[index]
                row.addView(label("Match · ${record?.actualLabel ?: "Unverified"}" +
                    if (record?.actual != null && record.needsMatchReview()) " · Check details" else "", 14, Color.WHITE, true))
            }
            if (session.call(index) != BallCall.WIDE) row.addView(label(reviews[index].summary,14,Color.WHITE))
            if (session.call(index) != BallCall.WIDE && (shot?.distance ?: 0.0) <= 0.0)
                row.addView(label("Direction not plotted · tap to review", 13, lime))
            if (shot != null && outcome != null) {
                val direction = if (shot.distance > 0) "${cricketRegion(wheelAngle(shot.angle, session.hand))} · ${normalizeAngle(shot.angle).roundToInt() % 360}° · " else ""
                row.addView(label("${if (shot.aerial) "Lofted" else "Grounded"} · $direction${shot.distance.roundToInt()} m", 14, Color.WHITE))
                val source = if (session.isEstimated(index)) "Estimated" else "Reviewed"
                row.addView(label("$source  ·  ${outcome.reason}", 13))
            }
            ballRows.add(row)
            content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        filterRows()
        show(summary)
    }

    private fun inspectField(session: PracticeSession, boundary: Int) {
        val content = column()
        val picker = Spinner(activity).apply {
            contentDescription = "Choose a ball to inspect"
            minimumHeight = dp(48)
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
                session.clips.indices.map { "Ball ${it+1} · ${session.displayResult(it) ?: "unscored"}" })
        }
        content.addView(picker)
        val useCapture = CheckBox(activity).apply { text = "Show field at capture"; minimumHeight = dp(48) }
        content.addView(useCapture)
        val status = label("", 15, lime, true)
        val field = WagonWheelView(activity).apply { battingHand = session.hand }
        val list = label("")
        content.addView(status)
        content.addView(field, plotParams())
        content.addView(list)
        fun draw(index: Int) {
            if (index !in session.clips.indices) return
            val saved = session.shotField(index)
            val original = session.deliveryField(index)
            useCapture.visibility = if (saved != null && saved != original) View.VISIBLE else View.GONE
            val captured = saved == null || useCapture.isChecked && saved != original
            val layout = if (captured) original else requireNotNull(saved)
            val shot = session.shot(index)
            status.text = (if (captured) "Capture field" else "Saved scoring field") +
                " · ${layout.size} fielders" + if (layout == session.field) " · Same as current" else ""
            field.bind(boundary,layout,listOfNotNull(shot),listOfNotNull(session.result(index)))
            field.contentDescription = "Ball ${index+1}. ${status.text}. ${wheelDirectionDescription(session.hand)}"
            list.text = layout.mapIndexed { i, position ->
                "${i+1} · ${cricketRegion(wheelAngle(position.angle,session.hand))} · ${normalizeAngle(position.angle).roundToInt()%360}° · ${position.distance.roundToInt()} m"
            }.joinToString("\n")
        }
        picker.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                useCapture.isChecked = false
                draw(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        useCapture.setOnCheckedChangeListener { _, _ -> draw(picker.selectedItemPosition) }
        draw(0)
        AlertDialog.Builder(activity).setTitle("Saved fields").setView(scroll(content))
            .setPositiveButton("Close",null).show()
    }

    private fun bindStrip(container: LinearLayout, session: PracticeSession, entries: List<MatchEntry?>?, play: (Int) -> Unit) {
        val pages = session.overPages(entries)
        if (pages.isEmpty()) return
        val last = pages.lastIndex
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
        container.addView(label(if (entries == null) "Tap a ball to review · ~ estimate · — unscored"
            else "V virtual · M verified match · ~ estimate · — pending", 13))
        if (entries?.any { it?.legal == null } == true)
            container.addView(label("Provisional overs · pending match calls count as legal until verified.", 13))
        fun render() {
            val indices = pages[page]
            range.text = "Over ${page+1} of ${pages.size}\nBalls ${indices.first()+1}–${indices.last()+1}"
            earlier.isEnabled = page > 0
            later.isEnabled = page < last
            for (arrow in listOf(earlier, later)) arrow.alpha = if (arrow.isEnabled) 1f else .3f
            cells.removeAllViews()
            scroller.scrollTo(0,0)
            for (index in indices) {
                val result = session.displayResult(index)
                val estimate = session.isEstimated(index)
                val virtual = (if (estimate) "~" else "") + (result ?: "—")
                val text = if (entries == null) virtual else "V $virtual\nM ${entries[index]?.actualShort ?: "—"}"
                val cell = label("${index+1}\n$text", 14, if (result == null) muted else lime, true).apply {
                    gravity = Gravity.CENTER
                    minWidth = dp(48)
                    minHeight = dp(54)
                    background = GradientDrawable().apply { setColor(ink); cornerRadius = dp(8).toFloat() }
                    contentDescription = "Ball ${index+1}, virtual ${if (estimate) "estimate" else "score"} " +
                        (result?.let { matchOutcomes[it] ?: it } ?: "pending") +
                        (if (entries == null) "" else ", match ${entries[index]?.actualLabel ?: "unverified"}")
                    isFocusable = true
                    setOnClickListener { play(index) }
                }
                cells.addView(cell, LinearLayout.LayoutParams(-2,-2,1f).apply { marginEnd = dp(3) })
            }
        }
        earlier.contentDescription = "Previous over"
        later.contentDescription = "Next over"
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
