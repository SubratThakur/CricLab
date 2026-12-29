package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

internal fun cameraSetup(activity: Activity, first: Boolean, active: Boolean, selected: Int,
                         motion: Boolean, save: (Int, Boolean) -> Unit) {
    val rates = runCatching { CameraChoices.supportedFps(activity) }.getOrDefault(emptyList()).distinct().sortedDescending()
    val choices = rates.ifEmpty { listOf(30) }
    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val margin = (22 * resources.displayMetrics.density).toInt()
        setPadding(margin,margin/2,margin,0)
    }
    fun note(value: String) = panel.addView(TextView(activity).apply {
        text = value
        textSize = 14f
        setTextColor(Color.rgb(187, 206, 205))
        val density = resources.displayMetrics.density
        setPadding(0, (10 * density).toInt(), 0, (14 * density).toInt())
    })
    note(if (rates.isEmpty()) "Camera capabilities unavailable. Try standard capture or check Settings after granting camera access."
        else "Best for fast shots comes first. Higher rates use more storage, light and battery.")
    val group = RadioGroup(activity)
    val initial = selected.takeIf { it in choices } ?: choices.first()
    for (fps in choices) {
        val option = RadioButton(activity).apply {
            id = View.generateViewId()
            minHeight = (52 * resources.displayMetrics.density).toInt()
            text = if (rates.isEmpty()) "Standard · up to 30 fps" else
                runCatching { CameraChoices.describe(activity,fps) }.getOrDefault("$fps fps")
        }
        group.addView(option, RadioGroup.LayoutParams(-1,-2))
        if (fps == initial) group.check(option.id)
    }
    panel.addView(group)
    val monitor = CheckBox(activity).apply {
        text = "Warn if the camera moves"
        minHeight = (48 * resources.displayMetrics.density).toInt()
        isChecked = motion
    }
    panel.addView(monitor)
    note("Only supported capture modes are offered. Actual speed may fall back. " +
        if (active) "Pause and resume to apply a new frame rate." else "Change this anytime in Settings.")
    panel.addView(android.widget.Button(activity).apply {
        text = "Camera guide"
        setOnClickListener { cameraGuide(activity) }
    })
    val dialog = AlertDialog.Builder(activity).setTitle(if (first) "Set up your camera" else "Camera settings")
        .setView(ScrollView(activity).apply { addView(panel) })
        .setPositiveButton(if (first) "Continue" else "Save") { _, _ ->
            save(choices[group.indexOfChild(group.findViewById(group.checkedRadioButtonId))],monitor.isChecked)
        }
    if (!first) dialog.setNegativeButton("Cancel",null)
    dialog.setCancelable(!first).show()
}

internal fun cameraGuide(activity: Activity) {
    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val inset = (22 * resources.displayMetrics.density).toInt()
        setPadding(inset,0,inset,inset/2)
    }
    fun section(title: String, body: String) {
        panel.addView(TextView(activity).apply {
            text = title
            textSize = 16f
            setTextColor(Color.rgb(197,250,103))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            val d = resources.displayMetrics.density
            setPadding(0,(15*d).toInt(),0,(4*d).toInt())
        })
        panel.addView(TextView(activity).apply {
            text = body
            textSize = 15f
            setTextColor(Color.rgb(230,240,237))
        })
    }
    section("1   Choose the view", "For ball tracking and virtual scoring, mount the phone level behind the bowler, facing the striker’s stumps. Keep it protected outside the playing area. For hip movement, use a side view with both feet visible.")
    section("2   Frame the batter", "Include shoes, head and the full bat swing. Keep other players clear of the frame. Use 30 fps in dim light or try 60–120 fps in bright light.")
    section("3   Set the scale", "Start the session and tap Wicket. Mark the two outer stump bases and the top of the middle stump. Use the actual striker’s wicket for speed estimates. Re-align if the camera moves.")
    section("4   Check the first ball", "Choose the correct ball colour. In Automatic, wait for Stance ready before the delivery. Check the clip count after the follow-through. Tap Mark ball at contact as backup.")
    section("5   Finish to analyse", "Clips save as you play. Finish starts local analysis and review. You can begin another session while results are pending.")
    AlertDialog.Builder(activity).setTitle("Camera guide")
        .setView(ScrollView(activity).apply { addView(panel) })
        .setPositiveButton("Got it",null).show()
}
