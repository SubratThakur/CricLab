package org.netpractice.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.graphics.drawable.GradientDrawable
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.SeekBar
import android.widget.Button
import android.widget.AdapterView
import kotlin.math.hypot
import kotlin.math.min

/** Bowler at the bottom. Handedness changes the presentation, never the stored shot or field. */
class WagonWheelView(context: Context) : View(context) {
    internal var battingHand: BattingHand? = null
    // Only the endpoint editor needs the extra space beyond the rope.
    internal var allowBeyondRope = false
    private val range get() = if (allowBeyondRope) 100.0 else boundary.toDouble()
    var onShot: ((angle: Double, distance: Double) -> Unit)? = null
    internal var onFieldMoved: ((index: Int, angle: Double, distance: Double) -> Unit)? = null
    private var boundary = 70
    private var field: List<FieldPosition> = emptyList()
    private var shots: List<Shot> = emptyList()
    private var results: List<String> = emptyList()
    internal var filter: WheelGroup? = null
        set(value) { field = value; invalidate() }
    private var draggingFielder = -1
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val centerX get() = width / 2f
    private val centerY get() = height / 2f
    private val small get() = min(width, height) < 195f * density
    private val radius get() = (min(width, height) / 2f - (if (small) 24f else 34f) * density).coerceAtLeast(1f)

    fun bind(boundary: Int, field: List<FieldPosition>, shots: List<Shot>, results: List<String> = emptyList()) {
        this.boundary = boundary.coerceIn(1, 100)
        this.field = field.toList()
        this.shots = shots.toList()
        this.results = results.toList()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (320 * density).toInt()
        val w = resolveSize(desired, widthMeasureSpec)
        val h = resolveSize(desired, heightMeasureSpec)
        val size = min(w, h)
        setMeasuredDimension(size, size)
    }

    private fun x(angle: Double, distance: Double) =
        centerX + (wheelOffset(angle, battingHand).first * distance.coerceIn(0.0,range) / range * radius).toFloat()
    private fun y(angle: Double, distance: Double) =
        centerY + (wheelOffset(angle, battingHand).second * distance.coerceIn(0.0,range) / range * radius).toFloat()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.style = Paint.Style.FILL
        val rope = radius * boundary / range.toFloat()
        paint.color = Color.rgb(20, 52, 55)
        canvas.drawCircle(centerX, centerY, radius, paint)
        paint.color = Color.rgb(23, 86, 71)
        canvas.drawCircle(centerX, centerY, rope, paint)
        paint.color = Color.rgb(29, 99, 79)
        for (i in 0 until 8) {
            canvas.drawArc(centerX-rope, centerY-rope, centerX+rope, centerY+rope,
                45f*i - 11.25f, 22.5f, true, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = Color.rgb(78, 124, 124)
        canvas.drawCircle(centerX, centerY, radius, paint)
        paint.color = Color.rgb(168, 222, 185)
        paint.strokeWidth = 1.5f * density
        canvas.drawCircle(centerX, centerY, rope, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(211, 194, 143)
        canvas.drawRoundRect(centerX - 3*density, centerY - 3*density, centerX + 3*density,
            centerY + 14*density, density, density, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = density
        for (dy in listOf(11, 0)) {
            canvas.drawLine(centerX-4*density, centerY+dy*density, centerX+4*density, centerY+dy*density, paint)
        }
        for ((index, shot) in shots.withIndex()) {
            if (!filter.includes(results.getOrNull(index))) continue
            paint.color = wheelResultColor(results.getOrNull(index))
            paint.strokeWidth = 2 * density
            canvas.drawLine(centerX, centerY, x(shot.angle, shot.distance.coerceIn(0.0, 100.0)), y(shot.angle, shot.distance.coerceIn(0.0, 100.0)), paint)
            canvas.drawCircle(x(shot.angle, shot.distance.coerceIn(0.0, 100.0)), y(shot.angle, shot.distance.coerceIn(0.0, 100.0)), 3 * density, paint)
        }
        paint.color = Color.rgb(25, 43, 36)
        field.forEachIndexed { index, position ->
            val fx = x(position.angle, position.distance.coerceIn(0.0, 100.0))
            val fy = y(position.angle, position.distance.coerceIn(0.0, 100.0))
            canvas.drawCircle(fx, fy, 10 * density, paint)
            paint.color = Color.rgb(202, 245, 99)
            canvas.drawCircle(fx, fy, 8 * density, paint)
            paint.color = Color.rgb(20, 35, 29)
            paint.textSize = 10 * density
            paint.isFakeBoldText = true
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText((index + 1).toString(), fx, fy + 3 * density, paint)
            paint.isFakeBoldText = false
            paint.color = Color.rgb(25, 43, 36)
        }
        paint.color = Color.rgb(215, 232, 226)
        paint.textSize = (if (small) 9f else 11f) * density
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        val labelRadius = radius + density * (if (small) 12f else 18f)
        val baseline = centerY - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText("BEHIND", centerX, baseline - labelRadius, paint)
        canvas.drawText("STRAIGHT", centerX, baseline + labelRadius, paint)
        val side = (centerX - radius - 3f * density) / 2f
        canvas.drawText(if (battingHand == BattingHand.LEFT) "LEG" else "OFF", side, baseline, paint)
        canvas.drawText(if (battingHand == BattingHand.LEFT) "OFF" else "LEG", width - side, baseline, paint)
        paint.isFakeBoldText = false
    }

    private fun location(event: MotionEvent): Pair<Double, Double> {
        val dx = (event.x - centerX).toDouble()
        val dy = (event.y - centerY).toDouble()
        return angleAtOffset(dx, dy, battingHand) to (hypot(dx, dy) / radius * range).coerceIn(0.0,range)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onFieldMoved == null && onShot == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (onFieldMoved != null) {
                    fun distance(i: Int): Float {
                        val fielder = field[i]
                        return hypot(event.x - x(fielder.angle, fielder.distance), event.y - y(fielder.angle, fielder.distance))
                    }
                    draggingFielder = field.indices.minByOrNull(::distance)?.takeIf { distance(it) <= 24 * density } ?: -1
                    // The parent may otherwise consume the first move of a vertical drag.
                    if (draggingFielder >= 0) parent?.requestDisallowInterceptTouchEvent(true)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (draggingFielder >= 0) {
                    val (angle, distance) = location(event)
                    onFieldMoved?.invoke(draggingFielder, angle, distance.coerceAtMost(boundary.toDouble()))
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val (angle, distance) = location(event)
                if (draggingFielder >= 0) onFieldMoved?.invoke(draggingFielder, angle, distance.coerceAtMost(boundary.toDouble()))
                else if (onFieldMoved == null) onShot?.invoke(angle, distance)
                draggingFielder = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> { draggingFielder = -1; parent?.requestDisallowInterceptTouchEvent(false); return true }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Edit up to nine fielders with touch or the angle and distance controls. */
internal fun editField(context: Context, boundary: Int, field: List<FieldPosition>, hand: BattingHand?, onSave: (List<FieldPosition>) -> Unit) {
    val limit = boundary.coerceIn(1, 100)
    var positions = field.take(9).map { FieldPosition(it.angle, it.distance.coerceIn(0.0, limit.toDouble())) }
    var selected = 0
    var updating = false
    val dp = context.resources.displayMetrics.density
    val layout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (18 * dp).toInt()
        setPadding(pad, pad, pad, pad)
    }
    fun label(text: String) = TextView(context).apply {
        this.text = text
        setTextColor(Color.rgb(235, 242, 231))
        textSize = 14f
        setPadding(0, (8*dp).toInt(), 0, (4*dp).toInt())
    }
    layout.addView(label("Drag a fielder inside the ${limit} m rope or use the sliders."))
    val view = WagonWheelView(context).apply {
        battingHand = hand
        contentDescription = "${wheelDirectionDescription(hand)} Use the controls below to place each fielder."
    }
    layout.addView(view, LinearLayout.LayoutParams(-1, (300 * dp).toInt()).apply {
        gravity = android.view.Gravity.CENTER_HORIZONTAL
    })
    val spinner = Spinner(context).apply {
        setPopupBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.rgb(25,54,57))
            cornerRadius = 14 * dp
        })
    }
    layout.addView(spinner, LinearLayout.LayoutParams(-1, (48*dp).toInt()))
    val angleText = label("")
    val angleBar = SeekBar(context).apply { max = 359; contentDescription = "Fielder angle in degrees" }
    val distanceText = label("")
    val distanceBar = SeekBar(context).apply { max = limit; contentDescription = "Fielder distance in metres" }
    layout.addView(angleText); layout.addView(angleBar)
    layout.addView(distanceText); layout.addView(distanceBar)
    val buttons = LinearLayout(context)
    val add = Button(context).apply { text = "Add fielder" }
    val remove = Button(context).apply { text = "Remove fielder" }
    buttons.addView(add, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (8 * dp).toInt() })
    buttons.addView(remove, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    layout.addView(buttons,LinearLayout.LayoutParams(-1,-2).apply { topMargin = (10*dp).toInt() })
    fun refresh(rebuild: Boolean = false) {
        updating = true
        selected = selected.coerceIn(0, (positions.size - 1).coerceAtLeast(0))
        if (rebuild) {
            val names = if (positions.isEmpty()) listOf("No fielders") else positions.indices.map { "Fielder ${it + 1}" }
            spinner.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, names)
            spinner.setSelection(selected)
        }
        val position = positions.getOrNull(selected)
        angleBar.isEnabled = position != null
        distanceBar.isEnabled = position != null
        remove.isEnabled = position != null
        add.isEnabled = positions.size < 9
        angleBar.progress = normalizeAngle(position?.angle ?: 0.0).toInt() % 360
        distanceBar.progress = (position?.distance ?: 0.0).toInt().coerceIn(0, limit)
        angleText.text = "${zones[wheelZone(wheelAngle(angleBar.progress.toDouble(), hand))]}  ·  ${angleBar.progress}°"
        distanceText.text = "Distance  ·  ${distanceBar.progress} m"
        view.bind(limit, positions, emptyList())
        updating = false
    }
    fun updatePosition() {
        if (updating || positions.isEmpty()) return
        positions = positions.toMutableList().apply { this[selected] = FieldPosition(angleBar.progress.toDouble(), distanceBar.progress.toDouble()) }
        refresh()
    }
    val listener = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) { if (fromUser) updatePosition() }
        override fun onStartTrackingTouch(bar: SeekBar?) {}
        override fun onStopTrackingTouch(bar: SeekBar?) {}
    }
    angleBar.setOnSeekBarChangeListener(listener); distanceBar.setOnSeekBarChangeListener(listener)
    spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, item: View?, index: Int, id: Long) {
            if (!updating && positions.isNotEmpty() && selected != index) { selected = index; refresh() }
        }
        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }
    view.onFieldMoved = { index, angle, distance ->
        selected = index
        positions = positions.toMutableList().apply { this[index] = FieldPosition(angle, distance.coerceAtMost(limit.toDouble())) }
        spinner.setSelection(index)
        refresh()
    }
    add.setOnClickListener {
        if (positions.size < 9) { positions = positions + FieldPosition(0.0, limit / 2.0); selected = positions.lastIndex; refresh(true) }
    }
    remove.setOnClickListener {
        if (positions.isNotEmpty()) { positions = positions.toMutableList().apply { removeAt(selected) }; refresh(true) }
    }
    refresh(true)
    val presets = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    for ((title, deep) in listOf("Ring" to false,"Deep field" to true)) {
        presets.addView(Button(context).apply {
            text = title
            isAllCaps = false
            setOnClickListener {
                positions = practiceField(limit,deep)
                selected = 0
                refresh(true)
            }
        },LinearLayout.LayoutParams(0,-2,1f).apply { if (deep) marginStart = (8 * dp).toInt() })
    }
    layout.addView(presets,0,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = (6 * dp).toInt() })
    val scroll = ScrollView(context).apply { isFillViewport = false; addView(layout) }
    val dialog = AlertDialog.Builder(context).setTitle("Edit field")
        .setView(scroll).setNegativeButton("Cancel", null)
        .setNeutralButton("Reset", null)
        .setPositiveButton("Save") { _, _ -> onSave(positions.toList()) }.create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            positions = defaultField(limit).take(9).map { FieldPosition(it.angle, it.distance.coerceIn(0.0, limit.toDouble())) }
            selected = 0
            refresh(true)
        }
    }
    dialog.show()
    dialog.window?.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
        setColor(Color.rgb(16, 38, 43))
        cornerRadius = dp * 18
    })
}

/** A compact key with the same colours as the plotted shots and accessible labels. */
internal fun wheelResultColor(result: String?): Int = when (result) {
    "W" -> Color.rgb(255, 106, 109)
    "6" -> Color.rgb(213, 152, 255)
    "4" -> Color.rgb(77, 198, 255)
    "1", "2", "3" -> Color.rgb(255, 184, 64)
    else -> Color.rgb(205, 216, 218)
}

/** Tapping the active colour restores all shots. Filtering never mutates session scores. */
internal fun wheelLegend(context: Context, wheel: WagonWheelView, results: List<String>,
                         changed: (WheelGroup?) -> Unit): View {
    val dp = context.resources.displayMetrics.density
    val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val row = LinearLayout(context)
    panel.addView(row, LinearLayout.LayoutParams(-1, -2))
    val status = TextView(context).apply {
        setTextColor(0xffbbcecd.toInt())
        textSize = 13f
        gravity = android.view.Gravity.CENTER
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setPadding(0, (8 * dp).toInt(), 0, (6 * dp).toInt())
    }
    panel.addView(status)
    val buttons = WheelGroup.entries.associateWith { group ->
        Button(context).apply {
            text = group.title
            isAllCaps = false
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            textSize = 15f
            setTextColor(0xff09171b.toInt())
            minWidth = 0
            minimumWidth = 0
            minHeight = (48 * dp).toInt()
            setPadding(0, 0, 0, 0)
            row.addView(this, LinearLayout.LayoutParams(0, -2, if (group == WheelGroup.RUNS) 1.25f else 1f).apply {
                if (group.ordinal > 0) marginStart = (5 * dp).toInt()
            })
        }
    }
    fun update(selected: WheelGroup?) {
        wheel.filter = selected
        buttons.forEach { (group, button) ->
            val active = selected == group
            button.isSelected = active
            button.alpha = if (selected == null || active) 1f else .55f
            button.contentDescription = "${group.spoken}, ${results.count { it in group.results }}. " +
                if (active) "Show all shots" else "Filter wagon wheel"
            button.background = GradientDrawable().apply {
                setColor(wheelResultColor(group.results.first()))
                cornerRadius = 10 * dp
                if (active) setStroke((3 * dp).toInt(), Color.WHITE)
            }
        }
        val count = results.count { selected.includes(it) }
        status.text = if (selected == null) "All $count · Tap a colour to filter"
            else "${selected.spoken} · $count of ${results.size} · Tap again to reset"
        changed(selected)
    }
    buttons.forEach { (group, button) -> button.setOnClickListener { update(group.toggled(wheel.filter)) } }
    update(null)
    return panel
}
