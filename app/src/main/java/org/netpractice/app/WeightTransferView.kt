package org.netpractice.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/** Comparison of measured 2D motion across the shot families visible in a session. */
internal class WeightTransferView(context: Context, shots: List<WeightTransferShot>) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density + .5f).toInt()
    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = GradientDrawable().apply { setColor(Color.rgb(19, 40, 45)); cornerRadius = dp(16).toFloat() }
        fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
            text = value; textSize = size.toFloat(); setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        val white = Color.rgb(244, 249, 245)
        val muted = Color.rgb(171, 194, 194)
        val lime = Color.rgb(197, 250, 103)
        addView(label("Weight transfer comparison", 19, white, true))
        addView(label("Median sideways hip movement relative to feet, in torso lengths", 13, muted).apply {
            setPadding(0, dp(4), 0, dp(8))
        })
        val groups = compareWeightTransfer(shots)
        if (groups.isEmpty()) {
            addView(label("Not enough visible pose evidence for a comparison.", 14, white))
        } else {
            val max = groups.maxOf { it.median }.coerceAtLeast(.05f)
            groups.forEach { group ->
                val value = String.format(Locale.US, "%.2f", group.median)
                addView(label("${group.family}  ·  $value  ·  ${group.count} ${if (group.count == 1) "shot" else "shots"}", 14, white, true).apply {
                    setPadding(0, dp(8), 0, dp(4))
                })
                val track = LinearLayout(context).apply {
                    background = GradientDrawable().apply { setColor(Color.rgb(42, 72, 72)); cornerRadius = dp(3).toFloat() }
                }
                val bar = android.view.View(context).apply {
                    background = GradientDrawable().apply { setColor(lime); cornerRadius = dp(3).toFloat() }
                }
                track.addView(bar, LayoutParams(0, dp(6), (group.median / max).coerceIn(0f, 1f)))
                track.addView(android.view.View(context), LayoutParams(0, dp(6), (1f - group.median / max).coerceAtLeast(.001f)))
                track.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(track, LayoutParams(-1, dp(6)))
            }
        }
        addView(label("This 2D estimate cannot measure foot pressure or forward transfer. Camera angle and visibility affect comparisons.", 13, muted).apply {
            setPadding(0, dp(10), 0, 0)
        })
    }
}
