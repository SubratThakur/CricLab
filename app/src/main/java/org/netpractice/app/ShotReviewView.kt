package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

internal class ShotReviewView(
    private val activity: Activity, private val store: SessionStore,
    private val session: PracticeSession, private val index: Int, private val pause: () -> Unit
) : LinearLayout(activity) {
    var onChanged: () -> Unit = { refresh() }
    private data class Undo(val before: ShotEdits, val after: ShotEdits, val baseline: ScoredShot?)
    private var undo: Undo? = null
    private fun baseline() = session.scoring.shots[session.clips[index].name]
    private val lime = Color.rgb(197, 250, 103)
    private val muted = Color.rgb(187, 206, 205)
    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = (density * v + .5f).toInt()
    private fun label(value: String, accent: Boolean = false) = TextView(activity).apply {
        text = value
        setTextColor(if (accent) lime else muted)
        textSize = if (accent) 15f else 13f
        if (accent) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL
    }

    fun refresh() {
        removeAllViews()
        visibility = if (session.analysis(index) == null) GONE else VISIBLE
        if (visibility == GONE) return
        val review = session.reviews(CalibrationSummary(store), listOf(index)).single()
        orientation = VERTICAL
        val title = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val name = if (review.edits.name != null) review.name else review.suggested?.let { "Possible $it" } ?: "Unclassified"
        title.addView(label("$name  ·  ${review.flight ?: "Flight —"}",true), LayoutParams(0,-2,1f))
        title.addView(label("Edit shot  ›", true).apply {
            minHeight = dp(48)
            setPadding(dp(8),0,dp(4),0)
            isFocusable = true
            setOnClickListener { pause(); edit(review) }
        })
        addView(title)
        val captions = LinearLayout(activity)
        timingOptions.forEach { timing ->
            captions.addView(label(timing, review.timing == timing).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LayoutParams(0,-2,1f))
        }
        captions.contentDescription = "Timing, ${review.timing ?: "unavailable"}"
        addView(captions)
        fun track(point: Int?, power: Int?) = object : View(activity) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
            override fun onDraw(canvas: Canvas) {
                val y = height / 2f
                val left = if (point != null) width / 6f else dp(3).toFloat()
                val right = width - left
                paint.color = Color.rgb(81, 111, 113)
                paint.strokeWidth = dp(if (point != null) 3 else 6).toFloat()
                canvas.drawLine(left, y, right, y, paint)
                paint.color = lime
                if (point != null && point >= 0) canvas.drawCircle(left + point * width / 3f, y, dp(6).toFloat(), paint)
                if (power != null && power > 0) canvas.drawLine(left, y, left + (right-left)*power/100f, y, paint)
            }
        }
        addView(track(timingOptions.indexOf(review.timing), null), LayoutParams(-1,dp(16)))
        val power = review.power?.let { "$it/100" } ?: "—"
        addView(label("Power $power    ·    Bat speed ${review.metrics?.batSpeed ?: "—"}"))
        addView(track(null,review.power), LayoutParams(-1,dp(14)))
        val manual = with(review.edits) { listOfNotNull(this.name?.let { "shot" },timing?.let { "timing" },
            flight?.let { "flight" },this.power?.let { "power" }) }
        val source = buildList {
            if (manual.isNotEmpty()) add("Edited · ${manual.joinToString()}")
            if (review.savedFlight != null && review.edits.flight == null) add("Flight from virtual score")
            if (isEmpty()) add("Estimates · — unavailable")
        }
        val previous = undo?.takeIf { it.after == review.edits && it.baseline == baseline() }
        undo = previous
        val details = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        details.addView(label(source.joinToString(" · ")), LayoutParams(0,-2,1f))
        if (previous != null) details.addView(label("Undo edit", true).apply {
            minHeight = dp(48)
            setPadding(dp(8),0,dp(4),0)
            isFocusable = true
            setOnClickListener {
                pause()
                undo = null
                if (!store.saveReview(session,index,previous.before,previous.after,previous.baseline))
                    Toast.makeText(activity,"Couldn’t undo. Reopen the shot to check the latest values.",Toast.LENGTH_LONG).show()
                onChanged()
            }
        })
        addView(details)
    }

    private fun edit(review: ShotReview) {
        val original = baseline()
        val form = LinearLayout(activity).apply {
            orientation = VERTICAL
            setPadding(dp(20),dp(8),dp(20),dp(12))
        }
        fun choice(title: String, options: List<String>, estimate: String?, current: String?): Spinner {
            form.addView(label(title,true))
            val items = listOf("Auto · ${estimate ?: "unavailable"}") + options
            return Spinner(activity).apply {
                contentDescription = title
                adapter = ArrayAdapter(activity,android.R.layout.simple_spinner_item,items).apply {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                setSelection(options.indexOf(current)+1)
                minimumHeight = dp(48)
                form.addView(this)
            }
        }
        val names = session.nameOptions()
        val name = choice("Shot name",names,review.suggested,review.edits.name)
        val timing = choice("Timing",timingOptions,review.metrics?.timing,review.edits.timing)
        val flight = choice("Flight",flightOptions,review.savedFlight?.let { "$it (saved score)" }
            ?: review.metrics?.flight,review.edits.flight)
        val before = session.result(index)
        if (before != null) {
            val preview = label("", true).apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            form.addView(preview)
            fun updatePreview(position: Int) {
                val outcome = session.previewFlight(index, flightOptions.getOrNull(position - 1)) ?: return
                val change = if (before == outcome.result) before else "$before → ${outcome.result}"
                preview.text = "Virtual · $change · ${outcome.reason}"
            }
            updatePreview(flight.selectedItemPosition)
            flight.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) =
                    updatePreview(position)
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        form.addView(label("Power · 0 to 100",true))
        val power = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "Auto · ${review.metrics?.power ?: "unavailable"}"
            contentDescription = "Power, 0 to 100. Leave blank for automatic."
            setText(review.edits.power?.toString().orEmpty())
            minHeight = dp(48)
        }
        form.addView(power)
        val impact = if (session.call(index) == BallCall.WIDE) "This delivery is marked wide. Change the call to restore the shot."
            else if (session.shot(index) == null) "Use Score ball to add a virtual result."
            else "Flight recalculates the virtual result on the saved field. Distance and marked wickets stay fixed."
        val reset = if (session.clips[index].parentFile?.verificationMode == true)
            "Reset also clears the verified shot name. The actual result stays saved."
            else "Reset removes the shot label and other edits."
        form.addView(label("$impact Name, timing and power do not change runs. Choose Auto or clear power to restore a value. $reset\n\n${review.metrics?.note.orEmpty()}"))
        val dialog = AlertDialog.Builder(activity).setTitle("Edit shot · Ball ${index+1}")
            .setView(ScrollView(activity).apply { addView(form) })
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null)
            .apply { if (review.edits != ShotEdits()) setNeutralButton("Reset", null) }
            .show()
        fun save(edits: ShotEdits) {
            if (!store.saveReview(session,index,edits,review.edits,original)) {
                Toast.makeText(activity,"Couldn’t save changes. Reopen the shot and try again.",Toast.LENGTH_LONG).show()
            } else if (edits != review.edits) {
                undo = Undo(review.edits, edits, original)
            }
            dialog.dismiss()
            onChanged()
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { save(ShotEdits()) }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = power.text.toString().trim()
            val amount = value.toIntOrNull()
            if (value.isNotEmpty() && (amount == null || amount !in 0..100)) {
                power.error = "Enter a number from 0 to 100"
                return@setOnClickListener
            }
            val edits = ShotEdits(names.getOrNull(name.selectedItemPosition-1),
                timingOptions.getOrNull(timing.selectedItemPosition-1), amount,
                flightOptions.getOrNull(flight.selectedItemPosition-1))
            save(edits)
        }
    }
}
