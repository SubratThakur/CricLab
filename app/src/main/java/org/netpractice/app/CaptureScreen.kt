package org.netpractice.app

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The TextureView stays attached behind the cover so permission and surface creation can race. */
internal class CaptureScreen(activity: Activity) : LinearLayout(activity) {
    private val panel = Color.rgb(19, 40, 45)
    private val muted = Color.rgb(171, 194, 194)
    private val paper = Color.rgb(244, 249, 245)
    private val lime = Color.rgb(197, 250, 103)
    private val ink = Color.rgb(9, 23, 27)
    val preview = TextureView(activity).apply { isOpaque = false }
    val guideButton = button("Camera guide", false)
    val cameraSettings = button("Settings", false)
    val practiceMode = button("Nets",false)
    val verifyMode = button("Match verification",false)
    val fieldTestMode = button("Field test", false)
    private val purpose = LinearLayout(activity)
    val ballButton = button("Ball · Any", false)
    val fieldButton = button("Field", false)
    val wicketButton = button("Wicket", false)
    val guide = WicketGuide(preview)
    val batter = button("Batter", false)
    val training = button("Shot drills", false)
    val source = button("Bowler",false)
    val modeInfo = button("Info", false)
    val library = button("Home", false)
    val primary = button("Start session", true)
    val pause = button("Pause", false)
    val finish = button("Finish", false)
    val modeManual = button("Manual", false)
    val modeAutomatic = button("Automatic", false)
    val calibrate = button("Recalibrate", false)
    val boundary55 = button("55 m", false)
    val boundary70 = button("70 m", false)
    val boundary75 = button("75 m", false)
    val boundary85 = button("85 m", false)
    private val detectionStatus = label("Manual mode", 13, muted)
    private val boundaryLabel = label("Boundary distance", 13, muted)
    private val settings = LinearLayout(activity)
    private val options = LinearLayout(activity)
    private val modes = LinearLayout(activity)
    private val more = button("Session options",false)
    private var expanded = false
    private var setupBoundary = 75
    private var autoMode = true
    private var movementWarning = false
    private var finishingCapture = false
    private var startingSession = false

    private fun updateOptions() {
        val locked = !boundary55.isEnabled
        val running = keepScreenOn
        val caption = ballButton.text.toString().removePrefix("Ball · ")
        more.text = if (expanded) "Hide options  ▴" else
            if (running) "Options  ·  $caption  ▾" else "$caption  ·  $setupBoundary m  ·  Options  ▾"
        more.contentDescription = if (expanded) "Hide session options" else
            "Show session options, $caption, $setupBoundary metre boundary, camera settings"
        more.isSelected = expanded
        // Leave the batter controls and camera guide visible when setup options expand.
        headline.visibility = if (expanded && showSetup) GONE else VISIBLE
        prompt.visibility = if (expanded && showSetup) GONE else VISIBLE
        modes.visibility = if (!running || expanded) VISIBLE else GONE
        options.visibility = if (expanded) VISIBLE else GONE
        boundaryLabel.visibility = if (!locked && expanded) VISIBLE else GONE
        settings.visibility = if (expanded && (!locked || running && autoMode)) VISIBLE else GONE
    }
    private var verify = false
    private var showSetup = false
    private val title = label("CricLabs", 24, paper, true).apply {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        minHeight = dp(48)
    }
    private val badge = label("", 13, lime, true)
    private val headline = label("At the nets", 29, paper, true)
    private val prompt = label("", 16, muted)
    private val hint = label("", 14, muted)
    private val cover = LinearLayout(activity)
    private val row = LinearLayout(activity)
    private val count = label("", 16, lime, true).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    init {
        orientation = VERTICAL
        setBackgroundColor(ink)
        setPadding(dp(16), dp(8), dp(16), dp(12))
        val header = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(title, LayoutParams(0, -2, 1f))
        header.addView(fieldButton, LayoutParams(-2,-2).apply { marginEnd = dp(6) })
        header.addView(wicketButton, LayoutParams(-2,-2).apply { marginEnd = dp(8) })
        header.addView(library)
        header.addView(count, LayoutParams(0,-2,1f))
        addView(header, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val stage = FrameLayout(activity).apply { setBackgroundColor(Color.BLACK) }
        stage.addView(preview, FrameLayout.LayoutParams(-1, -1))
        stage.addView(guide, FrameLayout.LayoutParams(-1,-1))
        badge.apply {
            background = rounded(0xE609171B.toInt(), 16)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        stage.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(12), dp(12), dp(12), dp(12))
        })
        cover.apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16),dp(14),dp(16),dp(14))
        }

        val player = LinearLayout(activity)
        listOf(batter,training).forEach { control ->
            control.textSize = 14f
            control.setPadding(dp(6),dp(8),dp(6),dp(8))
            control.background = rounded(Color.rgb(30,61,64),12)
            player.addView(control,LayoutParams(0,-2,1f).apply { if (control === training) marginStart = dp(8) })
        }
        cover.addView(player,LayoutParams(-1,-2))
        cover.addView(headline, LayoutParams(-1,-2).apply { topMargin = dp(18) })
        cover.addView(prompt, LayoutParams(-1, -2).apply { topMargin = dp(6) })
        guideButton.setTextColor(lime)
        cover.addView(guideButton, LayoutParams(-1,-2).apply { topMargin = dp(12) })
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            background = rounded(panel, 24)
            addView(cover)
        }
        stage.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        stage.background = rounded(ink, 24)
        stage.clipToOutline = true
        addView(stage, LayoutParams(-1, 0, 1f))

        val detectionControls = LinearLayout(activity).apply { orientation = VERTICAL }

        modes.addView(modeManual, LayoutParams(0, -2, 1f))
        source.textSize = 14f
        source.setPadding(dp(2),0,dp(2),0)
        source.minWidth = 0
        source.minimumWidth = 0
        modes.addView(modeAutomatic, LayoutParams(0, -2, 1.4f).apply { marginStart = dp(8) })
        modes.addView(source,LayoutParams(0,-2,1.1f).apply { marginStart = dp(8) })
        listOf(practiceMode, verifyMode, fieldTestMode).forEach { control ->
            control.textSize = 14f
            control.minimumWidth = 0
            control.minWidth = 0
            control.setPadding(dp(4), dp(8), dp(4), dp(8))
            val weight = if (control === verifyMode) 1.6f else 1f
            purpose.addView(control, LayoutParams(0, -1, weight).apply {
                if (control !== practiceMode) marginStart = dp(6)
            })
        }
        detectionControls.addView(purpose,LayoutParams(-1,-2).apply { bottomMargin = dp(8) })
        modeInfo.contentDescription = "Capture mode info"
        modeInfo.minWidth = 0
        modeInfo.minimumWidth = 0
        modeInfo.setPadding(0,0,0,0)
        modes.addView(modeInfo, LayoutParams(dp(50),-2).apply { marginStart = dp(4) })
        detectionControls.addView(modes)
        more.setTextColor(lime)
        more.textSize = 14f
        more.setOnClickListener { expanded = !expanded; updateOptions() }
        detectionControls.addView(more, LayoutParams(-1,-2).apply { topMargin = dp(8) })

        options.addView(ballButton, LayoutParams(0,-2,1.6f))
        options.addView(cameraSettings,LayoutParams(0,-2,1f).apply { marginStart = dp(8) })
        detectionControls.addView(options, LayoutParams(-1,-2).apply { topMargin = dp(8) })
        detectionStatus.apply {
            minLines = 2
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
        }
        detectionControls.addView(detectionStatus, 0, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        detectionControls.addView(boundaryLabel.apply {
            gravity = Gravity.START
        }, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        listOf(modeManual, modeAutomatic, calibrate, boundary55, boundary70, boundary75, boundary85).forEach {
            it.minWidth = 0
            it.minimumWidth = 0
            it.textSize = 14f
            it.setPadding(dp(2), dp(4), dp(2), dp(4))
        }
        settings.gravity = Gravity.CENTER_VERTICAL
        settings.addView(calibrate, LayoutParams(0, -2, 2f))
        listOf(boundary55, boundary70, boundary75, boundary85).forEach { button ->
            settings.addView(button, LayoutParams(0, -2, 1f).apply { if (button !== boundary55) marginStart = dp(4) })
        }
        detectionControls.addView(settings, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // Keep the preview and main actions reachable at large system font scales.
        val panelScroll = object : ScrollView(activity) {
            override fun onMeasure(w: Int, h: Int) {
                val limit = (this@CaptureScreen.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) * (if (this@CaptureScreen.keepScreenOn) 44 else 52) / 100
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(minOf(limit, MeasureSpec.getSize(h)), MeasureSpec.AT_MOST))
            }
        }
        panelScroll.addView(detectionControls)
        addView(panelScroll, LayoutParams(-1,-2).apply { topMargin = dp(8) })

        hint.apply {
            setPadding(0, dp(12), 0, dp(12))
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(hint, LayoutParams(-1, -2))
        addView(primary, LayoutParams(-1, -2))
        row.addView(pause, LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(finish, LayoutParams(0, -2, 1f))
        addView(row, LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    fun purpose(match: Boolean, locked: Boolean, guest: Boolean) {
        if (!keepScreenOn) hint.text = if (guest) "Guest session · Excluded from your stats"
            else "Saved locally  ·  Analysis starts after Finish"
        verify = match
        batter.isEnabled = !locked
        modeInfo.visibility = if (keepScreenOn) GONE else VISIBLE
        purpose.visibility = if (locked) GONE else VISIBLE
        practiceMode.text = if (match) "Nets" else "Nets ✓"
        verifyMode.text = if (match) "Match verification ✓" else "Match verification"
        practiceMode.setTextColor(if (match) paper else lime)
        verifyMode.setTextColor(if (match) lime else paper)
        if (showSetup) headline.text = if (match) "Verify a match" else "At the nets"
    }

    /** Reflects the activity's detection state; controls never change capture state themselves. */
    fun configureDetection(automatic: Boolean, human: Boolean, target: String?, boundaryMeters: Int, stanceStatus: String, audioStatus: String, calibrationEnabled: Boolean) {
        source.visibility = if (automatic && !keepScreenOn) VISIBLE else GONE
        source.text = if (human) "Bowler ▾" else "Machine ▾"
        training.text = if (target == null) "Shot drills" else "Edit drill"
        modeManual.isSelected = !automatic
        modeAutomatic.isSelected = automatic
        modeManual.text = if (automatic) "Manual" else "Manual ✓"
        modeAutomatic.text = if (automatic) "Automatic ✓" else "Automatic"
        modeManual.setTextColor(if (!automatic) lime else paper)
        modeAutomatic.setTextColor(if (automatic) lime else paper)
        if (showSetup) {
            headline.text = target ?: if (verify) "Verify a match" else "At the nets"
            prompt.text = when {
                target != null -> "Practise this shot. Label your deliveries after Finish."
                verify -> "Record the match first. Verify each result and shot after Finish."
                !automatic -> "Start before each delivery and stop after your follow-through."
                human -> "Keep the batter in view. Mark the wicket to focus on the crease."
                else -> "Hold your stance, then play three machine trial balls."
            }
        }
        detectionStatus.visibility = if (automatic && keepScreenOn) VISIBLE else GONE
        detectionStatus.minLines = 2
        detectionStatus.text = listOf(stanceStatus,audioStatus).filter { it.isNotBlank() }.joinToString("\n")
        detectionStatus.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        setupBoundary = boundaryMeters
        autoMode = automatic
        val locked = !boundary55.isEnabled
        boundaryLabel.text = if (locked) "Session boundary · $boundaryMeters m" else "Boundary distance"
        updateOptions()
        calibrate.visibility = if (automatic && keepScreenOn) VISIBLE else GONE
        calibrate.isEnabled = calibrationEnabled
        calibrate.alpha = if (calibrationEnabled) 1f else .55f
        listOf(55 to boundary55, 70 to boundary70, 75 to boundary75, 85 to boundary85).forEach { (meters, button) ->
            button.visibility = if (locked) GONE else VISIBLE
            button.isSelected = meters == boundaryMeters
            button.setTextColor(if (button.isSelected) lime else paper)
            button.text = if (meters == boundaryMeters) "$meters m ✓" else "$meters m"
            button.contentDescription = "Boundary $meters metres${if (meters == boundaryMeters) ", selected" else ""}"
        }
    }

    fun idle(inSession: Boolean, saved: Int, notice: String?, permissionSettings: Boolean, draining: Boolean) {
        title.visibility = VISIBLE
        fieldButton.visibility = VISIBLE
        cameraSettings.isEnabled = true
        fieldButton.isEnabled = true
        ballButton.isEnabled = true
        wicketButton.visibility = GONE
        if (keepScreenOn) expanded = false
        keepScreenOn = false
        movementWarning = false
        finishingCapture = draining
        startingSession = !inSession && !permissionSettings
        showSetup = !inSession && notice == null
        (cover.parent as View).visibility = VISIBLE
        badge.visibility = GONE
        count.visibility = GONE
        library.visibility = VISIBLE
        headline.text = if (inSession) "Session paused" else "At the nets"
        prompt.text = notice ?: if (inSession) {
            "${clipCount(saved)} saved. Finish to analyse, or resume and recheck the wicket if the phone moved."
        } else ""
        hint.text = if (draining) "Finishing clip saves…" else "Saved locally  ·  Analysis starts after Finish"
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

    fun live(message: String, ready: Boolean, canMark: Boolean, saved: Int, pending: Int, stopping: Boolean, automatic: Boolean, recording: Boolean, target: String?) {
        title.visibility = GONE
        fieldButton.visibility = VISIBLE
        fieldButton.isEnabled = !stopping && !recording
        ballButton.isEnabled = !stopping && !recording
        cameraSettings.isEnabled = !recording
        wicketButton.visibility = VISIBLE
        wicketButton.text = if (guide.wicket == null) "Wicket" else "Re-align"
        wicketButton.isEnabled = ready && !stopping && pending == 0
        if (!keepScreenOn) expanded = false
        keepScreenOn = true
        movementWarning = false
        finishingCapture = stopping
        startingSession = false
        showSetup = false
        (cover.parent as View).visibility = GONE
        badge.visibility = VISIBLE
        library.visibility = GONE
        count.visibility = VISIBLE
        count.text = (if (verify) "Match · " else "") + "${clipCount(saved)} saved"
        badge.text = if (stopping) "Finishing clips…" else message
        hint.text = when {
            recording -> "Recording · Stop after your follow-through"
            pending > 0 -> "Saving $pending  ·  Keep the camera open"
            !ready -> "Buffering video · Wait for Ready"
            target != null -> "Play a $target · Label after Finish"
            automatic -> "Missed ball? Tap Mark ball or press a volume key"
            else -> "Tap Start ball before each delivery"
        }
        primary.text = when {
            stopping -> "Finishing…"
            recording -> "Stop ball"
            automatic -> "Mark ball"
            else -> "Start ball"
        }
        primary.isEnabled = !stopping && (recording || ready && if (automatic) canMark else pending == 0)
        if (recording) badge.text = "● REC  ·  " + (target ?: "Ball ${saved + 1}")
        else if (target != null && !stopping) badge.text = "$target  ·  $message"
        primary.alpha = if (primary.isEnabled) 1f else .55f
        row.visibility = VISIBLE
        pause.visibility = VISIBLE
        for (button in listOf(pause, finish)) {
            button.isEnabled = !stopping
            button.alpha = if (stopping) .55f else 1f
        }
    }

    fun warnMovement(pending: Int) {
        movementWarning = true
        hint.text = if (pending > 0) "Waiting for the clip to save" else "Mark the wicket again or confirm the view is unchanged."
        primary.text = "View unchanged · Resume"
        primary.isEnabled = pending == 0
        wicketButton.text = "Re-align"
    }

    fun configureFieldTest(selected: Boolean, locked: Boolean, observing: Boolean, marked: Int) {
        fieldTestMode.isSelected = selected
        fieldTestMode.setTextColor(if (selected) lime else paper)
        fieldTestMode.text = if (selected) "Field test ✓" else "Field test"
        modeManual.visibility = if (selected) GONE else VISIBLE
        if (startingSession) primary.text = if (selected) "Start field test" else "Start session"
        if (!selected) return
        practiceMode.text = "Nets"
        practiceMode.setTextColor(paper)
        modeInfo.visibility = GONE
        if (!keepScreenOn) {
            if (!finishingCapture) hint.text = "Test data stays on this device until you export a report"
            if (showSetup && !locked) {
                headline.text = "Test automatic capture"
                prompt.text = "After setup, ask an observer to tap Log delivery or press a volume key as each ball reaches the batter. Allow 3 seconds between balls."
            }
            return
        }
        count.text = if (marked == 1) "1 delivery logged" else "$marked deliveries logged"
        if (movementWarning || finishingCapture) return
        hint.text = if (observing) "Tap as each ball reaches the batter. Automatic capture runs independently."
            else "Wait for the camera preview to be ready"
        primary.text = "Log delivery"
        primary.isEnabled = observing
        primary.alpha = if (observing) 1f else .55f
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
            rounded(if (prominent) lime else panel, 16), null
        )
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
}
