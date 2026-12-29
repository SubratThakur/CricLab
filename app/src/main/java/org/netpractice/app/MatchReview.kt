package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.widget.Button
import android.widget.Toast
import android.widget.LinearLayout
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import java.io.File

/** One prompt at a time. Keeping the preview attached allows the next mark to be queued. */
internal class MatchReview(private val activity: Activity, private val store: SessionStore) {
    private val waiting = linkedMapOf<File, () -> Unit>()
    private var dialog: AlertDialog? = null
    var active = false
        set(value) { field = value; if (value) advance() }

    fun offer(clip: File, automatic: Boolean = true, done: () -> Unit = {}) {
        val dir = clip.parentFile ?: return
        if (!dir.verificationMode || (automatic && MatchLedger.records(dir)[clip.name]?.actual != null)) return
        waiting[clip] = done
        advance()
    }

    private fun advance() {
        if (!active || dialog != null || activity.isFinishing || activity.isDestroyed) return
        val clip = waiting.keys.firstOrNull() ?: return
        val dir = checkNotNull(clip.parentFile)
        val state = store.snapshot(clip)
        if (state == null) { waiting.remove(clip); advance(); return }
        val entry = MatchLedger.prepare(clip,state,PracticeSession("",listOf(clip)).boundaryMeters ?: 70)
        if (entry == null) {
            Toast.makeText(activity,"Could not save prediction. Retry from Sessions.",Toast.LENGTH_LONG).show()
            waiting.remove(clip)
            advance()
            return
        }
        val number = store.clips(dir).indexOf(clip)+1
        val estimate = entry.suggestion
        val options = matchOutcomes.filterKeys { it != estimate }.entries.toList()
        var chooseOutcome = false
        var chooseShot = false
        fun save(actual: String) {
            if (MatchLedger.confirm(clip,actual)) {
                chooseShot = entry.actualStroke == null
                Toast.makeText(activity,MatchLedger.summary(dir),Toast.LENGTH_SHORT).show()
            } else Toast.makeText(activity,"Could not save. Retry from Sessions.",Toast.LENGTH_LONG).show()
        }
        fun finish() {
            dialog = null
            waiting.remove(clip)?.invoke()
            advance()
        }
        fun afterOutcome() {
            if (!chooseShot || !active || activity.isFinishing || activity.isDestroyed) {
                finish()
                return
            }
            val labels = matchStrokes.toTypedArray()
            fun record(shot: String?) {
                if (!MatchLedger.confirmStroke(clip,shot))
                    Toast.makeText(activity,"Could not save shot. Retry from Sessions.",Toast.LENGTH_LONG).show()
            }
            val picker = AlertDialog.Builder(activity)
                .setTitle("Actual shot · Ball $number")
                .setSingleChoiceItems(labels,matchStrokes.indexOf(entry.actualStroke)) { selected, index ->
                    record(matchStrokes[index])
                    selected.dismiss()
                }
                .setNegativeButton("Later",null)
                .setOnDismissListener { finish() }
            if (entry.actualStroke != null) picker.setNeutralButton("Clear shot") { _, _ -> record(null) }
            dialog = picker.show()
        }
        fun choose() {
            val labels = options.map { it.value }.toTypedArray()
            dialog = AlertDialog.Builder(activity).setTitle("Actual outcome · Ball $number")
                .setItems(labels) { _, index -> save(options[index].key) }
                .setNegativeButton("Later",null)
                .setOnDismissListener { afterOutcome() }.show()
        }
        val message = buildString {
            if (estimate == null) append("No reliable prediction. Log the actual outcome.")
            else {
                append("Suggested outcome · ${matchOutcomes[estimate]}")
                if (estimate != entry.raw) append("\nAdjusted on this device from ${matchOutcomes[entry.raw]}.")
            }
            entry.actual?.let { append("\nRecorded · ${matchOutcomes[it]}") }
            append("\n\nSuggested shot · ${entry.suggestedStroke ?: "Unclassified"}")
            if (entry.suggestedStroke != entry.rawStroke) {
                if (entry.rawStroke == null) append("\nBased on similar swings you labelled on this phone.")
                else append("\nAdjusted on this device from ${entry.rawStroke}.")
            }
            entry.actualStroke?.let { append("\nRecorded shot · $it") }
            append("\n\n${MatchLedger.summary(dir)}\nFeedback stays on this phone. Your virtual score is separate.")
        }
        fun dp(value: Int) = (activity.resources.displayMetrics.density * value).toInt()
        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), 0)
        }
        val choices = LinearLayout(activity)
        fun choice(title: String, yes: Boolean, action: () -> Unit) {
            val shape = GradientDrawable().apply {
                setColor(if (yes) 0xffc5f965.toInt() else 0xffff9b87.toInt())
                setStroke(dp(2), if (yes) 0xffe1ffaf.toInt() else 0xffffcbbe.toInt())
                cornerRadius = dp(16).toFloat()
            }
            val button = Button(activity).apply {
                text = title
                isAllCaps = false
                textSize = 18f
                setTypeface(typeface,android.graphics.Typeface.BOLD)
                setTextColor(0xff09171b.toInt())
                minHeight = dp(64)
                background = RippleDrawable(ColorStateList.valueOf(0x33000000),shape,null)
                setOnClickListener {
                    if (dialog?.isShowing == true) { action(); dialog?.dismiss() }
                }
            }
            choices.addView(button,LinearLayout.LayoutParams(0,-2,1f).apply {
                if (choices.childCount > 0) marginStart = dp(10)
            })
        }
        if (estimate != null) {
            choice("Correct",true) { save(estimate) }
            choice("Incorrect",false) { chooseOutcome = true }
        } else choice("Log outcome",true) { chooseOutcome = true }
        actions.addView(choices)
        actions.addView(Button(activity).apply {
            text = if (entry.actualStroke == null) "Label shot only" else "Edit shot only"
            setOnClickListener { chooseShot = true; dialog?.dismiss() }
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(10) })
        val builder = AlertDialog.Builder(activity).setTitle("Match · Ball $number")
            .setMessage(message).setNeutralButton("Later", null).setView(actions)
        dialog = builder.setOnDismissListener {
            if (chooseOutcome && active && !activity.isFinishing && !activity.isDestroyed) choose()
            else afterOutcome()
        }.show()
    }

    fun close() { active = false; waiting.clear(); dialog?.dismiss(); dialog = null }
}
