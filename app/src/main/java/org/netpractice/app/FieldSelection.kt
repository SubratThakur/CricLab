package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

internal fun chooseField(
    activity: Activity,
    boundary: Int,
    current: List<FieldPosition>,
    hand: BattingHand,
    startNets: Boolean = false,
    onConfirm: (List<FieldPosition>) -> Unit
) {
    fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(4), dp(22), dp(10))
    }
    val preview = WagonWheelView(activity).apply {
        battingHand = hand
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    panel.addView(preview, LinearLayout.LayoutParams(-1, dp(184)).apply {
        gravity = Gravity.CENTER_HORIZONTAL
    })
    val detail = TextView(activity).apply {
        gravity = Gravity.CENTER
        textSize = 14f
        setTextColor(Color.rgb(187, 206, 205))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    panel.addView(detail, LinearLayout.LayoutParams(-1, -2))

    val options = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
    panel.addView(options, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    val fields = linkedMapOf<Int, List<FieldPosition>>()
    fun addField(label: String, positions: List<FieldPosition>): RadioButton {
        val option = RadioButton(activity).apply {
            id = View.generateViewId()
            text = label
            minimumHeight = dp(48)
        }
        fields[option.id] = positions
        options.addView(option, RadioGroup.LayoutParams(-1, -2))
        return option
    }
    val default = addField("Default field", defaultField(boundary))
    addField("Ring field", practiceField(boundary, deep = false))
    addField("Deep field", practiceField(boundary, deep = true))
    fun fieldOption(positions: List<FieldPosition>) = fields.entries
        .firstOrNull { sameField(it.value, positions) }?.key
    var custom: RadioButton? = null
    val initial = fieldOption(current)
        ?: addField("Custom field", current.toList()).also { custom = it }.id
    fun selectedField() = fields[options.checkedRadioButtonId] ?: fields.getValue(default.id)
    fun updatePreview() {
        val selected = selectedField()
        val count = if (selected.size == 1) "1 fielder" else "${selected.size} fielders"
        detail.text = "$count · $boundary m boundary"
        preview.contentDescription = buildString {
            append("Field preview. ${wheelDirectionDescription(hand)}")
            selected.forEachIndexed { index, position ->
                val region = cricketRegion(wheelAngle(position.angle, hand))
                append(" Fielder ${index + 1}, $region, ${position.distance.roundToInt()} metres.")
            }
        }
        preview.bind(boundary, selected, emptyList())
    }
    options.setOnCheckedChangeListener { _, _ -> updatePreview() }
    options.check(initial)
    panel.addView(Button(activity).apply {
        text = "Place fielders manually"
        isAllCaps = false
        minimumHeight = dp(48)
        setOnClickListener {
            editField(activity, boundary, selectedField(), hand, saveLabel = "Use placement") { updated ->
                val id = fieldOption(updated) ?: run {
                    val option = custom ?: addField("Custom field", updated).also { custom = it }
                    fields[option.id] = updated
                    option.id
                }
                if (id == options.checkedRadioButtonId) updatePreview() else options.check(id)
            }
        }
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

    val scroll = ScrollView(activity).apply { addView(panel) }
    AlertDialog.Builder(activity).setTitle("Choose a field")
        .setView(scroll)
        .setNegativeButton("Cancel", null)
        .setPositiveButton(if (startNets) "Start Nets" else "Save field") { _, _ ->
            onConfirm(selectedField().toList())
        }
        .show()
}
