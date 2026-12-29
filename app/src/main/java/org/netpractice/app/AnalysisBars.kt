package org.netpractice.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** Small, accessible count chart; labels and counts remain visible without colour. */
internal class AnalysisBars(context: Context, values: List<Pair<String, Int>>) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(n: Int) = (n * density + .5f).toInt()
    private fun shape(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(4).toFloat() }
    init {
        orientation = VERTICAL
        val maximum = values.maxOfOrNull { it.second.coerceAtLeast(0) } ?: 0
        values.forEach { (name, rawCount) ->
            val count = rawCount.coerceAtLeast(0)
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
                contentDescription = "$name: $count"
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            }
            val title = TextView(context).apply {
                text = name
                textSize = 14f
                setTextColor(Color.rgb(244, 249, 245))
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val track = LinearLayout(context).apply {
                orientation = HORIZONTAL
                background = shape(Color.rgb(38, 66, 68))
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                if (maximum > 0 && count > 0) {
                    addView(android.view.View(context).apply { background = shape(Color.rgb(197, 250, 103)) },
                        LayoutParams(0, dp(10), count.toFloat()))
                    if (maximum > count) addView(android.view.View(context), LayoutParams(0, dp(10), (maximum-count).toFloat()))
                }
            }
            val number = TextView(context).apply {
                text = count.toString()
                textSize = 14f
                setTextColor(Color.rgb(244, 249, 245))
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.END
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            row.addView(title, LayoutParams(dp(76), -2))
            row.addView(track, LayoutParams(0, dp(10), 1f))
            row.addView(number, LayoutParams(dp(42), -2))
            addView(row, LayoutParams(-1, -2))
        }
    }
}
