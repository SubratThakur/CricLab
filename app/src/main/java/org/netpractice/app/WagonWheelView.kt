package org.netpractice.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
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
import kotlin.math.roundToInt

/** Bowler at the bottom. Handedness changes the presentation, never the stored shot or field. */
class WagonWheelView(context: Context) : View(context) {
    internal var battingHand: BattingHand? = null
    internal var boundaryLabel: String? = null
    internal var fieldMeters: Int? = null
    internal var showSectorShares = false
        set(value) { field = value; invalidate() }
    // Only the endpoint editor needs the extra space beyond the rope.
    internal var allowBeyondRope = false
        set(value) {
            field = value
            geometry = WheelGeometry(boundary, range)
            invalidate()
        }
    private val range get() = if (allowBeyondRope) maxOf(100.0, shotReach) else shotReach
    private val strikerY get() = centerY - (radius * geometry.strikerInset).toFloat()
    var onShot: ((angle: Double, distance: Double) -> Unit)? = null
    internal var onFieldMoved: ((index: Int, angle: Double, distance: Double) -> Unit)? = null
    internal var onFielderSelected: ((index: Int) -> Unit)? = null
    internal var selectedFielder: Int? = null
        set(value) { field = value; invalidate() }
    private var boundary = 70
    private var field: List<FieldPosition> = emptyList()
    private var shots: List<Shot> = emptyList()
    private var results: List<String> = emptyList()
    private var drawOrder = emptyList<Int>()
    private var shotReach = 70.0
    private var geometry = WheelGeometry(boundary, range)
    internal var filter: WheelGroup? = null
        set(value) { field = value; invalidate() }
    private var draggingFielder = -1
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val drawing = WagonWheelDrawing()
    private val density = resources.displayMetrics.density
    private val centerX get() = width / 2f
    private val centerY get() = height / 2f
    private val small get() = min(width, height) < 195f * density
    // Leave room for both the widest side label and a landing ring on the rope.
    private val marginDp get() = when {
        small -> 19f
        showSectorShares -> 40f
        else -> 29f
    }
    private val radius get() = (min(width, height) / 2f - marginDp * density).coerceAtLeast(1f)

    fun bind(boundary: Int, field: List<FieldPosition>, shots: List<Shot>, results: List<String> = emptyList()) {
        this.boundary = boundary.coerceIn(1, 100)
        this.field = field.toList()
        this.shots = shots.toList()
        // Long traces go underneath the landing rings of nearer deliveries.
        drawOrder = shots.indices.sortedByDescending { shots[it].distance }
        shotReach = wheelReach(this.boundary, this.shots)
        geometry = WheelGeometry(this.boundary, range)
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

    private fun fielderPoint(position: FieldPosition): Pair<Float, Float> {
        val (dx, dy) = geometry.offset(position.angle, position.distance, battingHand)
        return centerX + (dx * radius).toFloat() to strikerY + (dy * radius).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sectorCounts = if (showSectorShares && !small) IntArray(cricketRegions.size) else null
        drawing.ground(canvas, centerX, centerY, radius, geometry, density, fieldMeters ?: boundary, sectorCounts != null)
        paint.style = Paint.Style.FILL
        field.forEachIndexed { index, position ->
            val (fx, fy) = fielderPoint(position)
            if (onFieldMoved == null) {
                paint.color = Color.rgb(34, 65, 51)
                canvas.drawCircle(fx, fy, 4.5f * density, paint)
                paint.color = Color.rgb(169, 207, 173)
                canvas.drawCircle(fx, fy, 2.75f * density, paint)
            } else {
                paint.color = if (index == selectedFielder) Color.WHITE else Color.rgb(25, 43, 36)
                canvas.drawCircle(fx, fy, 10 * density, paint)
                paint.color = Color.rgb(202, 245, 99)
                canvas.drawCircle(fx, fy, 8 * density, paint)
                paint.color = Color.rgb(20, 35, 29)
                paint.textSize = 10 * density
                paint.isFakeBoldText = true
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText((index + 1).toString(), fx, fy + 3 * density, paint)
                paint.isFakeBoldText = false
            }
        }
        for (index in drawOrder) {
            val shot = shots[index]
            val result = results.getOrNull(index)
            if (!shot.isValid() || shot.distance <= 0 || !filter.includes(result)) continue
            drawing.ray(canvas, centerX, strikerY, radius, geometry.trace(shot, battingHand),
                wheelResultColor(result), (if (small) .9f else 1.15f) * density)
            if (sectorCounts != null) {
                val region = cricketRegion(wheelAngle(shot.angle, battingHand))
                sectorCounts[cricketRegions.indexOf(region)]++
            }
        }
        if (sectorCounts == null) drawDirectionLabels(canvas)
        else drawSectorLabels(canvas, sectorCounts)
    }

    private fun drawDirectionLabels(canvas: Canvas) {
        paint.color = Color.rgb(215, 232, 226)
        paint.textSize = (if (small) 9f else 11f) * density
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        val labelRadius = radius + density * (if (small) 11f else 17f)
        val adjust = -(paint.ascent() + paint.descent()) / 2f
        canvas.drawText("BEHIND", centerX, centerY + adjust - labelRadius, paint)
        val ropeLabel = boundaryLabel ?: "$boundary m ROPE"
        canvas.drawText("STRAIGHT  ·  $ropeLabel", centerX, centerY + adjust + labelRadius, paint)
        val side = (centerX - radius) / 2f
        canvas.drawText(if (battingHand == BattingHand.LEFT) "LEG" else "OFF", side, strikerY + adjust, paint)
        canvas.drawText(if (battingHand == BattingHand.LEFT) "OFF" else "LEG", width - side, strikerY + adjust, paint)
        paint.isFakeBoldText = false
    }

    private fun drawSectorLabels(canvas: Canvas, counts: IntArray) {
        val total = counts.sum()
        paint.typeface = Typeface.DEFAULT_BOLD

        for ((index, region) in cricketRegions.withIndex()) {
            val (dx, dy) = wheelOffset(wheelAngle(index * 45.0, battingHand), battingHand)
            val atSide = index == 2 || index == 6
            val labelRadius = radius + (if (index % 2 == 0) marginDp / 2f else 36f) * density
            paint.textSize = 10f * density
            paint.textAlign = Paint.Align.CENTER
            val label = if (region == "Third") "Third man" else region
            val split = atSide && region == "Square leg"
            val inset = paint.measureText(if (split) "Square" else label) / 2 + density
            val x = (centerX + dx.toFloat() * labelRadius).coerceIn(inset, width - inset)
            val y = if (atSide) strikerY else centerY + dy.toFloat() * labelRadius
            val nameBaseline = y + (if (total == 0) 3f else -2f) * density
            paint.color = if (counts[index] > 0) 0xffedf2e1.toInt() else 0xffb6c6b1.toInt()
            if (split) {
                canvas.drawText("Square", x, nameBaseline - 11f * density, paint)
                canvas.drawText("leg", x, nameBaseline, paint)
            } else canvas.drawText(label, x, nameBaseline, paint)
            if (total > 0) {
                paint.textSize = 13f * density
                paint.color = if (counts[index] > 0) 0xfff0ffc6.toInt() else 0xffb6c6b1.toInt()
                val percent = (counts[index] * 100.0 / total).roundToInt()
                canvas.drawText("$percent%", x, y + 12f * density, paint)
            }
        }
        paint.typeface = Typeface.DEFAULT
    }

    private fun location(event: MotionEvent): Pair<Double, Double> {
        val dx = (event.x - centerX).toDouble()
        val dy = (event.y - strikerY).toDouble()
        val limit = if (allowBeyondRope) 100.0 else range
        val (angle, distance) = geometry.location(dx / radius, dy / radius, battingHand)
        return angle to distance.coerceAtMost(limit)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onFieldMoved == null && onShot == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (onFieldMoved != null) {
                    fun distance(i: Int): Float {
                        val (fx, fy) = fielderPoint(field[i])
                        return hypot(event.x - fx, event.y - fy)
                    }
                    draggingFielder = field.indices.minByOrNull(::distance)?.takeIf { distance(it) <= 24 * density } ?: -1
                    dragging = false
                    downX = event.x
                    downY = event.y
                    // The parent may otherwise consume the first move of a vertical drag.
                    if (draggingFielder >= 0) parent?.requestDisallowInterceptTouchEvent(true)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (draggingFielder >= 0) {
                    dragging = dragging || hypot(event.x - downX, event.y - downY) >= touchSlop
                    if (dragging) {
                        val (angle, distance) = location(event)
                        onFieldMoved?.invoke(draggingFielder, angle, distance.coerceAtMost(boundary.toDouble()))
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val (angle, distance) = location(event)
                when {
                    draggingFielder >= 0 && dragging ->
                        onFieldMoved?.invoke(draggingFielder, angle, distance.coerceAtMost(boundary.toDouble()))
                    draggingFielder >= 0 -> onFielderSelected?.invoke(draggingFielder)
                    onFieldMoved == null -> onShot?.invoke(angle, distance)
                }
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
internal fun editField(
    context: Context,
    boundary: Int,
    field: List<FieldPosition>,
    hand: BattingHand?,
    saveLabel: String = "Save",
    onSave: (List<FieldPosition>) -> Unit
) {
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
    layout.addView(label("Tap to select a fielder. Drag it inside the $limit m rope or use the sliders."))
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
    buttons.addView(add, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = (8 * dp).toInt() })
    buttons.addView(remove, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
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
        angleBar.progress = kotlin.math.round(normalizeAngle(position?.angle ?: 0.0)).toInt() % 360
        distanceBar.progress = kotlin.math.round(position?.distance ?: 0.0).toInt().coerceIn(0, limit)
        val region = position?.let { cricketRegion(wheelAngle(it.angle, hand)) }
        angleText.text = if (region == null) "Angle" else "$region  ·  ${angleBar.progress}°"
        distanceText.text = "Distance  ·  ${distanceBar.progress} m"
        view.selectedFielder = selected.takeIf { position != null }
        view.bind(limit, positions, emptyList())
        updating = false
    }
    val listener = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
            if (!fromUser || updating) return
            val position = positions.getOrNull(selected) ?: return
            val updated = if (bar === angleBar) position.copy(angle = value.toDouble())
                else position.copy(distance = value.toDouble())
            positions = positions.toMutableList().apply { this[selected] = updated }
            refresh()
        }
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
    fun selectFielder(index: Int) {
        selected = index
        spinner.setSelection(index)
        refresh()
    }
    view.onFielderSelected = ::selectFielder
    view.onFieldMoved = { index, angle, distance ->
        positions = positions.toMutableList().apply { this[index] = FieldPosition(angle, distance.coerceAtMost(limit.toDouble())) }
        selectFielder(index)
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
    val custom = Button(context).apply {
        text = "Saved fields"
        isAllCaps = false
        setOnClickListener {
            val prefs = context.getSharedPreferences("custom-fields", Context.MODE_PRIVATE)
            val names = prefs.all.keys.sorted()
            val actions = listOf("Save current field…") + names.map { "Load · $it" }
            AlertDialog.Builder(context).setTitle("Saved fields")
                .setItems(actions.toTypedArray()) { _, choice ->
                    if (choice == 0) {
                        val input = android.widget.EditText(context).apply {
                            hint = "Field name"
                            setSingleLine()
                            filters = arrayOf(android.text.InputFilter.LengthFilter(60))
                        }
                        val form = LinearLayout(context).apply {
                            val inset = (22 * dp).toInt()
                            setPadding(inset, inset / 2, inset, 0)
                            addView(input, LinearLayout.LayoutParams(-1, -2))
                        }
                        val prompt = AlertDialog.Builder(context).setTitle("Save field preset").setView(form)
                            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).show()
                        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                            val name = input.text.toString().trim()
                            fun savePreset() {
                                prefs.edit().putString(name,
                                    positions.joinToString(";") { "${it.angle},${it.distance}" }).apply()
                                prompt.dismiss()
                                android.widget.Toast.makeText(context, "Field saved", android.widget.Toast.LENGTH_SHORT).show()
                            }
                            when {
                                name.isEmpty() -> input.error = "Enter a field name"
                                prefs.contains(name) -> AlertDialog.Builder(context)
                                    .setTitle("Replace saved field?").setMessage(name)
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton("Replace") { _, _ -> savePreset() }.show()
                                else -> savePreset()
                            }
                        }
                    } else {
                        val name = names[choice - 1]
                        val saved = prefs.getString(name, null).orEmpty()
                        val loaded = if (saved.isEmpty()) emptyList() else saved.split(';').mapNotNull { part ->
                            val pieces = part.split(',')
                            val angle = pieces.getOrNull(0)?.toDoubleOrNull()
                            val distance = pieces.getOrNull(1)?.toDoubleOrNull()
                            if (pieces.size == 2 && angle != null && distance != null && angle.isFinite() && distance.isFinite())
                                FieldPosition(normalizeAngle(angle), distance.coerceIn(0.0, limit.toDouble())) else null
                        }
                        if (loaded.size <= 9 && (saved.isEmpty() || loaded.size == saved.split(';').size)) {
                            positions = loaded; selected = 0; refresh(true)
                        }
                    }
                }.setNeutralButton(if (names.isEmpty()) null else "Delete preset") { _, _ ->
                    if (names.isNotEmpty()) AlertDialog.Builder(context).setTitle("Delete saved field")
                        .setItems(names.toTypedArray()) { _, i ->
                            AlertDialog.Builder(context).setMessage("Delete ${names[i]}?")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete") { _, _ -> prefs.edit().remove(names[i]).apply() }.show()
                        }.show()
                }.setNegativeButton("Close", null).show()
        }
    }
    layout.addView(custom, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (8 * dp).toInt() })

    val scroll = ScrollView(context).apply { isFillViewport = false; addView(layout) }
    val dialog = AlertDialog.Builder(context).setTitle("Edit field")
        .setView(scroll).setNegativeButton("Cancel", null)
        .setNeutralButton("Reset", null)
        .setPositiveButton(saveLabel) { _, _ -> onSave(positions.toList()) }.create()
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
    "W" -> Color.rgb(222, 165, 255)
    "6" -> Color.rgb(255, 107, 101)
    "4" -> Color.rgb(255, 157, 54)
    "1" -> Color.rgb(255, 222, 81)
    "2" -> Color.rgb(112, 181, 255)
    "3" -> Color.rgb(146, 236, 115)
    else -> Color.rgb(205, 216, 218)
}

/** Tapping the active colour restores all shots. Filtering never mutates session scores. */
internal fun wheelLegend(context: Context, wheel: WagonWheelView, results: List<String>,
                         changed: (WheelGroup?) -> Unit): View {
    val dp = context.resources.displayMetrics.density
    val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    panel.addView(TextView(context).apply {
        text = "Solid for grounded  ·  Dashed for lofted"
        setTextColor(0xffbbcecd.toInt())
        textSize = 12f
        gravity = android.view.Gravity.CENTER
        setPadding(0, 0, 0, (8 * dp).toInt())
    }, LinearLayout.LayoutParams(-1, -2))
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
            text = if (group == WheelGroup.RUNS) SpannableStringBuilder("1  2  3").apply {
                listOf("1", "2", "3").forEach { code ->
                    val start = indexOf(code)
                    setSpan(ForegroundColorSpan(wheelResultColor(code)), start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else group.title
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
                if (group == WheelGroup.RUNS) {
                    setColor(Color.rgb(36, 64, 61))
                    setStroke((dp * 1.2f).toInt(), Color.rgb(120, 163, 141))
                } else setColor(wheelResultColor(group.results.first()))
                cornerRadius = 10 * dp
                if (active) setStroke((3 * dp).toInt(), Color.WHITE)
            }
        }
        val count = results.count { selected.includes(it) }
        status.text = if (selected == null) "$count shots · Tap a colour to filter"
            else "${selected.spoken} · $count of ${results.size} · Tap again to reset"
        changed(selected)
    }
    buttons.forEach { (group, button) -> button.setOnClickListener { update(group.toggled(wheel.filter)) } }
    update(wheel.filter)
    return panel
}
