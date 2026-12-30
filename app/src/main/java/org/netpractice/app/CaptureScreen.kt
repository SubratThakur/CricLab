package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Match both the guide and the camera surface to the complete upright encoder image. */
internal class RecordingFrame(activity: Activity) : FrameLayout(activity) {
    private var aspect = 9f / 16f
    fun setStream(width: Int, height: Int) {
        val ratio = minOf(width,height).toFloat() / maxOf(width,height)
        if (aspect != ratio) {
            aspect = ratio
            requestLayout()
        }
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val width = minOf(w, (h * aspect).toInt())
        val height = minOf(h, (w / aspect).toInt())
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}

/** The TextureView stays attached behind the cover so permission and surface creation can race. */
internal class CaptureScreen(activity: Activity) : LinearLayout(activity) {
    private val panel = Color.rgb(19, 40, 45)
    private val action = Color.rgb(33, 67, 69)
    private val muted = Color.rgb(187, 206, 205)
    private val paper = Color.rgb(244, 249, 245)
    private val lime = Color.rgb(197, 250, 103)
    private val ink = Color.rgb(9, 23, 27)
    val preview = TextureView(activity).apply { isOpaque = false }
    val guideButton = button("Camera guide", false)
    val cameraSettings = button("Camera settings", false)
    val practiceMode = choice("Nets")
    val verifyMode = choice("Match verification")
    val fieldTestMode = choice("Field test")
    val ballButton = button("Ball · Any", false)
    val fieldButton = button("Select field", false)
    val wicketButton = button("Wicket", false)
    val guide = WicketGuide(preview)
    val batter = button("Batter", false)
    val sourceBowler = choice("Bowler")
    val sourceMachine = choice("Machine")
    val modeInfo = button("Capture help", false)
    val library = button("Home", false)
    val primary = button("Start session", true)
    val fullVideo = android.widget.CheckBox(activity).apply {
        text = "Save full session video on this phone"
        setTextColor(paper)
        minHeight = dp(48)
        textSize = 15f
    }
    var onOption: (String) -> Unit = {}
    private val videoBadge = label("", 13, paper, true).apply {
        background = rounded(0xE609171B.toInt(), 12)
        setPadding(dp(10),dp(6),dp(10),dp(6))
        visibility = GONE
    }
    fun videoState(message: String) {
        videoBadge.text = message
        videoBadge.visibility = if (message.isEmpty() || !keepScreenOn) GONE else VISIBLE
    }
    val recovery = button("Recover ball", false)
    val pause = button("Pause", false)
    val finish = button("Finish", false)
    val modeManual = choice("Manual")
    val modeAutomatic = choice("Automatic")
    val refit = button("Refit camera view", false)
    fun closeOptions() = dialog.dismiss()
    val calibrate = button("Recalibrate detection", false)
    val boundary55 = choice("55 m")
    val boundary70 = choice("70 m")
    val boundary75 = choice("75 m")
    val boundary85 = choice("85 m")
    private val icon = ImageView(activity).apply { setImageResource(activity.applicationInfo.icon) }
    private val title = label("CricLabs", 25, paper, true).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
    private val badge = label("", 13, lime, true)
    private val hint = label("", 14, muted)
    private val noticeBox = column()
    private val headline = label("", 22, paper, true)
    private val prompt = label("", 15, muted)
    private val setup = ScrollView(activity)
    private val cover = column()
    private val sessionHelp = detail()
    private val captureHelp = detail()
    private val sourceHelp = detail()
    private val sessionGroup = group("Session type", practiceMode, verifyMode, sessionHelp, 1.6f)
    private val captureGroup = group("Capture", modeManual, modeAutomatic, captureHelp)
    private val sourceGroup = group("Bowler type", sourceBowler, sourceMachine, sourceHelp)
    private val options = column()
    private val boundary = column()
    private val diagnostics = column()
    private val summary = column()
    private val player = label("", 15, paper, true)
    private val equipment = detail()
    private val more = button("Options", false)
    private val liveOptions = button("Options", false)
    private val dialog: AlertDialog
    private val detectionStatus = label("", 13, muted)
    private val row = LinearLayout(activity)
    private val count = label("", 15, lime, true).apply {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var verify = false
    private var finishingCapture = false
    private var startingSession = false

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun gap(n: Int) = LayoutParams(-1, -2).apply { topMargin = dp(n) }
    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun detail() = label("", 14, muted).apply { gravity = Gravity.START }
    private fun heading(value: String) = label(value, 17, paper, true).apply {
        gravity = Gravity.START
        if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }

    private fun pair(left: Button, right: Button, rightWeight: Float = 1f) = LinearLayout(context).apply {
        addView(left, LayoutParams(0, -1, 1f))
        addView(right, LayoutParams(0, -1, rightWeight).apply { marginStart = dp(8) })
    }

    private fun group(name: String, left: Button, right: Button, help: TextView, weight: Float = 1f) =
        column().apply {
            background = rounded(panel, 18)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(heading(name))
            addView(pair(left, right, weight), gap(8))
            addView(help, gap(7))
        }

    init {
        orientation = VERTICAL
        setBackgroundColor(ink)
        setPadding(dp(16), dp(8), dp(16), dp(12))
        val header = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(icon, LayoutParams(dp(44), dp(44)).apply { marginStart = -dp(10) })
        header.addView(title, LayoutParams(0, -2, 1f))
        header.addView(library)
        header.addView(wicketButton)
        header.addView(count, LayoutParams(0, -2, 1f))
        header.addView(liveOptions)
        addView(header, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val stage = FrameLayout(activity)
        stage.addView(RecordingFrame(activity).apply {
            setBackgroundColor(Color.BLACK)
            addView(preview, FrameLayout.LayoutParams(-1, -1))
            addView(guide, FrameLayout.LayoutParams(-1, -1))
        }, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        badge.apply {
            background = rounded(0xE609171B.toInt(), 16)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        stage.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(12), dp(12), dp(12), dp(12))
        })
        stage.addView(videoBadge, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(12), dp(12), dp(12), dp(12))
        })
        noticeBox.apply {
            setPadding(dp(12), dp(16), dp(12), dp(16))
            background = rounded(panel, 18)
            addView(headline)
            addView(prompt, gap(6))
        }
        cover.addView(noticeBox, LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        cover.addView(sessionGroup)
        cover.addView(captureGroup, gap(10))
        cover.addView(sourceGroup, gap(10))
        setup.setBackgroundColor(ink)
        setup.addView(cover)
        stage.addView(setup, FrameLayout.LayoutParams(-1, -1))
        stage.background = rounded(ink, 18)
        stage.clipToOutline = true
        addView(stage, LayoutParams(-1, 0, 1f))

        addView(fullVideo, gap(6))
        val settings = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            summary.addView(player.apply { gravity = Gravity.START })
            summary.addView(equipment, gap(2))
            addView(summary, LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            addView(more)
        }
        addView(settings, gap(10))

        options.setPadding(dp(18), dp(8), dp(18), dp(8))
        options.addView(fieldButton)
        options.addView(batter, gap(8))
        options.addView(ballButton, gap(8))
        val distances = LinearLayout(activity)
        listOf(boundary55, boundary70, boundary75, boundary85).forEach { control ->
            control.textSize = 14f
            control.setPadding(dp(2), dp(6), dp(2), dp(6))
            distances.addView(control, LayoutParams(0, -1, 1f).apply {
                if (control !== boundary55) marginStart = dp(4)
            })
        }
        boundary.addView(heading("Boundary distance"))
        boundary.addView(distances, gap(8))
        options.addView(boundary, gap(16))
        options.addView(refit, gap(8))
        options.addView(calibrate, gap(8))
        options.addView(cameraSettings, gap(8))
        options.addView(pair(guideButton, modeInfo), gap(8))
        diagnostics.addView(heading("Diagnostics"))
        diagnostics.addView(detail().apply {
            text = "A field test compares automatic clips with an observer’s delivery count. It stays out of your practice stats."
        }, gap(4))
        diagnostics.addView(fieldTestMode, gap(8))
        options.addView(diagnostics, gap(16))
        val optionScroll = ScrollView(activity).apply { addView(options) }
        dialog = AlertDialog.Builder(activity).setTitle("Options").setView(optionScroll)
            .setPositiveButton("Done", null).create()
        for (button in listOf(more, liveOptions)) {
            button.setTextColor(lime)
            button.setOnClickListener {
                onOption("Options opened")
                dialog.show()
                optionScroll.scrollTo(0, 0)
            }
        }

        detectionStatus.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        detectionStatus.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        addView(detectionStatus, gap(8))
        hint.apply {
            setPadding(0, dp(10), 0, dp(10))
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(hint, LayoutParams(-1, -2))
        addView(recovery, LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        addView(primary, LayoutParams(-1, -2))
        row.addView(pause, LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(finish, LayoutParams(0, -2, 1f))
        addView(row, gap(8))
    }

    fun purpose(match: Boolean, locked: Boolean, guest: Boolean) {
        if (!keepScreenOn && !finishingCapture) hint.text = if (guest) "Guest session · Excluded from your stats"
            else "Local capture log  ·  Analysis after Finish"
        verify = match
        batter.visibility = if (locked) GONE else VISIBLE
        sessionGroup.visibility = if (locked) GONE else VISIBLE
        diagnostics.visibility = sessionGroup.visibility
        boundary.visibility = sessionGroup.visibility
    }

    /** Reflects the activity's detection state. The activity owns all capture transitions. */
    fun configureDetection(automatic: Boolean, human: Boolean, boundaryMeters: Int, stanceStatus: String, audioStatus: String, calibrationEnabled: Boolean) {
        select(modeManual, !automatic)
        select(modeAutomatic, automatic)
        select(sourceBowler, human)
        select(sourceMachine, !human)
        if (!keepScreenOn) {
            player.text = batter.text.toString().removeSuffix("  ▾")
            equipment.text = ballButton.text.toString().removePrefix("Ball · ") + "  ·  $boundaryMeters m"
            captureHelp.text = when {
                !automatic -> "Tap Start ball before delivery and Stop ball after your follow-through."
                human -> "The camera saves a clip when it detects your swing."
                else -> "The microphone listens for the machine click and impact."
            }
            sourceHelp.text = when {
                !automatic -> "Manual timing works with either bowler type."
                human -> "Use Bowler for throwdowns too. Keep your whole body in view."
                else -> "Allow microphone access and play three trial balls."
            }
        } else {
            captureHelp.text = if (automatic) "Switch to Manual here, or pause to change bowler type."
                else "Pause the session to enable automatic capture."
        }
        detectionStatus.visibility = if (automatic && keepScreenOn) VISIBLE else GONE
        detectionStatus.text = listOf(stanceStatus, audioStatus).filter { it.isNotBlank() }.joinToString("\n")
        calibrate.visibility = if (automatic && keepScreenOn) VISIBLE else GONE
        calibrate.isEnabled = calibrationEnabled
        calibrate.alpha = if (calibrationEnabled) 1f else .55f
        if (boundary.visibility == VISIBLE) {
            listOf(55 to boundary55, 70 to boundary70, 75 to boundary75, 85 to boundary85).forEach { (meters, button) ->
                select(button, meters == boundaryMeters)
                button.contentDescription = "Boundary $meters metres"
            }
        }
    }

    // The same capture controls are available in Options while the preview fills the stage.
    private fun showCamera(running: Boolean) {
        val showing = if (running) VISIBLE else GONE
        val hidden = if (running) GONE else VISIBLE
        icon.visibility = hidden
        title.visibility = hidden
        library.visibility = hidden
        setup.visibility = hidden
        (more.parent as View).visibility = hidden
        wicketButton.visibility = showing
        count.visibility = showing
        badge.visibility = showing
        liveOptions.visibility = showing
        refit.visibility = showing
        if (running == keepScreenOn) return
        dialog.dismiss()
        keepScreenOn = running
        if (running) {
            cover.removeView(captureGroup)
            options.addView(captureGroup, 0, LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        } else {
            options.removeView(captureGroup)
            cover.addView(captureGroup, cover.indexOfChild(sourceGroup), gap(10))
            setup.scrollTo(0, 0)
        }
    }

    fun idle(inSession: Boolean, saved: Int, notice: String?, permissionSettings: Boolean, draining: Boolean) {
        showCamera(false)
        fullVideo.visibility = if (inSession) GONE else VISIBLE
        videoState("")
        if (draining) dialog.dismiss()
        for (button in listOf(library, more, cameraSettings, fieldButton, ballButton)) {
            button.isEnabled = !draining
            button.alpha = if (draining) .55f else 1f
        }
        fieldButton.text = if (inSession) "Edit field" else "Select field"
        finishingCapture = draining
        startingSession = !inSession && !permissionSettings
        noticeBox.visibility = if (inSession || notice != null) VISIBLE else GONE
        if (notice != null) setup.scrollTo(0, 0)
        headline.text = if (inSession) "Session paused" else "Before you start"
        prompt.text = notice ?: if (inSession) {
            "${clipCount(saved)} saved. Resume to record more balls, or finish to analyse."
        } else ""
        hint.text = if (draining) "Finishing clip saves…" else "Local capture log  ·  Analysis after Finish"
        hint.minLines = 1
        primary.text = when {
            permissionSettings -> "Open camera settings"
            inSession -> "Resume session"
            else -> "Start session"
        }
        primary.isEnabled = !draining
        primary.alpha = if (draining) .55f else 1f
        row.visibility = if (inSession) VISIBLE else GONE
        pause.visibility = GONE
        finish.isEnabled = !draining
        finish.alpha = if (draining) .55f else 1f
    }

    fun live(message: String, ready: Boolean, canMark: Boolean, saved: Int, pending: Int, stopping: Boolean, automatic: Boolean, recording: Boolean) {
        showCamera(true)
        fullVideo.visibility = GONE
        val canEdit = !recording && !stopping
        if (!canEdit) dialog.dismiss()
        for (button in listOf(liveOptions, cameraSettings, fieldButton, ballButton)) {
            button.isEnabled = canEdit
            button.alpha = if (canEdit) 1f else .55f
        }
        fieldButton.text = "Edit field"
        wicketButton.visibility = VISIBLE
        wicketButton.text = if (guide.wicket == null) "Wicket" else "Re-align"
        wicketButton.isEnabled = ready && canEdit && pending == 0
        wicketButton.alpha = if (wicketButton.isEnabled) 1f else .55f
        finishingCapture = stopping
        startingSession = false
        count.text = (if (verify) "Match · " else "") + "${clipCount(saved)} saved"
        badge.text = if (stopping) "Finishing clips…" else message
        hint.minLines = 2
        hint.text = when {
            stopping -> "Keep the camera open while your clips save"
            recording -> "Recording · Stop after your follow-through"
            pending > 0 -> "Saving $pending  ·  Keep the camera open"
            !ready -> "Keep the batter in view until Ready"
            automatic -> "No clip? Tap Mark ball or press a volume key at contact"
            else -> "Tap Start ball before each delivery"
        }
        primary.text = when {
            stopping -> "Finishing…"
            recording -> "Stop ball"
            automatic -> "Mark ball"
            else -> "Start ball"
        }
        primary.isEnabled = !stopping && (recording || ready && if (automatic) canMark else pending == 0)
        if (recording) badge.text = "● REC  ·  Ball ${saved + 1}"
        primary.alpha = if (primary.isEnabled) 1f else .55f
        row.visibility = VISIBLE
        pause.visibility = VISIBLE
        for (button in listOf(pause, finish)) {
            button.isEnabled = !stopping
            button.alpha = if (stopping) .55f else 1f
        }
    }

    fun configureFieldTest(selected: Boolean, locked: Boolean, observing: Boolean, marked: Int) {
        if (selected && !fieldTestMode.isSelected) {
            dialog.dismiss()
            setup.scrollTo(0, 0)
        }
        select(fieldTestMode, selected)
        select(practiceMode, !selected && !verify)
        select(verifyMode, !selected && verify)
        captureGroup.visibility = if (selected) GONE else VISIBLE
        sourceGroup.visibility = if (selected && locked) GONE else VISIBLE
        sessionHelp.text = when {
            selected -> "Field test · Automatic capture only. Ask an observer to log each delivery. Choose Nets or Match verification to exit the test."
            verify -> "Record a match, then check each shot and result against the scorebook."
            else -> "Practise in the nets and review your shots after the session."
        }
        if (startingSession) primary.text = if (selected) "Start field test" else "Start session"
        if (!selected) return
        if (!keepScreenOn) {
            if (!finishingCapture) hint.text = "Test deliveries stay out of your practice stats"
            return
        }
        count.text = if (marked == 1) "1 delivery logged" else "$marked deliveries logged"
        if (finishingCapture) return
        hint.text = if (observing) "Tap as each ball reaches the batter. Automatic capture runs independently."
            else "Wait for the camera preview to be ready"
        primary.text = "Log delivery"
        primary.isEnabled = observing
        primary.alpha = if (observing) 1f else .55f
    }

    private fun choice(name: String) = button(name, false).apply {
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(4), dp(6), dp(4), dp(6))
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), rounded(0xff20453d.toInt(), 12).apply {
                setStroke(dp(1), 0xff94c46a.toInt())
            })
            addState(intArrayOf(), rounded(action, 12))
        }
        background = RippleDrawable(android.content.res.ColorStateList.valueOf(0x33888888), states, null)
    }

    private fun select(button: Button, selected: Boolean) {
        if (button.isSelected == selected) return
        button.isSelected = selected
        button.setTextColor(if (selected) lime else paper)
        button.text = button.text.toString().removeSuffix(" ✓") + if (selected) " ✓" else ""
    }

    private fun clipCount(n: Int) = if (n == 1) "1 clip" else "$n clips"

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.1f)
        }

    private fun button(value: String, prominent: Boolean) = Button(context).apply {
        text = value
        isAllCaps = false
        textSize = if (prominent) 19f else 15f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (prominent) ink else paper)
        minHeight = dp(if (prominent) 60 else 48)
        minimumHeight = minHeight
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33888888),
            rounded(if (prominent) lime else action, 14), null
        )
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
}
