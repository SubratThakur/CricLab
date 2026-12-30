package org.netpractice.app

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Plain-language account of the analysis evidence. */
internal fun trackingSummary(context: Context, analysis: ClipAnalysis): View {
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density + .5f).toInt()
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(8))
    }
    fun label(value: String, color: Int, size: Float) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, dp(2), 0, dp(2))
    }
    val confidence = if (analysis.confidence.isFinite())
        "${(analysis.confidence.coerceIn(0f, 1f) * 100).roundToInt()}/100" else "unavailable"
    val headline = if (analysis.shot == null) "No ball trajectory" else "Track fit  ·  $confidence"
    box.addView(label(headline, Color.rgb(197, 250, 103), 15f))
    val detail = if (analysis.reason.startsWith("Mark the wicket before recording"))
        "No wicket scale for this clip. You can still review the stroke and enter runs."
    else analysis.reason
    box.addView(label(detail, Color.WHITE, 14f))
    val contact = analysis.contactMs?.let { " · Contact at ${it.coerceAtLeast(0)} ms" } ?: ""
    if (analysis.ball.isNotEmpty() || analysis.bat.isNotEmpty()) {
        box.addView(label("Ball frames  ·  ${analysis.ball.size}    Bat frames  ·  ${analysis.bat.size}$contact", Color.rgb(187, 206, 205), 13f))
    }
    if (analysis.shot != null) {
        box.addView(label("The fit score measures consistency with the motion model. Check the direction and simulated distance before confirming.", Color.rgb(187, 206, 205), 13f))
    }
    return box
}
