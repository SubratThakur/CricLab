package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.VideoView
import java.io.File

internal fun showBlindShotLabel(
    activity: Activity, clip: File?, title: String, choices: List<String>,
    onLabel: (String) -> Boolean,
) {
    val density = activity.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val form = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    val video = clip?.takeIf { it.isFile }?.let { file ->
        VideoView(activity).apply {
            contentDescription = "Delivery video"
            setVideoURI(Uri.fromFile(file))
            setOnPreparedListener { it.isLooping = true; start() }
            form.addView(this, LinearLayout.LayoutParams(-1, dp(180)))
        }
    }
    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(form)
    }
    val buttons = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    panel.addView(ScrollView(activity).apply { addView(buttons) }, LinearLayout.LayoutParams(-1, dp(230)))
    val dialog = AlertDialog.Builder(activity).setTitle(title).setView(panel)
        .setNegativeButton("Cancel", null).create()
    choices.forEach { label ->
        buttons.addView(Button(activity).apply {
            text = label
            isAllCaps = false
            minHeight = dp(48)
            setOnClickListener {
                if (onLabel(label)) dialog.dismiss()
                else android.widget.Toast.makeText(activity, "Couldn’t save the observation", android.widget.Toast.LENGTH_LONG).show()
            }
        })
    }
    dialog.setOnDismissListener { video?.stopPlayback() }
    dialog.show()
}
