package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** One prompt at a time. Keeping the preview attached allows the next mark to be queued. */
internal class MatchReview(private val activity: Activity, private val store: SessionStore) {
    private val waiting = linkedMapOf<File, () -> Unit>()
    private var dialog: AlertDialog? = null
    var active = false
        set(value) { field = value; if (value) advance() }

    fun offer(clip: File, automatic: Boolean = true, done: () -> Unit = {}) {
        val dir = clip.parentFile ?: return
        if (!dir.verificationMode || clip.isExcluded() ||
            (automatic && MatchLedger.records(dir)[clip.name]?.actual != null)) return
        waiting[clip] = done
        advance()
    }

    private fun advance() {
        if (!active || dialog != null || activity.isFinishing || activity.isDestroyed) return
        val clip = waiting.keys.firstOrNull() ?: return
        val dir = checkNotNull(clip.parentFile)
        val state = store.snapshot(clip)
        if (state == null || clip.isExcluded()) { waiting.remove(clip); advance(); return }
        val entry = MatchLedger.prepare(clip,state,PracticeSession("",listOf(clip)).boundaryMeters ?: DEFAULT_BOUNDARY_METERS)
        if (entry == null) {
            Toast.makeText(activity,"Could not save prediction. Retry from Sessions.",Toast.LENGTH_LONG).show()
            waiting.remove(clip)
            advance()
            return
        }
        val number = store.clips(dir).filterNot { it.isExcluded() }.indexOf(clip)+1
        val estimate = entry.suggestion
        val quick = estimate?.toIntOrNull()?.let { runs ->
            MatchDelivery(bat = runs, boundary = when (runs) {
                4 -> MatchBoundary.FOUR
                6 -> MatchBoundary.SIX
                else -> MatchBoundary.NONE
            })
        }
        val previous = entry.delivery ?: MatchDelivery(
            bat = entry.actual?.toIntOrNull() ?: 0,
            call = MatchCall.entries.firstOrNull { it.code == entry.actual } ?: MatchCall.FAIR,
            kind = RunningExtra.entries.firstOrNull { it.code == entry.actual } ?: RunningExtra.NONE
        )
        val content = matchColumn(activity)
        val scroll = ScrollView(activity).apply { addView(content) }
        fun message(text: String) = content.caption(text)
        message(buildString {
            append("Prediction · ${matchOutcomes[estimate] ?: "Unclassified"}")
            if (estimate != entry.raw) append(" · original ${matchOutcomes[entry.raw]}")
            append("\nSuggested shot · ${entry.suggestedStroke ?: "Unclassified"}")
            if (entry.suggestedStroke != entry.rawStroke) append(" · original ${entry.rawStroke ?: "unknown"}")
            entry.actualLabel?.let { append("\nRecorded · $it") }
            if (entry.actual != null && entry.delivery == null) append("\nOlder call · check all details before saving.")
        })
        val choices = LinearLayout(activity)
        content.addView(choices)
        val shot = content.picker("Actual shot", listOf("Unlabelled") + matchStrokes, matchStrokes.indexOf(entry.actualStroke)+1)
        fun stroke() = matchStrokes.getOrNull(shot.selectedItemPosition-1)
        fun finish(success: Boolean) {
            if (success) {
                Toast.makeText(activity,MatchLedger.summary(dir),Toast.LENGTH_SHORT).show()
                dialog?.dismiss()
            } else Toast.makeText(activity,"Could not save changes. Reopen the ball and try again.",Toast.LENGTH_LONG).show()
        }
        val extraActions = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        content.addView(extraActions)
        fun action(title: String, onTap: () -> Unit) = Button(activity).apply {
            text = title
            isAllCaps = false
            setOnClickListener { onTap() }
            extraActions.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = content.dp(8) })
        }
        val saveShot = action("Save shot only") { finish(MatchLedger.saveLabel(clip,entry,stroke())) }
        fun updateShotAction() {
            val changed = stroke() != entry.actualStroke
            saveShot.isEnabled = changed
            saveShot.alpha = if (changed) 1f else .5f
            saveShot.text = if (changed && stroke() == null) "Clear saved shot label" else "Save shot only"
        }
        updateShotAction()
        shot.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateShotAction()
            override fun onNothingSelected(parent: AdapterView<*>?) = updateShotAction()
        }
        if (entry.prior != null) action("Undo last match edit") { finish(MatchLedger.undo(clip,entry)) }
        val details = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        content.addView(details)
        val call = details.picker("Delivery", MatchCall.entries.map { it.label }, previous.call.ordinal)
        val bat = details.number("Bat runs", previous.bat)
        val kind = details.picker("Running extras", RunningExtra.entries.map { it.label }, previous.kind.ordinal)
        val extraLabel = details.caption("Extra runs")
        val additional = details.number(extraLabel, previous.additional)
        val boundary = details.picker("Boundary included in the runs above", MatchBoundary.entries.map { it.label }, previous.boundary.ordinal)
        val dismissal = details.picker("Dismissal", Dismissal.entries.map { it.label },previous.dismissal.ordinal)
        val out = details.picker("Batter out", BatterOut.entries.map { it.label },previous.out.ordinal)
        val penalty = details.number("Penalty runs to the batting side",previous.penalties)
        val preview = details.caption("").apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        fun value() = MatchDelivery(bat.readRuns(),MatchCall.entries[call.selectedItemPosition],
            RunningExtra.entries[kind.selectedItemPosition],additional.readRuns(),
            MatchBoundary.entries[boundary.selectedItemPosition],Dismissal.entries[dismissal.selectedItemPosition],
            BatterOut.entries[out.selectedItemPosition],penalty.readRuns())
        fun refresh() {
            val d = value()
            extraLabel.text = when {
                d.call == MatchCall.WIDE -> "Extra wides beyond the automatic +1"
                d.kind == RunningExtra.LEG_BYE -> "Leg bye runs"
                d.kind == RunningExtra.BYE -> "Bye runs"
                else -> "Extra runs (select byes or leg byes above)"
            }
            val issue = d.problem()
            preview.setTextColor(if (issue == null) 0xffc5f965.toInt() else 0xffffac9a.toInt())
            preview.text = issue ?: "${d.label}\nTeam +${d.total} · ${d.extras} extras · " +
                if (d.legal) "Legal ball" else "Does not count in the over"
        }
        val listener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = refresh()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        listOf(call,kind,boundary,dismissal,out).forEach { it.onItemSelectedListener = listener }
        val watch = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        }
        listOf(bat,additional,penalty).forEach { it.addTextChangedListener(watch) }
        if (entry.actual != null) details.addView(Button(activity).apply {
            text = "Clear score · keep saved shot"
            isAllCaps = false
            setOnClickListener { finish(MatchLedger.save(clip,entry,null,entry.actualStroke)) }
        })
        val note = message("${MatchLedger.summary(dir)}\nMatch scoring is separate from the virtual score.")
        val editor = AlertDialog.Builder(activity).setTitle("Match · Ball $number")
            .setView(scroll).setNegativeButton("Later",null).setPositiveButton("Save",null)
            .setOnDismissListener {
                dialog = null
                waiting.remove(clip)?.invoke()
                advance()
            }.create()
        fun expand() {
            choices.visibility = View.GONE
            extraActions.visibility = View.GONE
            note.visibility = View.GONE
            details.visibility = View.VISIBLE
            editor.getButton(AlertDialog.BUTTON_POSITIVE).visibility = View.VISIBLE
            refresh()
        }
        fun choice(title: String, yes: Boolean, action: () -> Unit) {
            val shape = GradientDrawable().apply {
                setColor(if (yes) 0xffc5f965.toInt() else 0xffff9b87.toInt())
                cornerRadius = content.dp(16).toFloat()
            }
            val button = Button(activity).apply {
                text = title
                isAllCaps = false
                textSize = 17f
                setTypeface(typeface,Typeface.BOLD)
                setTextColor(0xff09171b.toInt())
                minHeight = content.dp(64)
                background = RippleDrawable(ColorStateList.valueOf(0x33000000),shape,null)
                setOnClickListener { action() }
            }
            choices.addView(button,LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1f).apply {
                if (choices.childCount > 0) marginStart = content.dp(10)
            })
        }
        if (entry.actual == null && quick != null) {
            val label = if (quick.boundary == MatchBoundary.NONE) "Correct" else "Correct\n${quick.boundary.label}"
            choice(label,true) { finish(MatchLedger.save(clip,entry,quick,stroke())) }
            choice("Incorrect\nEdit details",false) { expand() }
        } else choice(if (entry.actual == null) "Log outcome" else "Edit score",true) { expand() }
        editor.setOnShowListener {
            editor.getButton(AlertDialog.BUTTON_POSITIVE).apply {
                visibility = View.GONE
                setOnClickListener {
                    val score = value()
                    val problem = score.problem()
                    if (problem != null) {
                        scroll.post { scroll.smoothScrollTo(0, details.top + preview.top - scroll.height / 2) }
                        Toast.makeText(activity,problem,Toast.LENGTH_LONG).show()
                    }
                    else finish(MatchLedger.save(clip,entry,score,stroke()))
                }
            }
        }
        dialog = editor
        editor.show()
    }

    fun close() { active = false; waiting.clear(); dialog?.dismiss(); dialog = null }
}

private fun View.dp(value: Int) = (resources.displayMetrics.density * value).toInt()
private fun matchColumn(activity: Activity) = LinearLayout(activity).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(20),dp(10),dp(20),dp(12))
}
private fun LinearLayout.caption(value: String) = TextView(context).apply {
    text = value
    textSize = 15f
    setPadding(0,dp(8),0,dp(5))
    this@caption.addView(this)
}
private fun LinearLayout.picker(title: String, choices: List<String>, selected: Int): Spinner {
    val label = caption(title)
    return Spinner(context).apply {
        id = View.generateViewId()
        label.labelFor = id
        minimumHeight = dp(48)
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, choices)
        setSelection(selected)
        this@picker.addView(this,LinearLayout.LayoutParams(-1,-2))
    }
}
private fun LinearLayout.number(title: String, current: Int?) = number(caption(title), current)

private fun LinearLayout.number(label: TextView, current: Int?): EditText {
    return EditText(context).apply {
        id = View.generateViewId()
        label.labelFor = id
        inputType = InputType.TYPE_CLASS_NUMBER
        setSingleLine()
        minimumHeight = dp(48)
        setSelectAllOnFocus(true)
        current?.let { setText(it.toString()) }
        this@number.addView(this,LinearLayout.LayoutParams(-1,-2))
    }
}
private fun EditText.readRuns() = text.toString().toIntOrNull() ?: -1

/** The independent score is stored separately and never alters delivery feedback. */
internal fun matchScorebookView(activity: Activity, session: PracticeSession, entries: List<MatchEntry?>): View {
    val dir = requireNotNull(session.directory)
    val book = MatchScorebook(entries)
    val layout = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    layout.caption(book.summary).apply {
        setTypeface(typeface,Typeface.BOLD)
        setTextColor(0xffc5f965.toInt())
    }
    layout.caption(book.breakdown)
    val check = layout.caption("").apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    val button = Button(activity).apply { isAllCaps = false }
    layout.addView(button)
    var reference = MatchLedger.reference(dir)
    fun refresh() {
        button.text = if (reference == null) "Compare with an independent scorebook" else "Edit independent score"
        check.text = reference?.let {
            "Scorebook · ${it.runs}/${it.wickets} · ${it.extras} extras · ${it.legal} legal balls\n" +
                if (session.missedCount > 0) "Resolve the missed-ball tally before comparing totals."
                else book.reconcile(it)
        }
        check.visibility = if (reference == null) View.GONE else View.VISIBLE
    }
    refresh()
    button.setOnClickListener {
        val form = matchColumn(activity)
        form.caption("Enter the scorer’s totals for exactly these deliveries. These figures stay separate from your match edits.")
        val runs = form.number("Team runs including extras",reference?.runs)
        val wickets = form.number("Wickets lost",reference?.wickets)
        val extras = form.number("Extra runs",reference?.extras)
        val balls = form.number("Legal balls (e.g. 13 for 2.1 overs)",reference?.legal)
        val builder = AlertDialog.Builder(activity).setTitle("Independent scorebook")
            .setView(ScrollView(activity).apply { addView(form) })
            .setPositiveButton("Compare", null).setNegativeButton("Cancel",null)
        if (reference != null) builder.setNeutralButton("Clear",null)
        val dialog = builder.create()
        fun update(value: IndependentScore?) {
            if (value != null && !value.valid()) {
                Toast.makeText(activity,"Enter all four totals. Extras cannot exceed team runs.",Toast.LENGTH_LONG).show()
            } else if (MatchLedger.setReference(dir,value)) {
                reference = value
                refresh()
                dialog.dismiss()
            } else Toast.makeText(activity,"Could not save the scorebook.",Toast.LENGTH_LONG).show()
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                update(IndependentScore(runs.readRuns(),wickets.readRuns(),extras.readRuns(),balls.readRuns()))
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { update(null) }
        }
        dialog.show()
    }
    return layout
}
