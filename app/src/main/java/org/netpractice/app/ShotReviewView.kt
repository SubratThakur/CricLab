package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.NumberFormat

private const val EFFORT_SCALE_LIMIT = 10

internal class ShotReviewView(
    private val activity: Activity, private val store: SessionStore,
    private val session: PracticeSession, private val index: Int, private val pause: () -> Unit
) : LinearLayout(activity) {
    var onChanged: () -> Unit = { refresh() }
    var onScore: (() -> Unit)? = null
    var onDelivery: (() -> Unit)? = null
    var onVerify: (() -> Unit)? = null
    private data class Undo(val before: ShotEdits, val after: ShotEdits, val baseline: ScoredShot?)
    private var undo: Undo? = null
    private fun baseline() = session.scoring.shots[session.clips[index].name]
    private val lime = Color.rgb(197, 250, 103)
    private val muted = Color.rgb(187, 206, 205)
    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = (density * v + .5f).toInt()
    private fun SwingEffort.speedText() = NumberFormat.getNumberInstance().apply {
        maximumFractionDigits = 1
    }.format(peakTorsoLengthsPerSecond)

    private fun label(value: String, accent: Boolean = false) = TextView(activity).apply {
        text = value
        setTextColor(if (accent) lime else muted)
        textSize = if (accent) 15f else 13f
        if (accent) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun action(title: String, run: () -> Unit) = Button(activity).apply {
        text = title
        isAllCaps = false
        setTextColor(lime)
        textSize = 14f
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(48)
        setOnClickListener { pause(); run() }
    }

    private fun gap() = LayoutParams(-1, -2).apply { topMargin = dp(8) }

    fun refresh() {
        removeAllViews()
        visibility = VISIBLE
        val review = session.reviews(CalibrationSummary(store), listOf(index)).single()
        orientation = VERTICAL
        val title = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val name = if (review.edits.name != null) review.name else review.suggested?.let { "Possible $it" } ?: "Unclassified"
        title.addView(label(name, true), LayoutParams(0,-2,1f))
        title.addView(action("Edit shot") { edit(review) }.apply {
            contentDescription = "Edit shot, timing, runs, flight and power rating"
        }, LayoutParams(-2, -2).apply { marginStart = dp(8) })
        addView(title, gap())
        review.connection?.let { addView(label("Connection · $it")) }
        val result = session.result(index)
        val runs = when {
            session.call(index) == BallCall.WIDE -> "Wide · 1 extra"
            result != null -> "Runs · $result${if (session.isEstimated(index)) " (estimate)" else ""}"
            else -> "Runs · Unscored"
        }
        if (review.edits.timing == null) review.markerOffsetMs?.let { offset ->
            val relation = when {
                offset < 0 -> "≈ ${-offset} ms before"
                offset > 0 -> "≈ $offset ms after"
                else -> "near"
            }
            addView(label("Swing peak · $relation the capture marker (${review.swingSource})"))
        }
        val timingText = review.timing?.let { "$it (${review.timingSource})" } ?: "Unavailable"
        val canMarkContact = session.clips[index].isFile &&
            session.analysis(index)?.let { it.contactMs == null && (it.poses.isNotEmpty() || it.bat.isNotEmpty()) } == true &&
            session.call(index) != BallCall.WIDE
        val markerOnly = review.edits.timing == null && review.markerOffsetMs != null
        if (!markerOnly && (review.timing != null || !canMarkContact)) addView(label("Timing · $timingText", true))
        val score = onScore?.takeIf { session.call(index) != BallCall.WIDE }
        val shot = session.shot(index)
        val sector = shot?.takeIf { it.distance > 0 && score != null }?.let {
            val region = cricketRegion(wheelAngle(it.angle, session.hand))
            val estimate = if (session.isProjected(index)) " estimated" else ""
            "$region · ${kotlin.math.round(it.distance).toInt()} m$estimate"
        }
        addView(label(listOfNotNull(runs, sector).joinToString("   ·   "), true), gap())
        if (canMarkContact || score != null) {
            val row = LinearLayout(activity)
            if (canMarkContact) row.addView(action("Mark contact") { editContact(review) }.apply {
                contentDescription = "Mark bat contact to check this timing estimate."
            }, LayoutParams(0, -2, 1f))
            if (score != null) row.addView(action(if (sector == null) "Plot shot" else "Edit direction", score),
                LayoutParams(0, -2, 1f).apply { if (canMarkContact) marginStart = dp(8) })
            addView(row, gap())
        }
        review.estimateNote?.let { addView(label(it), gap()) }
        val captions = LinearLayout(activity)
        timingOptions.forEach { timing ->
            val caption = if (!markerOnly) timing else when (timing) {
                "Early" -> "Before"
                "Late" -> "After"
                else -> "Near marker"
            }
            captions.addView(label(caption, review.timing == timing).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LayoutParams(0,-2,1f))
        }
        captions.contentDescription = if (markerOnly) "Swing peak relative to the capture marker"
            else "Timing ${review.timingSource}, ${review.timing ?: "unavailable"}"
        if (review.timing != null) addView(captions, gap())
        fun track(point: Int? = null, fill: Float? = null, powerScale: Boolean = false) = object : View(activity) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
            init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
            private var gradient: Shader? = null
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                if (powerScale && w > 0) gradient = LinearGradient(0f, 0f, w.toFloat(), 0f,
                    powerScaleColors(), null, Shader.TileMode.CLAMP)
            }
            override fun onDraw(canvas: Canvas) {
                val y = height / 2f
                val left = if (point != null) width / 6f else dp(3).toFloat()
                val right = width - left
                paint.color = Color.rgb(81, 111, 113)
                paint.strokeWidth = dp(if (point != null) 3 else 6).toFloat()
                canvas.drawLine(left, y, right, y, paint)
                paint.color = lime
                if (point != null && point >= 0) canvas.drawCircle(left + point * width / 3f, y, dp(6).toFloat(), paint)
                if (fill != null && fill > 0) {
                    paint.shader = gradient
                    canvas.drawLine(left, y, left + (right - left) * fill, y, paint)
                    paint.shader = null
                }
            }
        }
        if (review.timing != null) addView(track(point = timingOptions.indexOf(review.timing)), LayoutParams(-1,dp(16)))
        val power = review.power
        if (power != null) {
            val swingBased = review.edits.power == null && review.metrics?.power == null
            val caption = if (swingBased) "Swing power · $power/100 (${review.swingSource} estimate)"
                else "Power · $power/100 (${review.powerSource})"
            addView(label(caption, true), gap())
            addView(track(fill = power / 100f, powerScale = true), LayoutParams(-1,dp(14)))
            if (swingBased) review.swingEffort?.let { effort ->
                val speed = if (review.swingSource == SwingSource.ARM_PATH.label) "Mean motion" else "Peak motion"
                addView(label("${effort.band.label} swing · $speed ≈ ${effort.speedText()} torso lengths/sec"))
            }
        } else review.swingEffort?.let { effort ->
            val comparable = session.clips.indices.mapNotNull { i ->
                if (session.call(i) == BallCall.WIDE || session.scoring.edits[session.clips[i].name]?.name == "No shot")
                    null else session.swingObservation(i)?.takeIf { it.source.label == review.swingSource }
                        ?.effort?.peakTorsoLengthsPerSecond
            }
            val peak = comparable.maxOrNull()?.takeIf { comparable.size >= 3 && it > 0 }
            val fraction = (effort.peakTorsoLengthsPerSecond / (peak ?: EFFORT_SCALE_LIMIT.toDouble())).coerceIn(0.0, 1.0)
            addView(label("Swing effort · ${effort.band.label} (${review.swingSource} estimate)", true))
            addView(track(fill = fraction.toFloat()), LayoutParams(-1,dp(14)))
            val comparison = if (peak != null)
                "${kotlin.math.round(100 * fraction).toInt()}% of this session’s fastest comparable motion"
            else "Motion scale · 0–$EFFORT_SCALE_LIMIT+ torso lengths/sec"
            addView(label(comparison))
            addView(label("Peak motion · ≈ ${effort.speedText()} torso lengths/sec"))
        }
        review.flight?.let { addView(label("Flight · $it (${review.flightSource})"), gap()) }
        review.metrics?.batSpeed?.let { addView(label("Bat speed estimate · $it")) }
        if (session.call(index) != BallCall.WIDE && (review.flight == null || power == null)) {
            val missing = listOfNotNull("power".takeIf { power == null }, "flight".takeIf { review.flight == null })
            addView(action("Rate ${missing.joinToString(" and ")}") { edit(review) }, gap())
            if (power == null) addView(label("Power needs a clearer swing or a scaled ball track."))
        }
        val manual = with(review.edits) { listOfNotNull(this.name?.let { "shot" },timing?.let { "timing" },
            flight?.let { "flight" },this.power?.let { "power" },this.runs?.let { "runs" },contactMs?.let { "contact" }) }
        val source = buildList {
            if (manual.isNotEmpty()) add("Edited · ${manual.joinToString()}")
            if (isEmpty()) add("Use Edit shot to correct any estimate.")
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
        addView(details, gap())
        addView(action("More review options") { showActions(review) }, gap())
    }

    private fun showActions(review: ShotReview) {
        val actions = linkedMapOf<String, () -> Unit>("Shot details and ratings" to { edit(review) })
        val clip = session.clips[index]
        if (clip.isFile) {
            val contact = review.edits.contactMs?.let { " · reviewed at $it ms" }.orEmpty()
            actions["Contact frame$contact"] = { editContact(review) }
        }
        onDelivery?.let { actions["Delivery call"] = it }
        if (session.call(index) != BallCall.WIDE) onScore?.let { actions["Wagon wheel and score"] = it }
        onVerify?.let { actions["Actual match delivery"] = it }
        AlertDialog.Builder(activity).setTitle("Review ball · ${index + 1}")
            .setItems(actions.keys.toTypedArray()) { _, choice -> actions.values.elementAt(choice)() }
            .setNegativeButton("Close", null).show()
    }

    fun openContact(initialMs: Long? = null) {
        if (!session.clips[index].isFile || session.analysis(index) == null) return
        val review = session.reviews(CalibrationSummary(store), listOf(index)).single()
        editContact(review, initialMs)
    }

    private fun editContact(review: ShotReview, initialMs: Long? = null) {
        val clip = session.clips[index]
        val original = baseline()
        val analysis = session.analysis(index)
        // Open near the best visual cue. A swing peak is only a seek target,
        // never written as contact without the batter confirming the frame.
        val visualCue = session.evidence(index)?.possibleContactMs ?: analysis?.technique?.eventMs?.let {
            (it + (review.markerOffsetMs ?: 0)).coerceAtLeast(0L)
        }
        showContactFramePicker(activity, clip, "Mark bat contact",
            initialMs ?: analysis?.contactMs ?: analysis?.deflectionMs ?: visualCue,
            { contact ->
                val edits = review.edits.copy(contactMs = contact)
                val saved = store.saveReview(session, index, edits, review.edits, original)
                if (saved && edits != review.edits) {
                    undo = Undo(review.edits, edits, original)
                    onChanged()
                }
                saved
            }, allowClear = review.edits.contactMs != null)
    }

    private fun edit(review: ShotReview) {
        val original = baseline()
        val form = LinearLayout(activity).apply {
            orientation = VERTICAL
            setPadding(dp(20),dp(8),dp(20),dp(12))
        }
        var draft = review.edits
        val nameEnabled = session.clips[index].parentFile?.verificationMode != true || session.analysis(index) != null
        val allowRuns = session.clips[index].parentFile?.verificationMode != true &&
            session.call(index) != BallCall.WIDE && session.result(index) != "W"
        val preview = label("", true).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        var runsChoice: (() -> Unit)? = null
        fun updatePreview() {
            if (!allowRuns) return
            runsChoice?.invoke()
            val result = draft.runs?.toString() ?: session.previewRuns(index, draft)?.result
            val text = if (result == null) "Runs · Unscored" else "Runs after saving · $result"
            if (preview.text != text) preview.text = text
        }

        // Use the same two columns for every selector, including multi-line
        // values. Only an explicit choice replaces an automatic estimate.
        fun choice(title: String, options: List<String>, estimate: () -> String?, current: () -> String?,
                   enabled: Boolean = true, select: (String?) -> Unit): () -> Unit {
            val value = label("", true).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(54)
                background = RippleDrawable(ColorStateList.valueOf(0x337de0c2),
                    GradientDrawable().apply {
                        setColor(Color.rgb(33,67,69))
                        cornerRadius = dp(14).toFloat()
                    }, null)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                isEnabled = enabled
                isFocusable = enabled
                alpha = if (enabled) 1f else .6f
                addView(label(title), LayoutParams(0,-2,1f))
                addView(value, LayoutParams(0,-2,1.8f))
                addView(label("  ›", true))
                for (i in 0 until childCount) getChildAt(i).importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            fun auto() = "Auto · ${estimate() ?: "Unavailable"}"
            fun render() {
                value.text = current() ?: auto()
                row.contentDescription = "$title, ${value.text}. Choose $title"
            }
            render()
            if (enabled) row.setOnClickListener {
                val items = listOf(auto()) + options
                AlertDialog.Builder(activity).setTitle(title)
                    .setSingleChoiceItems(items.toTypedArray(), options.indexOf(current())+1) { picker, position ->
                        select(options.getOrNull(position-1))
                        render()
                        updatePreview()
                        picker.dismiss()
                    }.setNegativeButton("Cancel", null).show()
            }
            form.addView(row, gap())
            return ::render
        }
        choice("Shot", session.nameOptions(), { review.suggested }, { draft.name }, nameEnabled) {
            draft = draft.copy(name = it)
        }
        if (!nameEnabled) form.addView(label("Shot name is available after match analysis."))
        choice("Timing", timingOptions,
            { if (review.markerOffsetMs != null) "Marker only" else review.timingEstimate }, { draft.timing }) {
            draft = draft.copy(timing = it)
        }
        choice("Flight", flightOptions, { review.flightEstimate }, { draft.flight }) {
            draft = draft.copy(flight = it)
        }
        if (allowRuns) runsChoice = choice("Runs", runOptions.map { it.toString() },
            { session.previewRuns(index, draft.copy(runs = null))?.result }, { draft.runs?.toString() }) {
            draft = draft.copy(runs = it?.toInt())
        }
        form.addView(PowerRatingView(activity, review.powerEstimate, draft.power) {
            draft = draft.copy(power = it)
            updatePreview()
        }, gap())
        if (allowRuns) {
            form.addView(preview)
            updatePreview()
        }
        val impact = when {
            session.call(index) == BallCall.WIDE -> "Change the wide call to restore this shot."
            session.clips[index].parentFile?.verificationMode == true -> "Your verified match result stays saved."
            session.isProjected(index) -> "Timing, flight and power adjust the projected shot. Pick runs to override the score."
            session.shot(index) == null -> "Plot the shot on the wagon wheel to add a direction."
            else -> "Flight updates the field result. The saved distance and wicket stay fixed."
        }
        form.addView(label(impact), gap())
        val dialog = AlertDialog.Builder(activity).setTitle("Edit shot · Ball ${index+1}")
            .setView(ScrollView(activity).apply { addView(form) })
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null)
            .apply { if (review.edits.copy(contactMs = null) != ShotEdits()) setNeutralButton("Reset", null) }
            .show()
        fun save(edits: ShotEdits) {
            if (!store.saveReview(session,index,edits,review.edits,original)) {
                Toast.makeText(activity,"Couldn’t save changes. Reopen the shot and try again.",Toast.LENGTH_LONG).show()
                return
            }
            if (edits != review.edits) undo = Undo(review.edits, edits, original)
            dialog.dismiss()
            onChanged()
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            save(ShotEdits(name = if (nameEnabled) null else review.edits.name, contactMs = review.edits.contactMs))
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            save(draft)
        }
    }
}
