package org.netpractice.app

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import java.io.File
import kotlin.math.roundToInt

private val green = Color.rgb(197,250,103)
private val dark = Color.rgb(9,23,27)
internal fun TextureView.imageArea(): RectF {
    val bounds = RectF(0f,0f,width.toFloat(),height.toFloat())
    getTransform(null).mapRect(bounds)
    return bounds
}

private fun Canvas.drawGuide(box: RectF, w: Wicket, pen: Paint) {
    fun x(p: Pin) = box.left + p.x * box.width()
    fun y(p: Pin) = box.top + p.y * box.height()
    val dx = x(w.top) - (x(w.left) + x(w.right)) / 2
    val dy = y(w.top) - (y(w.left) + y(w.right)) / 2
    val mid = Pin((w.left.x+w.right.x)/2, (w.left.y+w.right.y)/2)
    for (p in listOf(w.left, mid, w.right)) drawLine(x(p), y(p), x(p)+dx, y(p)+dy, pen)
    drawLine(x(w.left)+dx,y(w.left)+dy,x(w.right)+dx,y(w.right)+dy,pen)
    drawLine(x(w.left),y(w.left),x(w.right),y(w.right),pen)
}

internal class WicketGuide(private val image: View) : View(image.context) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    var wicket: Wicket? = null
        set(value) { field = value; invalidate() }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = resources.displayMetrics.density * 1.4f
        color = green
        alpha = 195
    }
    private val outline = Paint(pen).apply {
        color = dark
        strokeWidth = resources.displayMetrics.density * 3.4f
    }
    override fun onDraw(canvas: Canvas) {
        val w = wicket ?: return
        val area = if (image is TextureView) image.imageArea()
            else RectF(image.left.toFloat(), image.top.toFloat(), image.right.toFloat(), image.bottom.toFloat())
        canvas.drawGuide(area, w, outline)
        canvas.drawGuide(area,w,pen)
    }
}

internal fun attachWicketGuide(frame: FrameLayout, player: VideoView, clip: File) {
    val time = clip.name.substringBefore('-').toLongOrNull() ?: return
    val w = WicketHistory.read(clip.parentFile ?: return, time) ?: return
    val overlay = WicketGuide(player).apply { wicket = w }
    player.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> overlay.invalidate() }
    frame.addView(overlay, FrameLayout.LayoutParams(-1,-1))
    val toggle = Button(frame.context).apply {
        text = "Hide guide"
        isAllCaps = false
        textSize = 12f
        setBackgroundColor(0xBB09171B.toInt())
        setTextColor(green)
        setOnClickListener {
            val visible = overlay.visibility == View.VISIBLE
            overlay.visibility = if (visible) View.INVISIBLE else View.VISIBLE
            text = if (visible) "Show guide" else "Hide guide"
        }
    }
    frame.addView(toggle, FrameLayout.LayoutParams(-2,-2,Gravity.START or Gravity.BOTTOM))
}

/** Use a frozen view of the same camera buffer. Calibration does not need another camera client. */
internal fun editWicket(activity: Activity, preview: TextureView, save: (Wicket) -> Boolean): Dialog? {
    if (!preview.isAvailable || preview.width == 0 || preview.height == 0) return null
    val area = preview.imageArea()
    val bitmap = try { preview.bitmap } catch (_: IllegalStateException) { null } ?: return null
    val source = Rect().apply { area.round(this) }
    if (!source.intersect(0, 0, bitmap.width, bitmap.height)) {
        bitmap.recycle()
        return null
    }
    val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar)
    val density = activity.resources.displayMetrics.density
    fun dp(n: Int) = (n * density).toInt()
    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(dark)
        setPadding(dp(16),dp(22),dp(16),dp(22))
    }
    val title = TextView(activity).apply {
        textSize = 22f
        setTextColor(green)
        text = "Align the striker’s wicket"
        if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }
    val instructions = TextView(activity).apply {
        textSize = 16f
        setTextColor(Color.WHITE)
        text = "Drag the box over the striker’s stumps. Drag a corner to fit the full wicket, from base to bails."
        setPadding(0,dp(8),0,dp(8))
    }
    val status = TextView(activity).apply {
        textSize = 14f
        setTextColor(0xffbbcecd.toInt())
        minLines = 2
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    panel.addView(title)
    panel.addView(instructions)
    panel.addView(status)
    var box = WicketBox.centered().let { starter ->
        if (source.height() <= source.width()) starter else {
            val center = (starter.left + starter.right) / 2f
            val fraction = .32f * (starter.bottom - starter.top) * source.height() / source.width()
            val halfWidth = (fraction / 2f).coerceAtMost(.5f)
            starter.copy(left = center - halfWidth, right = center + halfWidth)
        }
    }
    var suggestion: WicketBox? = null
    var detecting = true
    var userPlaced = false
    val undoHistory = ArrayDeque<WicketBox>()
    fun action(label: String, primary: Boolean = false) = Button(activity).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(48)
        minimumHeight = dp(48)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setTextColor(if (primary) dark else Color.WHITE)
        val shape = GradientDrawable().apply {
            setColor(if (primary) green else Color.rgb(24, 45, 48))
            cornerRadius = dp(12).toFloat()
            if (!primary) setStroke(dp(1), Color.rgb(67, 91, 88))
        }
        background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), shape, null)
    }
    val confirm = action("Save guide", primary = true)
    val undo = action("Undo")
    val cancel = action("Cancel").apply { setOnClickListener { dialog.dismiss() } }
    fun refresh() {
        confirm.isEnabled = !detecting || userPlaced
        confirm.alpha = if (confirm.isEnabled) 1f else .4f
        undo.isEnabled = undoHistory.isNotEmpty()
        undo.alpha = if (undo.isEnabled) 1f else .4f
        val message = when {
            box == suggestion -> "Automatic suggestion · Check the batting end before saving."
            userPlaced -> "Manual placement"
            detecting -> "Looking for the wicket…"
            else -> "No wicket detected. Tap to position the box."
        }
        if (status.text.toString() != message) status.text = message
    }
    fun remember(previous: WicketBox) {
        if (previous == box) return
        if (undoHistory.size >= 24) undoHistory.removeFirst()
        undoHistory.addLast(previous)
    }
    val picture = object : View(activity) {
        private val target = RectF()
        private val border = RectF()
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
        private val controls = listOf(
            WicketCorner.TOP_LEFT, WicketCorner.TOP_RIGHT,
            WicketCorner.BOTTOM_LEFT, WicketCorner.BOTTOM_RIGHT
        )
        private val accessibilityControls = linkedMapOf(
            "Move box left" to { box.move(-.02f, 0f) },
            "Move box right" to { box.move(.02f, 0f) },
            "Move box up" to { box.move(0f, -.02f) },
            "Move box down" to { box.move(0f, .02f) },
            "Make box wider" to { box.resize(WicketCorner.BOTTOM_RIGHT, box.right + .02f, box.bottom) },
            "Make box narrower" to { box.resize(WicketCorner.BOTTOM_RIGHT, box.right - .02f, box.bottom) },
            "Make box taller" to { box.resize(WicketCorner.BOTTOM_RIGHT, box.right, box.bottom + .02f) },
            "Make box shorter" to { box.resize(WicketCorner.BOTTOM_RIGHT, box.right, box.bottom - .02f) }
        ).mapKeys { AccessibilityNodeInfo.AccessibilityAction(generateViewId(), it.key) }
        private var start: WicketBox? = null
        private var corner: WicketCorner? = null
        private var downX = 0f
        private var downY = 0f
        private var tappedOutside = false

        private fun x(value: Float) = target.left + value * target.width()
        private fun y(value: Float) = target.top + value * target.height()
        private fun cornerX(box: WicketBox, corner: WicketCorner) =
            if (corner == WicketCorner.TOP_LEFT || corner == WicketCorner.BOTTOM_LEFT) box.left else box.right
        private fun cornerY(box: WicketBox, corner: WicketCorner) =
            if (corner == WicketCorner.TOP_LEFT || corner == WicketCorner.TOP_RIGHT) box.top else box.bottom

        override fun onDraw(c: Canvas) {
            if (bitmap.isRecycled) return
            val inset = dp(7)
            val ratio = minOf((width - 2 * inset) / source.width().toFloat(), (height - 2 * inset) / source.height().toFloat())
            if (ratio <= 0f) return
            val w = source.width() * ratio
            val h = source.height() * ratio
            target.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
            c.drawBitmap(bitmap, source, target, null)
            border.set(x(box.left), y(box.top), x(box.right), y(box.bottom))
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = dp(5).toFloat()
            pen.color = dark
            c.drawRect(border, pen)
            pen.strokeWidth = dp(2).toFloat()
            pen.color = green
            c.drawRect(border, pen)
            pen.style = Paint.Style.FILL
            for (handle in controls) {
                val hx = x(cornerX(box, handle))
                val hy = y(cornerY(box, handle))
                pen.color = dark
                c.drawCircle(hx, hy, dp(7).toFloat(), pen)
                pen.color = green
                c.drawCircle(hx, hy, dp(5).toFloat(), pen)
            }
        }

        private fun drag(event: MotionEvent) {
            val previous = start ?: return
            val dx = (event.x - downX) / target.width()
            val dy = (event.y - downY) / target.height()
            val handle = corner
            box = when {
                handle != null -> previous.resize(handle, cornerX(previous, handle) + dx, cornerY(previous, handle) + dy)
                tappedOutside -> previous.move(
                    (event.x - target.left) / target.width() - (previous.left + previous.right) / 2f,
                    (event.y - target.top) / target.height() - (previous.top + previous.bottom) / 2f
                )
                else -> previous.move(dx, dy)
            }
            invalidate()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (target.isEmpty) return false
                    fun distance(handle: WicketCorner) = kotlin.math.hypot(
                        event.x - x(cornerX(box, handle)), event.y - y(cornerY(box, handle))
                    )
                    val central = RectF(border).apply { inset(width() * .24f, height() * .24f) }
                    corner = if (central.contains(event.x, event.y)) null else
                        controls.minByOrNull(::distance)?.takeIf { distance(it) <= dp(24) }
                    if (corner == null && !target.contains(event.x, event.y)) return false
                    start = box
                    downX = event.x
                    downY = event.y
                    tappedOutside = corner == null && !border.contains(event.x, event.y)
                    userPlaced = true
                    refresh()
                }
                MotionEvent.ACTION_MOVE -> drag(event)
                MotionEvent.ACTION_UP -> {
                    start?.let {
                        drag(event)
                        remember(it)
                        start = null
                        refresh()
                        performClick()
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                    start?.let { box = it }
                    start = null
                    refresh()
                    invalidate()
                }
            }
            return true
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            accessibilityControls.keys.forEach(info::addAction)
        }

        override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
            val adjust = accessibilityControls.entries.firstOrNull { it.key.id == action }?.value
                ?: return super.performAccessibilityAction(action, arguments)
            val previous = box
            userPlaced = true
            box = adjust()
            remember(previous)
            refresh()
            invalidate()
            return true
        }

        override fun performClick(): Boolean { super.performClick(); return true }
    }.apply {
        contentDescription = "Wicket box. Move and resize actions available."
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    undo.setOnClickListener {
        undoHistory.removeLastOrNull()?.let { box = it }
        refresh()
        picture.invalidate()
    }
    confirm.setOnClickListener {
        if (save(box.toWicket())) dialog.dismiss() else status.text = "Could not save the guide. Try again."
    }
    panel.addView(picture,LinearLayout.LayoutParams(-1,0,1f))
    val buttons = listOf(cancel, undo, confirm)
    val row = object : LinearLayout(activity) {
        private var stacked: Boolean? = null
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // Keep labels and 48dp targets usable on narrow screens and at larger text sizes.
            val useStack = MeasureSpec.getSize(widthMeasureSpec) < dp(340) ||
                resources.configuration.fontScale > 1.15f
            if (stacked != useStack) {
                stacked = useStack
                orientation = if (useStack) VERTICAL else HORIZONTAL
                buttons.forEachIndexed { index, button ->
                    button.layoutParams = if (useStack) {
                        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                            topMargin = if (index == 0) 0 else dp(8)
                        }
                    } else {
                        LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = if (index == 0) 0 else dp(8)
                        }
                    }
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
    buttons.forEach { row.addView(it) }
    panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    refresh()
    val container = FrameLayout(activity).apply {
        fitsSystemWindows = true
        setBackgroundColor(dark)
        addView(panel)
    }
    dialog.setContentView(container)
    dialog.setOnDismissListener { bitmap.recycle() }
    dialog.show()
    // Downsample only the camera image, so detection and placement share normalized coordinates.
    val scale = minOf(1f, 640f / maxOf(source.width(), source.height()))
    val sampleWidth = (source.width() * scale).roundToInt().coerceAtLeast(1)
    val sampleHeight = (source.height() * scale).roundToInt().coerceAtLeast(1)
    val sample = Bitmap.createBitmap(sampleWidth, sampleHeight, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(sampleWidth * sampleHeight)
    try {
        Canvas(sample).drawBitmap(bitmap, source, Rect(0, 0, sampleWidth, sampleHeight), Paint(Paint.FILTER_BITMAP_FLAG))
        sample.getPixels(pixels, 0, sampleWidth, 0, 0, sampleWidth, sampleHeight)
    } finally {
        sample.recycle()
    }
    val main = Handler(Looper.getMainLooper())
    Thread({
        val pose = WicketPose(activity.assets)
        val detected = try {
            WicketFraming.observe(pixels, sampleWidth, sampleHeight, 0, 0, sampleWidth, sampleHeight) {
                pose.infer(pixels, sampleWidth, sampleHeight)
            }?.wicket
        } catch (error: IllegalArgumentException) {
            android.util.Log.w("WicketGuide", "Invalid wicket candidate", error)
            null
        } finally { pose.release() }
        main.post {
            if (dialog.isShowing) {
                detecting = false
                if (!userPlaced && detected != null) {
                    box = WicketBox.fromWicket(detected)
                    suggestion = box
                    picture.invalidate()
                }
                refresh()
            }
        }
    }, "CricLabs wicket detection").start()
    return dialog
}
