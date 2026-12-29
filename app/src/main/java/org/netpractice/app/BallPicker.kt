package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

internal fun chooseBall(activity: Activity, current: BallProfile?, save: (BallProfile?) -> Unit) {
    fun dp(px: Int) = (px * activity.resources.displayMetrics.density).toInt()
    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(8), dp(22), dp(8))
    }
    fun heading(value: String, description: Boolean = false) = panel.addView(TextView(activity).apply {
        text = value
        textSize = if (description) 14f else 15f
        setTextColor(if (description) Color.rgb(187, 206, 205) else Color.rgb(197, 249, 101))
        if (!description) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(12), 0, dp(6))
    })
    fun options(names: List<String>, selected: Int, colors: List<Int> = emptyList()): RadioGroup {
        val group = RadioGroup(activity)
        names.forEachIndexed { index, name ->
            val button = RadioButton(activity).apply {
                id = View.generateViewId()
                text = name.lowercase().replaceFirstChar { it.uppercase() }
                minHeight = dp(48)
                if (colors.isNotEmpty()) {
                    val chip = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setSize(dp(22),dp(22))
                        setStroke(dp(1), Color.GRAY)
                        setColor(colors[index])
                    }
                    setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,chip,null)
                }
            }
            group.addView(button, RadioGroup.LayoutParams(-1,-2))
            if (index == selected) group.check(button.id)
        }
        panel.addView(group)
        return group
    }
    heading("Applies to the next delivery. Choose Any ball if the colour is hard to see.", description = true)
    heading("Material")
    val type = options(BallType.entries.map { it.name }, current?.type?.ordinal ?: 0)
    heading("Colour")
    val color = options(BallColor.entries.map { it.name }, current?.color?.ordinal ?: 0,
        listOf(0xffba2735.toInt(),Color.WHITE,0xffff599b.toInt(),0xffc8ff27.toInt()))
    fun RadioGroup.selection() = indexOfChild(findViewById(checkedRadioButtonId))
    AlertDialog.Builder(activity).setTitle("Practice ball")
        .setView(ScrollView(activity).apply { addView(panel) })
        .setNeutralButton("Any ball") { _, _ -> save(null) }
        .setNegativeButton("Cancel",null)
        .setPositiveButton("Apply") { _, _ ->
            save(BallProfile(BallType.entries[type.selection()], BallColor.entries[color.selection()]))
        }.show()
}
