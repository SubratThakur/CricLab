package org.netpractice.app

import android.app.Activity
import android.app.Dialog
import android.graphics.*
import android.view.*
import android.widget.*
import java.io.File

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
    var wicket: Wicket? = null
        set(value) { field = value; invalidate() }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = resources.displayMetrics.density * 1.4f
        color = green
        alpha = 195
    }
    override fun onDraw(canvas: Canvas) {
        val w = wicket ?: return
        val area = if (image is TextureView) image.imageArea()
            else RectF(image.left.toFloat(), image.top.toFloat(), image.right.toFloat(), image.bottom.toFloat())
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
    val area = preview.imageArea()
    val bitmap = preview.bitmap ?: return null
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
        text = "Mark the striker’s wicket"
    }
    val prompt = TextView(activity).apply {
        textSize = 16f
        setTextColor(Color.WHITE)
        minLines = 2
        setPadding(0,dp(8),0,dp(8))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    panel.addView(title)
    panel.addView(prompt)
    val pins = mutableListOf<Pin>()
    val confirm = Button(activity).apply { text = "Save guide"; isAllCaps = false; setTextColor(green) }
    val undo = Button(activity).apply { text = "Undo"; isAllCaps = false }
    val cancel = Button(activity).apply { text = "Cancel"; isAllCaps = false; setOnClickListener { dialog.dismiss() } }
    fun guide() = if (pins.size == 3) runCatching { Wicket(pins[0],pins[1],pins[2]) }.getOrNull() else null
    fun refresh() {
        confirm.isEnabled = guide() != null
        confirm.alpha = if (confirm.isEnabled) 1f else .4f
        undo.isEnabled = pins.isNotEmpty()
        prompt.text = when (pins.size) {
            0 -> "1 of 3  ·  Tap the base of the left stump."
            1 -> "2 of 3  ·  Tap the base of the right stump."
            2 -> "3 of 3  ·  Tap the top of the middle stump."
            else -> if (confirm.isEnabled) "Check alignment. The guide applies to future clips." else
                "Check pin order and spacing. Undo to correct the guide."
        }
    }
    val picture = object : View(activity) {
        val target = RectF()
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = green; strokeWidth = density * 2 }
        override fun onDraw(c: Canvas) {
            val ratio = minOf(width / area.width(), height / area.height())
            val w = area.width()*ratio
            val h = area.height()*ratio
            target.set((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2)
            c.drawBitmap(bitmap,Rect(area.left.toInt(),area.top.toInt(),area.right.toInt(),area.bottom.toInt()),target,null)
            guide()?.let { c.drawGuide(target,it,pen) }
            pins.forEach { p ->
                val x = target.left + p.x*w
                val y = target.top + p.y*h
                pen.color = dark
                c.drawCircle(x,y,density*5,pen)
                pen.color = green
                c.drawCircle(x,y,density*3,pen)
            }
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP && pins.size < 3 && target.contains(event.x,event.y)) {
                pins.add(Pin((event.x-target.left)/target.width(),(event.y-target.top)/target.height()))
                refresh()
                invalidate()
                performClick()
            }
            return true
        }
        override fun performClick(): Boolean { super.performClick(); return true }
    }
    undo.setOnClickListener {
        if (pins.isNotEmpty()) pins.removeAt(pins.lastIndex)
        refresh()
        picture.invalidate()
    }
    confirm.setOnClickListener {
        guide()?.let { if (save(it)) dialog.dismiss() else prompt.text = "Could not save. Check storage and try again." }
    }
    panel.addView(picture,LinearLayout.LayoutParams(-1,0,1f))
    val row = LinearLayout(activity)
    listOf(cancel,undo,confirm).forEach { row.addView(it,LinearLayout.LayoutParams(0,-2,1f)) }
    panel.addView(row)
    refresh()
    val container = FrameLayout(activity).apply {
        fitsSystemWindows = true
        setBackgroundColor(dark)
        addView(panel)
    }
    dialog.setContentView(container)
    dialog.setOnDismissListener { picture.background = null; bitmap.recycle() }
    dialog.show()
    return dialog
}
