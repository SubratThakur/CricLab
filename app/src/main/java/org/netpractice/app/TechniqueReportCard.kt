package org.netpractice.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Readable, explicitly provisional coaching observations for one clip. */
internal class TechniqueReportCard(context: Context, report: TechniqueReport, confirmed: String? = null) : LinearLayout(context) {
    private val white = Color.rgb(244, 249, 245)
    private val muted = Color.rgb(171, 194, 194)
    private val lime = Color.rgb(197, 250, 103)

    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = GradientDrawable().apply {
            setColor(Color.rgb(19, 40, 45))
            cornerRadius = dp(16).toFloat()
        }
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(label("Technique", 19, white, true))
        if (confirmed != null) addView(label("Your label · $confirmed", 16, lime, true))
        addView(label("Model · ${report.displayStroke}", 15, if (confirmed != null) muted else lime, true).apply {
            setPadding(0, dp(8), 0, 0)
        })
        val evidence = if (report.evidence.startsWith("Mark the wicket before recording"))
            "Ball and bat paths need a wicket scale. Batting clips can be recorded without it."
        else report.evidence
        addView(label(evidence, 13, muted).apply { setPadding(0, dp(4), 0, dp(8)) })
        if (report.stroke == null && report.posePattern != null)
            addView(label("The experimental model matched your movement to a shot pattern. It cannot confirm contact with the ball.", 13, muted))
        report.strokeMotion?.let { motion ->
            addView(label("Hand path",16,white,true))
            addView(HandPath(context,motion),LayoutParams(-1,dp(140)).apply { topMargin = dp(8) })
            addView(label("1  Before    2  Near marker    3  Follow-through",13,lime))
            addView(label("Wrist positions relative to your hips at the crosshair.",13,muted))
        }
        category("Posture", report.posture)
        category("Footwork", report.footwork)
        category("Sideways hip movement", report.transfer)
        category("Bat swing", report.swing)
        addView(label("COACHING", 11, lime, true).apply {
            letterSpacing = .08f
            setPadding(0, dp(12), 0, dp(4))
        })
        addView(label(report.feedback, 14, white))
        addView(label("Try: ${report.drill}", 14, muted).apply { setPadding(0, dp(6), 0, 0) })
    }

    private fun category(title: String, observation: String?) {
        val item = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.rgb(27, 54, 57))
                cornerRadius = dp(10).toFloat()
            }
        }
        item.addView(label(title.uppercase(), 11, lime, true).apply { letterSpacing = .06f })
        item.addView(label(observation ?: "Not enough visible evidence", 14, white).apply {
            setPadding(0, dp(3), 0, 0)
        })
        addView(item, LayoutParams(-1, -2).apply { topMargin = dp(6) })
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        includeFontPadding = true
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
}

/** Three measured wrist positions relative to the hip midpoint. No inferred bat or ball path. */
private class HandPath(context: Context, private val motion: StrokeMotion) : View(context) {
    private val density = resources.displayMetrics.density
    private val brush = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = android.graphics.Paint.Cap.ROUND
        textAlign = android.graphics.Paint.Align.CENTER
    }
    init {
        contentDescription = "Hand movement from point one before the shot through point two near the marker to point three in follow-through."
    }
    override fun onDraw(canvas: android.graphics.Canvas) {
        val p = motion.positions
        val xs = listOf(p[0],p[2],p[4],0f)
        val ys = listOf(p[1],p[3],p[5],0f)
        val scale = minOf((width-44*density)/(xs.max()-xs.min()).coerceAtLeast(.5f),
            (height-40*density)/(ys.max()-ys.min()).coerceAtLeast(.5f))
        fun x(i:Int) = width/2f + (xs[i]-(xs.min()+xs.max())/2)*scale
        fun y(i:Int) = height/2f + (ys[i]-(ys.min()+ys.max())/2)*scale
        brush.color = Color.rgb(10,31,35)
        canvas.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),12*density,12*density,brush)
        brush.strokeWidth = density
        brush.color = Color.rgb(78,115,116)
        canvas.drawLine(x(3),0f,x(3),height.toFloat(),brush)
        canvas.drawLine(0f,y(3),width.toFloat(),y(3),brush)
        brush.strokeWidth = 3*density
        brush.color = Color.rgb(123,218,185)
        for (i in 0..1) canvas.drawLine(x(i),y(i),x(i+1),y(i+1),brush)
        brush.textSize = 12*density
        brush.isFakeBoldText = true
        for (i in 0..2) {
            brush.color = if (i == 1) Color.rgb(197,250,103) else Color.WHITE
            canvas.drawCircle(x(i),y(i),10*density,brush)
            brush.color = Color.rgb(9,23,27)
            canvas.drawText((i+1).toString(),x(i),y(i)+4*density,brush)
        }
    }
}
