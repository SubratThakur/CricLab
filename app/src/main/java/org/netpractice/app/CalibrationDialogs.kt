package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.Toast
import java.io.File
import java.util.WeakHashMap

private fun Context.note(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

private val cues = listOf(
    "Play straight through a full ball.",
    "Use a square cut or a pull on a short ball.",
    "Sweep a suitable low ball towards the leg side.",
    "Keep the bat close and deaden the ball.",
    "Guide a ball on the pads behind square.",
    "Use a soft ball and practise your scoop."
)

internal fun showShotCalibration(context: Context, store: SessionStore, hand: BattingHand,
                                 changed: (String?) -> Unit) = chooseDrill(context, store, hand, changed) {}

private fun chooseDrill(context: Context, store: SessionStore, hand: BattingHand,
                        changed: (String?) -> Unit, finished: () -> Unit) {
    val examples = store.examples(hand)
    val current = store.calibrationTarget(hand)
    val options = calibrationShots.map { shot ->
        val n = examples.count { it.label == shot }
        "$shot  ·  $n usable" + if (shot == current) "  ✓" else ""
    }
    fun select(label: String?) {
        if (store.selectDrill(hand, label)) changed(label) else context.note("Could not save the drill.")
    }
    var opening = false
    val picker = AlertDialog.Builder(context).setTitle("Personal shots · ${hand.label}")
        .setItems(options.toTypedArray()) { _, i ->
            opening = true
            val shot = calibrationShots[i]
            AlertDialog.Builder(context).setTitle("Practise · $shot")
                .setMessage("${cues[i]}\n\nStart nets with your whole body and hands visible. Try a 12-ball set with at least three similar swings from the same angle. See your progress under Sessions. After Finish, label what you actually played on each ball. You can also edit shots later in Sessions.\n\nMatching swings can improve nets and match suggestions. Labels stay on this phone. Delete the session to forget them.")
                .setPositiveButton("Use this shot") { _, _ -> select(shot) }
                .setNegativeButton("Cancel", null).setOnDismissListener { finished() }.show()
        }.setNegativeButton("Close", null).setOnDismissListener { if (!opening) finished() }
    if (current != null) picker.setNeutralButton("End drill") { _, _ -> select(null) }
    picker.show()
}

internal fun labelCalibrationShot(context: Context, store: SessionStore, session: PracticeSession,
                                  index: Int, refresh: () -> Unit) {
    showLabel(context, store, session.clips[index], index + 1, false, {}, refresh)
}

private fun showLabel(context: Context, store: SessionStore, clip: File, number: Int, live: Boolean,
                      changed: (String?) -> Unit, finished: () -> Unit) {
    val dir = clip.parentFile
    val hand = dir?.battingHand
    if (dir == null || hand == null || dir.verificationMode || dir.guestSession) { finished(); return }
    val target = clip.drillTarget
    val existing = dir.shotLabels()[clip.name]
    val motion = store.snapshot(clip)?.analyses?.get(clip.name)?.technique?.strokeMotion
    var next = false
    fun changeDrill() {
        next = true
        chooseDrill(context, store, hand, changed, finished)
    }
    val builder = AlertDialog.Builder(context)
        .setTitle("Ball $number · What did you play?${target?.let { "\nTarget · $it" }.orEmpty()}")
        .setNegativeButton("Skip", null)
        .setOnDismissListener { if (!next) finished() }
    if (motion == null) builder.setTitle("Ball $number · Label only").setCustomTitle(
        android.widget.TextView(context).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad,pad,pad,pad / 2)
            textSize = 16f
            setTextColor(0xfff4f9f5.toInt())
            text = "Ball $number · What did you play?\nNo clear swing to learn from. Your label will count in stats only. Keep both wrists in view next time."
        })
    val options = listOfNotNull(target) + calibrationShots.filter { it != target }
        builder.setSingleChoiceItems(options.toTypedArray(), options.indexOf(existing)) { dialog, i ->
            val shot = options[i]
            if (store.labelShot(clip, shot)) {
                if (motion == null) {
                    context.note("$shot saved in stats. No training example added.")
                    dialog.dismiss()
                    return@setSingleChoiceItems
                }
                val updated = store.examples(hand)
                val samples = updated.filter { it.label == shot }
                val similar = learnedStrokeFromMotion(motion, updated.map { it.motion to it.label })
                val progress = if (similar == shot) "Similar swings can now suggest $shot."
                    else "Keep going until three similar swings agree."
                context.note("$shot · ${samples.size} labelled. $progress")
            } else context.note("Could not save. Retry from Sessions.")
            dialog.dismiss()
        }
    if (live) builder.setNeutralButton("Change drill") { _, _ -> changeDrill() }
    else if (existing != null) builder.setNeutralButton("Clear label") { _, _ ->
        if (!store.labelShot(clip, null)) context.note("Could not clear label.")
    }
    builder.show()
}

private val queues = WeakHashMap<Activity, LinkedHashSet<File>>()

internal fun promptCalibrationShot(activity: Activity, store: SessionStore, file: File, changed: (String?) -> Unit) {
    if (file.drillTarget == null || activity.isFinishing || activity.isDestroyed) return
    val queue = queues.getOrPut(activity) { linkedSetOf() }
    if (!queue.add(file) || queue.size > 1) return
    fun advance() {
        while (queue.isNotEmpty()) {
            val clip = queue.first()
            val dir = clip.parentFile
            val hand = dir?.battingHand
            if (activity.isFinishing || activity.isDestroyed || dir == null || hand == null ||
                store.activeSession != null || !clip.isFile ||
                clip.name in dir.shotLabels()) {
                queue.remove(clip)
                continue
            }
            showLabel(activity, store, clip, store.clips(dir).indexOf(clip) + 1, false, changed) {
                queue.remove(clip)
                advance()
            }
            return
        }
        queues.remove(activity)
    }
    advance()
}
