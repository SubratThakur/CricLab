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
import java.util.Locale

internal fun cameraSetup(activity: Activity, store: SessionStore, first: Boolean, active: Boolean, selected: Int,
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
        else if (choices.size == 1) "This phone offers one capture rate for the rear camera."
        else "Use 30 fps in low light. Faster rates show more detail in bright light and use more storage and battery.")
    val group = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
    val initial = selected.takeIf { it in choices } ?: choices.first()
    for (fps in choices) {
        val option = RadioButton(activity).apply {
            id = View.generateViewId()
            minHeight = (52 * resources.displayMetrics.density).toInt()
            text = if (rates.isEmpty()) "Standard · up to 30 fps" else
                runCatching { CameraChoices.describe(activity,fps) }.getOrDefault("$fps fps")
        }
        group.addView(option, RadioGroup.LayoutParams(-1,-2).apply {
            if (group.childCount > 0) topMargin = (8 * activity.resources.displayMetrics.density).toInt()
        })
        if (fps == initial) group.check(option.id)
    }
    panel.addView(group)
    val monitor = CheckBox(activity).apply {
        text = "Refit the view when the camera moves"
        minHeight = (48 * resources.displayMetrics.density).toInt()
        isChecked = motion
    }
    panel.addView(monitor)
    note("Zoom is set from the live preview. Small shakes and follow-through movements are ignored. Turn this off to keep the initial framing.")
    note(if (active) "Pause and resume to apply a new frame rate."
        else "The camera may use a lower frame rate if needed. You can change this in Settings.")
    val tools = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
    fun option(name: String, action: () -> Unit) {
        tools.addView(android.widget.Button(activity).apply {
            text = name
            isAllCaps = false
            minHeight = (52 * resources.displayMetrics.density).toInt()
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }
    option("Camera guide") { cameraGuide(activity) }
    if (!first) option("Storage") { openStorage(activity, store) }
    panel.addView(tools)
    val dialog = AlertDialog.Builder(activity).setTitle(if (first) "Set up your camera" else "Settings")
        .setView(ScrollView(activity).apply { addView(panel) })
        .setPositiveButton(if (first) "Continue" else "Save") { _, _ ->
            val index = group.indexOfChild(group.findViewById(group.checkedRadioButtonId))
            save(choices.getOrElse(index) { initial }, monitor.isChecked)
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
    section("2   Frame the batter", "Include shoes, head and the full bat swing. Keep other players clear of the frame. For handheld filming, use 30 fps and hold the phone steady through the follow-through. Higher rates may have less stabilization.")
    section("3   Check the framing", "Hold the phone steady. Zoom adjusts to the batter or stumps. After moving the phone, wait for Ready. Tap Options → Refit camera view to check again. Wicket is optional and sets the scale for ball tracking.")
    section("4   Check the first ball", "Choose the correct ball colour. In Automatic, wait for Stance ready before the delivery. Check the clip count after the follow-through. Tap Mark ball at contact as backup.")
    section("5   Finish to analyse", "Clips save as you play. Finish starts local analysis and review. You can begin another session while results are pending.")
    AlertDialog.Builder(activity).setTitle("Camera guide")
        .setView(ScrollView(activity).apply { addView(panel) })
        .setPositiveButton("Got it",null).show()
}

private fun openStorage(activity: Activity, store: SessionStore) {
    val sessions = store.sessions()
    val files = sessions.flatMap { it.clips + it.excluded }
    val fullBytes = sessions.sumOf { item -> item.directory?.sessionVideos()?.sumOf { it.length() } ?: 0L }
    val space = storageEstimate(files,store.root.usableSpace)
    fun size(bytes: Long) = String.format(Locale.getDefault(),"%.1f MiB",bytes / 1048576.0)
    AlertDialog.Builder(activity).setTitle("On this phone")
        .setMessage("${size(space.available)} free · about ${space.estimatedClips} more clips\n" +
            (if (space.sampled) "Based on your median clip size." else "Estimated at 6 MiB per clip.") +
            " Actual sizes vary.\n\nFavourites  ·  ${size(space.protectedBytes)}\nOther clips  ·  ${size(space.reclaimable)}\nFull recordings  ·  ${size(fullBytes)}\n\nUse Manage to remove full recordings and logs separately from ball clips. Removing clips keeps scores and protects favourites.")
        .setPositiveButton("Close",null).show()
}
