package org.netpractice.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

internal fun powerScaleColors() = intArrayOf(
    Color.WHITE, Color.rgb(255, 222, 66), Color.rgb(92, 205, 105), Color.rgb(238, 76, 67)
)

/** A user-adjustable power rating on a continuous 0–100 scale. */
internal class PowerRatingView(
    context: Context,
    private val estimate: Int?,
    rating: Int?,
    private val onUserChange: (Int?) -> Unit
) : LinearLayout(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private val valueLabel = TextView(context).apply {
        setTextColor(Color.rgb(244, 249, 245))
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
    }

    private val auto = Button(context).apply {
        text = "Auto"
        isAllCaps = false
        minWidth = dp(68)
        contentDescription = "Use automatic power estimate"
        setOnClickListener { setRating(null); onUserChange(null) }
    }
    private val slider = SeekBar(context).apply {
        max = 100
        contentDescription = "Power rating"
        // Keep the low-to-high color order consistent with the thumb's direction.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        progressTintList = null
        progressBackgroundTintList = null
        secondaryProgressTintList = null
        thumbTintList = null
        val line = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, powerScaleColors())
        line.cornerRadius = dp(4).toFloat()
        progressDrawable = LayerDrawable(arrayOf(line)).apply {
            setLayerGravity(0, Gravity.FILL_HORIZONTAL or Gravity.CENTER_VERTICAL)
            setLayerHeight(0, dp(8))
        }
        splitTrack = false
        thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.rgb(244, 249, 245))
            setStroke(dp(2), Color.rgb(31, 65, 66))
            setSize(dp(24), dp(24))
        }
        minimumHeight = dp(48)
    }

    init {
        orientation = VERTICAL
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(valueLabel, LayoutParams(0, -2, 1f))
            addView(auto, LayoutParams(-2, -2))
        })
        addView(slider, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) select(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                // A tap at the low endpoint can be the first explicit rating of zero.
                if (!auto.isEnabled) select(seekBar.progress)
            }
        })
        setRating(rating)
    }

    private fun select(value: Int) {
        display(value, false)
        onUserChange(value)
    }

    private fun display(value: Int?, automatic: Boolean) {
        auto.isEnabled = !automatic
        auto.isSelected = automatic
        auto.setTextColor(if (automatic) Color.rgb(197,250,103) else Color.WHITE)
        val reading = value?.let { "$it / 100" } ?: "Unrated"
        valueLabel.text = "Power  ·  $reading"
        auto.contentDescription = if (automatic) "Automatic power, $reading" else "Use automatic power estimate"
    }

    private fun setRating(rating: Int?) {
        val value = (rating ?: estimate)?.coerceIn(0, 100)
        slider.progress = value ?: 0
        display(value, rating == null)
    }
}
