package org.netpractice.app

import android.Manifest
import org.netpractice.app.DiagnosticEvent.*
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.TextureView
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.Toast
import java.io.File
import java.io.IOException

class MainActivity : Activity(), TextureView.SurfaceTextureListener {
    private lateinit var root: FrameLayout
    private lateinit var capture: CaptureScreen
    private lateinit var store: SessionStore
    private val preferences by lazy { getSharedPreferences("camera", MODE_PRIVATE) }
    private val highlights by lazy { Highlights(this) }
    private val reports by lazy { FieldTestExport(this, store) }
    private var testing = false
    private var test: FieldTestCapture? = null
    private var finishingTest = false
    private var verify = false
    private lateinit var matchReview: MatchReview
    private lateinit var monitor: MountMonitor
    private val protection = DeliveryProtection()
    private fun protectDelivery() = protection.protect(android.os.SystemClock.elapsedRealtime())
    private fun holdingView() = protection.active(android.os.SystemClock.elapsedRealtime(), recording || pending > 0)
    private var alignment: AutoWicket? = null
    private data class OwnerSetup(val hand: BattingHand, val boundary: Int, val field: List<FieldPosition>,
                                  val profile: BallProfile?, val human: Boolean)
    private var beforeRepeat: OwnerSetup? = null
    private var repeatedCamera: RepeatSetup? = null
    private val captureFps get() = repeatedCamera?.fps ?: preferences.getInt("fps",30)
    private val monitorEnabled get() = repeatedCamera?.motion ?: preferences.getBoolean("motion",true)
    private var missed = 0
    private var review: ReviewScreen? = null
    private var camera: RollingCamera? = null
    private var automatic = true
    private var humanBowler = true
    private var recording = false
    private var hand = BattingHand.RIGHT
    private var guest = false
    private var ownerField: List<FieldPosition>? = null
    private var boundaryMeters = NEW_BOUNDARY_METERS
    private var field = defaultField(boundaryMeters)
    private var revision = 1
    private var profile: BallProfile? = null
    private var wicketDialog: android.app.Dialog? = null
    private var detection: DeliveryMonitor? = null
    private var gate = DeliveryGate()
    private var stanceText = ""
    private var audioText = ""
    private var session: File? = null
    private var foreground = false
    private var startRequested = false
    private var waitingForPermission = false
    private var settingsNeeded = false
    private var micSettingsNeeded = false
    private var ready = false
    private val savedClips = mutableSetOf<File>()
    private val inFlight = mutableSetOf<File>()
    private val saved get() = savedClips.size
    private val pending get() = inFlight.size
    private val clipMarks = mutableMapOf<File, DeliveryGate.Mark>()
    private var status = ""
    private var pauseNotice: String? = null
    private var stopAction: Stop? = null
    private enum class Stop { PAUSE, FINISH }

    private var trace: DiagnosticLog? = null
    private var saveFullVideo = false
    private var fullVideoState = ""
    private val setupEvents = mutableListOf<Pair<Long, String>>()

    private fun action(name: String) {
        val log = trace
        if (log != null) log.log(UI_ACTION, name)
        else if (review == null) {
            if (setupEvents.size == 40) setupEvents.removeAt(0)
            setupEvents.add(System.nanoTime() to name)
        }
    }

    private fun recordSetup() {
        trace?.log(MODE_CHANGED, if (automatic) "Automatic" else "Manual")
        trace?.log(CAMERA_STATUS, "$captureFps fps " + if (humanBowler) "Bowler" else "Machine")
        trace?.log(UI_ACTION, "Field $revision")
        trace?.log(UI_ACTION, "Ball " + (profile?.let { "${it.type.name} ${it.color.name}" } ?: "Any"))
    }

    private fun videoChoice(startAfter: Boolean) {
        capture.fullVideo.isChecked = false
        android.app.AlertDialog.Builder(this)
            .setTitle("Keep the full session video?")
            .setMessage("Save silent video even between balls, plus a timestamped capture log. Pause, Finish or leaving CricLabs stops recording. Video uses extra storage and stays on this phone until you delete it.\n\nOnly record with everyone’s permission. An adult should set this up for children. " +
                if (guest) "This choice applies to this guest session." else "This choice is remembered for your sessions. Change it before starting.")
            .setPositiveButton("Save full video") { _, _ ->
                capture.fullVideo.isChecked = true
                if (!guest) preferences.edit().putBoolean("fullVideo", true).apply()
                if (startAfter) requestAccess()
            }
            .setNegativeButton("Clips only") { _, _ ->
                if (!guest) preferences.edit().putBoolean("fullVideo", false).apply()
                if (startAfter) requestAccess()
            }
            .show()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        VisionQueue.assets = applicationContext.assets
        root = FrameLayout(this)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { view, insets ->
                val edges = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
                insets
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { back() }
        }
        store = SessionStore(File(noBackupFilesDir, "practice"))
        capture = CaptureScreen(this)
        capture.onOption = ::action
        capture.fullVideo.setOnClickListener {
            if (capture.fullVideo.isChecked) videoChoice(false)
            else if (!guest) preferences.edit().putBoolean("fullVideo", false).apply()
        }
        restoreBatter()
        capture.preview.surfaceTextureListener = this
        matchReview = MatchReview(this,store)
        monitor = MountMonitor(capture.preview, { holdingView() || wicketDialog?.isShowing == true }) {
            if (camera != null && alignment != null && monitorEnabled && stopAction == null) {
                trace?.log(CAMERA_MOVED)
                clearAlignment()
                monitor.reset()
                monitor.start()
                alignment?.start(resetZoom = true)
            }
        }
        capture.guideButton.setOnClickListener { action("Camera help"); cameraGuide(this) }
        capture.cameraSettings.setOnClickListener { action("Camera settings"); configureCamera(false) }
        capture.practiceMode.setOnClickListener { purpose(false, false) }
        capture.verifyMode.setOnClickListener { purpose(true, false) }
        capture.fieldTestMode.setOnClickListener { purpose(false, true) }
        capture.ballButton.setOnClickListener {
            chooseBall(this, profile) { selected ->
                val changed = selected != profile
                profile = selected
                action("Ball " + (selected?.let { "${it.type.name} ${it.color.name}" } ?: "Any"))
                if (!guest) beforeRepeat = beforeRepeat?.copy(profile = selected)
                if (!guest) preferences.edit().putString("ball", selected?.let { "${it.type}:${it.color}" } ?: "ANY").apply()
                capture.ballButton.text = "Ball · " + (selected?.label ?: "Any")
                renderDetection()
                if (changed && automatic && camera != null) calibrate()
            }
        }
        capture.fieldButton.setOnClickListener {
            action("Field editor opened")
            val active = session
            if (active == null) {
                chooseField(this, boundaryMeters, field, hand) { useField(it) }
            } else {
                editField(this, boundaryMeters, field, hand) { updated ->
                    if (session != active) return@editField
                    val next = store.changeLiveField(active, updated)
                    if (next == null) {
                        Toast.makeText(this, "Field could not be saved.", Toast.LENGTH_LONG).show()
                        return@editField
                    }
                    revision = next
                    action("Field $revision")
                    useField(updated)
                    Toast.makeText(this, "Field updated for the next delivery.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        capture.refit.setOnClickListener {
            if (!ready || camera == null || alignment?.adjusting == true || stopAction != null) return@setOnClickListener
            if (holdingView()) {
                Toast.makeText(this, "Wait for this delivery to finish before refitting.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            capture.closeOptions()
            action("Refit camera")
            clearAlignment()
            monitor.reset()
            alignment?.start(resetZoom = true)
        }
        capture.wicketButton.setOnClickListener {
            val dir = session ?: return@setOnClickListener
            if (camera == null || !ready || recording || pending > 0 || stopAction != null || wicketDialog?.isShowing == true) return@setOnClickListener
            if (alignment?.adjusting == true) return@setOnClickListener
            alignment?.cancel()
            trace?.log(WICKET_OPEN)
            wicketDialog = editWicket(this, capture.preview) { guide ->
                if (session != dir || recording) return@editWicket false
                saveAlignment(guide).also { ok ->
                    if (ok) {
                        val owner = alignment
                        capture.preview.post {
                            if (owner === alignment && session == dir) owner?.fitManual(guide)
                        }
                        Toast.makeText(this, "Wicket aligned for the next delivery.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            if (wicketDialog == null) Toast.makeText(this, "Wait for the preview and try again.", Toast.LENGTH_SHORT).show()
        }
        capture.library.setOnClickListener { showLibrary() }
        fun selectSource(human: Boolean) {
            if (camera != null || (testing && session != null)) return
            humanBowler = human
            action(if (human) "Bowler" else "Machine")
            idle()
        }
        capture.sourceBowler.setOnClickListener { selectSource(true) }
        capture.sourceMachine.setOnClickListener { selectSource(false) }
        capture.modeManual.setOnClickListener { useManual() }
        capture.modeAutomatic.setOnClickListener {
            action("Automatic")
            automatic = true
            renderDetection()
        }
        capture.calibrate.setOnClickListener { action("Recalibrate"); calibrate() }
        listOf(55 to capture.boundary55, 70 to capture.boundary70, 75 to capture.boundary75, 85 to capture.boundary85)
            .forEach { (meters, button) ->
                button.setOnClickListener {
                    if (meters != boundaryMeters) {
                        field = fieldForBoundary(field, boundaryMeters, meters)
                    }
                    boundaryMeters = meters
                    if (!guest) preferences.edit().putInt("boundary",meters).apply()
                    renderDetection()
                }
            }
        capture.primary.setOnClickListener {
            if (camera == null) action(if (session == null) "Start session" else "Resume tapped")
            when {
                camera != null -> captureBall()
                settingsNeeded || needsTestMicSettings() -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)))
                session == null && !verify && !testing -> {
                    chooseField(this, boundaryMeters, field, hand, startNets = true) { selected ->
                        useField(selected)
                        requestAccess()
                    }
                }
                else -> requestAccess()
            }
        }
        capture.recovery.setOnClickListener { recoverDelivery() }
        capture.pause.setOnClickListener { action("Pause tapped"); stop(Stop.PAUSE) }
        capture.finish.setOnClickListener { action("Finish tapped"); stop(Stop.FINISH) }
        setContentView(root)
        capture.batter.setOnClickListener { chooseBatter(false) }
        capture.modeInfo.setOnClickListener {
            action("Capture help")
            if (testing) {
                android.app.AlertDialog.Builder(this).setTitle("Test automatic capture")
                    .setMessage("Keep the full batter in view. Wicket marking is optional. For a machine, finish the three practice balls first.\n\nAsk an observer to tap Log delivery or press a volume key once as each ball reaches the batter. Leave at least three seconds between balls. Taps only log the time. They never start recordings.\n\nFinish and open Field test report. Label the shots, check misses and export the CSV. Tests stay out of your practice totals.")
                    .setPositiveButton("Got it", null).show()
                return@setOnClickListener
            }
            android.app.AlertDialog.Builder(this).setTitle("How to capture a ball")
                .setMessage("Automatic · Bowler or throwdowns\nHold your normal stance with your hands and whole body in view. The camera can record even when the stumps are hidden. Close deliveries get shorter clips to separate the swings. Wait for Ready and hold your stance so the first clip has enough lead-in. Small movements can be missed and practice swings can trigger a clip. Tap Mark ball or press a volume key as backup.\n\nAutomatic · Bowling machine\nChoose Machine, allow the microphone, hold your stance and play three trial balls. The app listens for the machine click and impact. Audio stays in memory.\n\nManual\nTap Start ball before delivery and Stop ball after the follow-through. Keep the shot near the middle of the clip for analysis. Volume keys also work.")
                .setPositiveButton("Got it", null).show()
        }
        capture.cameraSettings.contentDescription = "Settings · ${preferences.getInt("fps",30)} fps"
        try {
            store.initialize()
            idle()
        } catch (_: IOException) {
            idle("Cannot access local storage. Free up space and try again.")
        }
        showLibrary(recover = true)
        welcome()
    }

    private fun welcome() {
        val first = !preferences.contains("hand")
        val screen = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(0xff09171b.toInt())
            isClickable = true
        }
        val size = (resources.displayMetrics.density * 88).toInt()
        val logo = android.widget.ImageView(this).apply { setImageResource(applicationInfo.icon) }
        screen.addView(logo, size, size)
        screen.addView(android.widget.TextView(this).apply {
            text = "CricLabs"
            gravity = android.view.Gravity.CENTER
            textSize = 28f
            setTextColor(0xffd5ff68.toInt())
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, size / 5, 0, 0)
        })
        fun finishWelcome() {
            if (screen.parent !== root || isDestroyed || isFinishing) return
            root.removeView(screen)
            if (first && !preferences.contains("hand")) chooseBatter(true)
            else if (!preferences.contains("fps")) configureCamera(true)
        }
        root.addView(screen, android.widget.FrameLayout.LayoutParams(-1, -1))
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            logo.rotation = -50f
            logo.translationY = size * .45f
            logo.animate().rotation(0f).translationY(0f).setDuration(420).withEndAction {
                screen.animate().alpha(0f).setDuration(180).withEndAction { finishWelcome() }.start()
            }.start()
        } else screen.post { finishWelcome() }
    }

    private fun useField(selected: List<FieldPosition>) {
        field = selected.toList()
        renderDetection()
    }

    private fun purpose(match: Boolean, fieldTest: Boolean) {
        if (session != null) return
        action(if (fieldTest) "Field test" else if (match) "Match verification" else "Nets")
        testing = fieldTest
        verify = match
        if (testing) automatic = true
        idle()
    }

    private fun restoreBatter() {
        guest = false
        capture.fullVideo.isChecked = preferences.getBoolean("fullVideo", false)
        hand = BattingHand.entries.firstOrNull { it.name == preferences.getString("hand",null) } ?: BattingHand.RIGHT
        boundaryMeters = preferences.getInt("boundary", NEW_BOUNDARY_METERS).takeIf { it in boundaries } ?: NEW_BOUNDARY_METERS
        field = ownerField ?: defaultField(boundaryMeters)
        ownerField = null
        val ball = preferences.getString("ball",null)
        profile = when (ball) {
            null -> BallProfile(BallType.LEATHER, BallColor.WHITE)
            "ANY" -> null
            else -> runCatching {
                BallProfile(BallType.valueOf(ball.substringBefore(':')), BallColor.valueOf(ball.substringAfter(':')))
            }.getOrDefault(BallProfile(BallType.LEATHER, BallColor.WHITE))
        }
        capture.ballButton.text = "Ball · " + (profile?.label ?: "Any")
    }

    private fun chooseBatter(first: Boolean) {
        val items = if (first) arrayOf("Right-handed","Left-handed") else
            arrayOf("Me · Right-handed","Me · Left-handed","Guest · Right-handed","Guest · Left-handed")
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle(if (first) "How do you bat?" else "Who’s batting?")
            .setSingleChoiceItems(items, if (first) -1 else hand.ordinal + (if (guest) 2 else 0)) { dialog, choice ->
                if (choice >= 2 && !guest) ownerField = field
                if (choice < 2 && guest) restoreBatter()
                if (choice >= 2 && !guest) capture.fullVideo.isChecked = false
                guest = choice >= 2
                hand = BattingHand.entries[choice % 2]
                if (!guest) preferences.edit().putString("hand",hand.name).apply()
                dialog.dismiss()
                renderDetection()
                if (first) review?.refreshLibrary()
                if (first && !preferences.contains("fps")) configureCamera(true)
            }
        if (!first) builder.setNegativeButton("Cancel", null)
        builder.setCancelable(!first).show()
    }

    private fun configureCamera(first: Boolean) {
        cameraSetup(this,store,first,camera != null, repeatedCamera?.fps ?: preferences.getInt("fps",0),monitorEnabled) { fps, enabled ->
            repeatedCamera = null
            preferences.edit().putInt("fps",fps).putBoolean("motion",enabled).apply()
            if (!enabled) { monitor.stop(); monitor.reset() }
            else if (alignment?.adjusting == false) monitor.start()
            capture.cameraSettings.contentDescription = "Settings · $fps fps"
        }
    }

    private fun hasCameraPermission() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun hasMicPermission() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun needsTestMicSettings() =
        testing && !humanBowler && micSettingsNeeded && !hasMicPermission()

    private fun requestAccess() {
        if (session == null && !guest && !preferences.contains("fullVideo")) {
            videoChoice(true)
            return
        }
        val missing = mutableListOf<String>()
        if (!hasCameraPermission()) missing.add(Manifest.permission.CAMERA)
        if (automatic && !humanBowler && !hasMicPermission()) missing.add(Manifest.permission.RECORD_AUDIO)
        if (missing.isEmpty()) return requestStart()
        waitingForPermission = true
        requestPermissions(missing.toTypedArray(), CAPTURE_PERMISSION)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != CAPTURE_PERMISSION) return
        waitingForPermission = false
        if (hasCameraPermission()) {
            if (automatic && !humanBowler && !hasMicPermission()) {
                if (testing) {
                    micSettingsNeeded = !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
                    idle(if (session == null) "Machine tests need microphone access. Allow it in Settings or choose Bowler."
                         else "Allow microphone access in Settings to resume this machine test.")
                    return
                }
                useManual("Microphone access denied. Use Start ball and Stop ball.")
            }
            requestStart()
        } else {
            action("Camera permission denied")
            settingsNeeded = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
            idle("Allow camera access to record silent clips. You can still review saved sessions.")
        }
    }

    private fun requestStart() {
        startRequested = true
        startIfPossible()
    }

    private fun startIfPossible() {
        if (finishingTest || !startRequested || !foreground || !capture.preview.isAvailable ||
            review != null || camera != null || pending > 0) return
        startRequested = false
        if (!hasCameraPermission()) {
            idle("Camera access is required to start.")
            return
        }
        try {
            store.initialize()
            if (!store.hasRoom()) {
                idle(LOW_SPACE)
                return
            }
            if (session == null) {
                monitor.reset()
                missed = 0
                // Reuse guest isolation so experimental captures cannot affect learning or totals.
                val dir = store.newSession(boundaryMeters, field, verify, hand, guest || testing)
                if (testing) {
                    val log = FieldTestStore.open(dir, "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}",
                        preferences.getInt("fps", 30), if (humanBowler) "Bowler" else "Machine")
                    test = FieldTestCapture(log) {
                        if (session == dir && !isDestroyed) {
                            Toast.makeText(this, "Test log could not be saved. Results may be incomplete.", Toast.LENGTH_LONG).show()
                            if (camera != null && stopAction == null) stop(Stop.PAUSE)
                        }
                    }
                }
                session = dir
                store.activeSession = dir
                saveFullVideo = capture.fullVideo.isChecked
                trace = DiagnosticLog(dir).also { log ->
                    setupEvents.forEach { (time, text) -> log.log(UI_ACTION, text, time) }
                    setupEvents.clear()
                    log.log(SESSION_STARTED, if (saveFullVideo) "Full video" else "Clips only")
                }
                revision = 1
            } else {
                trace?.log(SESSION_RESUMED)
                val savedSettings = store.liveSettings(checkNotNull(session)) ?: throw IOException()
                field = savedSettings.field
                revision = savedSettings.revisions.keys.maxOrNull() ?: 1
            }
            monitor.reset()
            clearAlignment()
        } catch (_: IOException) {
            idle("Could not create a session. Check available storage and try again.")
            return
        }
        VisionQueue.prioritizeCapture(store)
        pauseNotice = null
        ready = false
        gate = DeliveryGate()
        stanceText = "Waiting for preview"
        audioText = "Mic off"
        status = "Opening camera…"
        recordSetup()
        val callbacks = CameraCallbacks(trace)
        val full = if (saveFullVideo) File(checkNotNull(session).diagnostics,
            "${System.currentTimeMillis()}-${System.nanoTime()}.mp4") else null
        fullVideoState = if (full == null) "Clips only" else "Starting full video…"
        val device = RollingCamera(this, capture.preview, callbacks, captureFps, full)
        callbacks.owner = device
        camera = device
        render()
        device.start()
    }

    // Completed writes from a previous camera may arrive after pause or after a new session starts.
    private inner class CameraCallbacks(private val log: DiagnosticLog?) : RollingCamera.Listener {
        override fun onDiagnostic(file: File, state: String, startNanos: Long, durationUs: Long, detail: String) {
            if (state == "started") log?.log(VIDEO_STARTED, file.name, startNanos)
            else {
                log?.log(if (state == "saved") VIDEO_SAVED else VIDEO_FAILED, detail.ifBlank { file.name })
                if (!isDestroyed && !isFinishing && session == null) {
                    DiagnosticLog.flush { runOnUiThread { if (!isDestroyed && session == null) review?.refreshLibrary() } }
                }
            }
            if (owner !== camera || isDestroyed) return
            fullVideoState = if (state == "started") "● REC  ·  Full video" else "Full video stopped · Clips only"
            capture.videoState(fullVideoState)
            if (detail.isNotEmpty()) Toast.makeText(this@MainActivity, detail, Toast.LENGTH_LONG).show()
        }
        lateinit var owner: RollingCamera
        private var wasReady = false
        override fun onStability(detail: String) {
            if (owner === camera) log?.log(CAMERA_STATUS, detail)
        }
        override fun onPreviewReady() {
            if (owner !== camera || !foreground || stopAction != null || alignment != null) return
            alignment = AutoWicket(capture, owner,
                mayZoom = { owner === camera && foreground && !holdingView() && !monitor.settling && stopAction == null && wicketDialog?.isShowing != true },
                onZoom = { active ->
                    monitor.stop()
                    monitor.reset()
                    detection?.framing(active, if (active) null else capture.guide.wicket)
                    if (!active && monitorEnabled) monitor.start()
                    if (!active && automatic && detection == null) calibrate()
                    render()
                },
                save = ::saveAlignment,
                log = ::action)
            if (monitorEnabled) monitor.start()
            alignment?.start()
        }
        override fun onStatus(message: String, ready: Boolean) {
            if (owner !== camera) return
            if (status != message && !ready) log?.log(CAMERA_STATUS, message.safeStatus())
            status = message
            if (ready && !wasReady) log?.log(CAPTURE_STARTED, message.safeStatus())
            this@MainActivity.ready = ready
            if (ready && !wasReady && stopAction == null) {
                wasReady = true
                if (!guest && !testing && !verify) saveSetup()
                onPreviewReady()
            }
            if (ready && automatic && detection == null && stopAction == null && alignment?.adjusting != true) calibrate()
            render()
        }
        override fun onSaved(file: File) {
            log?.log(CLIP_SAVED)
            recordSave(file, true)
            queueAnalysis(file, prompt = true)
            clipMarks.remove(file)
            if (file.parentFile == session) savedClips.add(file)
            completed(file)
        }
        override fun onSaveFailed(file: File, message: String) {
            log?.log(PROCESSING_FAILED, message.safeStatus())
            recordSave(file, false)
            val mark = clipMarks.remove(file)
            if (owner === camera) {
                if (mark != null) gate.release(mark) else recording = false
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            } else if (file.parentFile == session && pauseNotice == null) {
                pauseNotice = message
            }
            completed(file)
        }
        override fun onError(message: String) {
            log?.log(CAPTURE_START_FAILED, message.safeStatus())
            if (owner === camera) disconnect(message)
        }
        private fun recordSave(file: File, success: Boolean) {
            val now = System.nanoTime()
            if (file.parentFile == session) test?.log { finished(file, now, success) }
        }

        private fun completed(file: File) {
            if (!inFlight.remove(file)) return
            if (isDestroyed) return
            val action = stopAction
            when {
                pending == 0 && action != null -> stop(action)
                owner === camera -> render()
                review == null && file.parentFile == session -> idle(pauseNotice)
            }
        }
    }

    private fun String.safeStatus() = replace(Regex("[^a-zA-Z0-9._-]+"), " ").trim().take(100)

    private fun clearAlignment() {
        val dir = session ?: return
        if (WicketHistory.read(dir) != null) {
            try { WicketHistory.save(dir, null) }
            catch (_: IOException) { action("Wicket reset failed") }
        }
        capture.guide.wicket = null
        detection?.align(null)
    }

    private fun saveAlignment(guide: Wicket, since: Long = System.currentTimeMillis()): Boolean {
        val dir = session ?: return false
        if (!foreground || camera == null || stopAction != null) return false
        try { WicketHistory.save(dir, guide, since) }
        catch (_: IOException) {
            Toast.makeText(this, "Could not save the wicket guide.", Toast.LENGTH_SHORT).show()
            return false
        }
        trace?.log(WICKET_SAVED)
        capture.guide.wicket = guide
        detection?.align(guide)
        monitor.reset()
        render()
        return true
    }

    private fun calibrate() {
        if (!foreground || camera == null || !ready || stopAction != null || !automatic) return
        if (!humanBowler && !hasMicPermission()) return useManual("Microphone unavailable. Use Start ball and Stop ball.")
        closeDetection()
        trace?.log(CALIBRATION, if (humanBowler) "Batting stance" else "Machine trials")
        stanceText = "Preparing"
        audioText = if (humanBowler) "Watching for a stance" else "Mic starts after stance setup"
        trace?.log(STANCE_NOT_SEEN, "Waiting for guard")
        detection = DeliveryMonitor(capture.preview, gate, { stance, audio ->
            if (stance != stanceText) trace?.log(STANCE_HINT, stance.safeStatus())
            if (audio != audioText && !humanBowler && audio.startsWith("Play"))
                trace?.log(MIC_TRIAL, audio.safeStatus())
            stanceText = stance
            audioText = audio
            renderDetection()
        }, { message -> useManual(message) }, { release, hit -> markBall(release, hit) }, humanBowler, capture.guide.wicket, trace, ::protectDelivery)
        detection?.start()
        renderDetection()
    }

    private fun closeDetection() {
        detection?.close()
        detection = null
    }

    private fun useManual(message: String? = null) {
        if (message != null && !humanBowler) trace?.log(MIC_UNAVAILABLE, message.safeStatus())
        action(message?.safeStatus() ?: "Manual")
        if (testing) {
            if (camera != null) stop(Stop.PAUSE)
            Toast.makeText(this, "Test paused. Automatic detection is unavailable. Check permissions and resume.", Toast.LENGTH_LONG).show()
            return
        }
        automatic = false
        trace?.log(MODE_CHANGED, "Manual")
        closeDetection()
        if (camera == null) renderDetection() else render()
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun captureBall() {
        if (alignment?.adjusting == true) return
        if (testing) {
            if (ready && camera != null && stopAction == null && !finishingTest && wicketDialog?.isShowing != true) {
                protectDelivery()
                action("Observer marked delivery")
                test?.observe(System.nanoTime())
                renderDetection()
            }
            return
        }
        if (automatic) return markBall()
        if (recording) return stopBall()
        val device = camera ?: return
        val dir = session ?: return
        if (!ready || pending != 0 || stopAction != null || wicketDialog?.isShowing == true) return
        if (!store.hasRoom()) {
            trace?.log(CANDIDATE_SKIPPED, "Low storage")
            Toast.makeText(this,LOW_SPACE,Toast.LENGTH_LONG).show()
            return
        }
        val clip = store.nextClip(dir, profile = profile, revision = revision)
        val file = File(dir, clip.nameWithoutExtension + "-manual.mp4")
        inFlight.add(file)
        trace?.log(MANUAL_START)
        recording = true
        render()
        device.startBall(file)
    }

    private fun stopBall() {
        if (!recording) return
        protectDelivery()
        trace?.log(MANUAL_STOP)
        recording = false
        camera?.stopBall()
        render()
    }

    private fun markBall(release: Long? = null, hit: Long? = null) {
        val device = camera ?: return
        val dir = session ?: return
        if (release == null && hit == null) trace?.log(MARK_TAPPED)
        if (!automatic || !foreground || alignment?.adjusting == true || wicketDialog?.isShowing == true || stopAction != null) {
            trace?.log(CANDIDATE_SKIPPED, "Capture paused or aligning wicket")
            return
        }
        if (!ready || pending >= MAX_PENDING_CLIPS) {
            trace?.log(CANDIDATE_SKIPPED, if (ready) "Save queue full" else "Camera warming up")
            if (release == null) Toast.makeText(this,
                if (ready) "Three clips are saving. Try again in a moment." else "Wait for the camera buffer to get ready.",
                Toast.LENGTH_SHORT).show()
            return
        }
        val now = System.nanoTime()
        // Without a detected impact, center on expected arrival using the trial balls.
        val event = hit ?: release?.let { it + (detection?.travelNanos ?: 0L) } ?: now
        val lagMs = (now - event) / NANOS_PER_MS
        if (hit != null && release != null) trace?.log(IMPACT_DETECTED, nanos = hit)
        if (lagMs > MAX_MARK_LAG_MS) {
            trace?.log(CANDIDATE_SKIPPED, "Buffer expired")
            return
        }
        val mark = gate.reserve(now, event, release) ?: run {
            trace?.log(CANDIDATE_SKIPPED, if (release != null && !gate.inStanceAt(release)) "Stance not ready" else "Duplicate mark")
            if (release == null) Toast.makeText(this, "This ball is already marked.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!store.hasRoom()) {
            gate.release(mark)
            trace?.log(CANDIDATE_SKIPPED, "Low storage")
            Toast.makeText(this, "Clip not saved. $LOW_SPACE", Toast.LENGTH_LONG).show()
            stop(Stop.PAUSE)
            return
        }
        val swing = humanBowler && release != null
        val machine = release != null && !swing
        val delayMs = if (!humanBowler && release != null && hit != null) {
            ((hit - release) / NANOS_PER_MS).toInt().takeIf { it > 0 }
        } else null
        val clip = store.nextClip(dir, machine, delayMs, profile, revision)
        val file = when {
            swing -> File(dir, clip.nameWithoutExtension + "-swing.mp4")
            release == null && hit != null -> File(dir, clip.nameWithoutExtension + "-recovered.mp4")
            else -> clip
        }
        test?.log { started(file, event, now, when {
            swing -> "swing"
            hit != null -> "machine impact"
            else -> "machine click"
        }) }
        trace?.log(MARK_ACCEPTED, when {
            swing -> "Swing"
            machine -> "Machine"
            hit != null -> "Recovered"
            else -> "Manual mark"
        }, event)
        protectDelivery()
        clipMarks[file] = mark
        inFlight.add(file)
        render()
        device.saveClip(file, event, mark.leadInUs)
    }

    private fun renderDetection() {
        capture.purpose(verify, session != null, guest)
        capture.batter.text = (if (guest) "Guest" else "Me") + " · " + hand.label + if (session == null) "  ▾" else ""
        val idle = camera == null
        capture.modeAutomatic.isEnabled = idle && !automatic
        capture.modeManual.isEnabled = !testing && automatic && stopAction == null
        for (button in listOf(capture.boundary55, capture.boundary70, capture.boundary75, capture.boundary85)) {
            button.isEnabled = session == null
        }
        capture.configureDetection(automatic, humanBowler, boundaryMeters, stanceText, audioText,
            !idle && automatic && ready && alignment?.adjusting != true && stopAction == null)
        capture.recovery.visibility = if (session != null && !testing && !recording && pending == 0 && (idle || ready) &&
            stopAction == null && !finishingTest) android.view.View.VISIBLE
            else if (!idle && !testing) android.view.View.INVISIBLE else android.view.View.GONE
        capture.recovery.text = if (missed == 0) "Recover ball" else "Recover ball  ·  $missed missed"
        val canChangeSource = idle && (!testing || session == null)
        capture.sourceBowler.isEnabled = canChangeSource
        capture.sourceMachine.isEnabled = canChangeSource
        if (testing && session != null) capture.cameraSettings.isEnabled = false
        capture.configureFieldTest(testing, session != null,
            !idle && ready && alignment?.adjusting != true && stopAction == null, test?.observed ?: 0)
    }

    private fun render() {
        val framing = alignment?.adjusting == true
        capture.refit.isEnabled = ready && !framing && !recording && pending == 0 && stopAction == null
        capture.live(if (framing) "Fitting view…" else status,
            ready && !framing, pending < MAX_PENDING_CLIPS, saved, pending, stopAction != null, automatic, recording)
        capture.videoState(fullVideoState)
        if (alignment?.adjusting == true) capture.wicketButton.isEnabled = false
        renderDetection()
    }

    private fun idle(notice: String? = null) {
        savedClips.clear()
        session?.let { savedClips.addAll(store.clips(it)) }
        val micSettings = needsTestMicSettings()
        capture.idle(session != null, saved, notice, settingsNeeded || micSettings, pending > 0 || finishingTest)
        renderDetection()
        if (micSettings && !settingsNeeded) capture.primary.text = "Open microphone settings"
    }

    private fun stop(action: Stop) {
        alignment?.close()
        alignment = null
        if (finishingTest) return
        if (recording) stopBall()
        if (pending > 0) {
            stopAction = action
            closeDetection()
            stanceText = "Stopped"
            audioText = "Mic off"
            render()
            return
        }
        val log = test
        if (action == Stop.FINISH && log != null) {
            finishingTest = true
            stopAction = action
            closeDetection()
            if (camera != null) render() else idle()
            log.finish {
                test = null
                finishingTest = false
                if (!isDestroyed) stop(Stop.FINISH)
            }
            return
        }
        val completed = session
        val interrupted = pauseNotice.takeIf { action == Stop.FINISH && stopAction == Stop.FINISH && camera == null }
        if (action == Stop.FINISH && completed != null && !guest && !verify && !testing) saveSetup()
        if (action == Stop.FINISH) { endRepeat(); missed = 0 }
        if (action == Stop.FINISH) {
            trace?.log(SESSION_STOPPED, if (saved == 1) "1 clip" else "$saved clips")
            trace = null
            session = null
            store.activeSession = null
        }
        if (action == Stop.FINISH) { automatic = true; testing = false }
        if (action == Stop.FINISH && guest) restoreBatter()
        stopAction = null
        disconnect()
        if (action == Stop.FINISH) VisionQueue.resumeAnalysis(store)
        if (action == Stop.FINISH && completed != null) {
            if (completed.diagnostics.isDirectory || store.clips(completed).isNotEmpty() || FieldTestStore.exists(completed) || completed.extraMisses() > 0) {
                showLibrary()
                if (interrupted != null) Toast.makeText(this, interrupted, Toast.LENGTH_LONG).show()
            } else {
                store.discardEmptySession(completed)
                idle(interrupted ?: "No balls were marked. Start another session when you're ready.")
            }
        }
    }

    private fun disconnect(notice: String? = null) {
        startRequested = false
        alignment?.close()
        alignment = null
        closeDetection()
        wicketDialog?.dismiss()
        wicketDialog = null
        monitor.stop()
        if (recording) stopBall()
        if (camera != null) trace?.log(PAUSED, if (foreground) "Camera paused" else "App in background")
        val previous = camera
        camera = null
        previous?.close()
        ready = false
        // A background transition can close the camera while the writer drains.
        // Keep Finish until the last callback, including the field-test log barrier.
        if (stopAction != Stop.FINISH) stopAction = null
        pauseNotice = notice
        idle(pauseNotice)
    }

    private fun queueAnalysis(file: File, prompt: Boolean) {
        val owner = java.lang.ref.WeakReference(this)
        VisionQueue.enqueue(store, file) {
            val screen = owner.get() ?: return@enqueue
            if (screen.isFinishing || screen.isDestroyed || screen.session != null) return@enqueue
            // A decode may take seconds. Keep the existing view and scroll position until the batch ends.
            screen.review?.analysisProgress()
            if (prompt && screen.foreground && screen.review?.atHome == true && file.isFile && !file.isExcluded()) {
                if (file.parentFile?.verificationMode == true) {
                    screen.matchReview.offer(file) { screen.review?.refreshLibrary() }
                }
            }
        }
    }

    private fun showLibrary(recover: Boolean = false) {
        if (session == null && beforeRepeat != null) {
            endRepeat()
            automatic = true
        }
        if (guest && session == null) restoreBatter()
        startRequested = false
        setupEvents.clear()
        val entries = store.sessions()
        if (recover) {
            // Published clips are the durable work list, including interrupted sessions.
            for (entry in entries) for ((index, clip) in entry.clips.withIndex()) {
                if (clip.isFile && entry.rawAnalysis(index)?.needsReviewRefresh != false)
                    queueAnalysis(clip, prompt = false)
            }
        }
        val library = ReviewScreen(this, store, entries, matchReview, { configureCamera(false) }, { selected ->
            val current = store.sessions().filter { selected == null || it.directory == selected.directory }
            highlights.show(current)
        }, reports::show, store::delete, ::repeatSession) { returnToCapture() }
        review = library
        root.removeAllViews()
        root.addView(library.view)
    }

    private fun saveSetup() {
        val dir = session ?: return
        RepeatSetup(automatic, humanBowler, captureFps,monitorEnabled,profile).save(dir)
    }

    private fun endRepeat() {
        val owner = beforeRepeat ?: return
        beforeRepeat = null
        repeatedCamera = null
        hand = owner.hand
        boundaryMeters = owner.boundary
        field = owner.field
        profile = owner.profile
        humanBowler = owner.human
        capture.ballButton.text = "Ball · " + (profile?.label ?: "Any")
    }

    private fun repeatSession(previous: PracticeSession) {
        if (session != null) return
        val setup = previous.repeatSetup() ?: return
        val player = previous.hand ?: return
        beforeRepeat = OwnerSetup(hand, boundaryMeters, field, profile, humanBowler)
        verify = false
        testing = false
        guest = false
        ownerField = null
        hand = player
        boundaryMeters = previous.boundaryMeters ?: DEFAULT_BOUNDARY_METERS
        field = previous.field.toList()
        automatic = setup.automated
        humanBowler = setup.human
        profile = setup.profile
        repeatedCamera = setup.takeIf { it.fps > 0 }
        capture.ballButton.text = "Ball · " + (profile?.label ?: "Any")
        returnToCapture()
        if (capture.fullVideo.isChecked) videoChoice(true) else requestAccess()
    }

    private fun recoverDelivery() {
        val dir = session ?: return
        if (testing || recording || pending > 0 || stopAction != null || (camera != null && !ready)) return
        val source = camera
        trace?.log(RECOVERY)
        val pressedAt = System.nanoTime()
        val choices = linkedMapOf<String, () -> Unit>()
        if (automatic && ready && camera != null) for (seconds in 1..3) {
            choices["Save from $seconds s before this tap"] = {
                val event = pressedAt - seconds * 1_000_000_000L
                if (camera !== source || !ready || (System.nanoTime() - event) / NANOS_PER_MS > MAX_MARK_LAG_MS)
                    Toast.makeText(this, "Buffer expired. Log a miss instead.", Toast.LENGTH_LONG).show()
                else markBall(hit = event)
            }
        }
        fun adjust(delta: Int) {
            if (dir.adjustMisses(delta)) {
                missed = dir.extraMisses()
                renderDetection()
            } else Toast.makeText(this,"Couldn’t change missed count",Toast.LENGTH_SHORT).show()
        }
        choices["Log a missed ball · no video or score"] = { adjust(1) }
        if (missed > 0) choices["Undo one miss"] = { adjust(-1) }
        android.app.AlertDialog.Builder(this).setTitle("Recover a delivery")
            .setItems(choices.keys.toTypedArray()) { _, i ->
                if (session == dir && !finishingTest && stopAction == null) choices.values.elementAt(i)()
            }.setNegativeButton("Cancel",null).show()
    }

    private fun returnToCapture() {
        review?.release()
        review = null
        root.removeAllViews()
        root.addView(capture)
        session?.let { store.liveSettings(it) }?.let {
            field = it.field
            revision = it.revisions.keys.maxOrNull() ?: revision
        }
        idle()
    }

    private fun back() {
        if (stopAction != null || finishingTest || (camera == null && pending > 0)) return
        val library = review
        when {
            library != null -> if (!library.onBack()) finish()
            camera != null -> stop(Stop.PAUSE)
            else -> showLibrary()
        }
    }

    @Deprecated("Fallback for Android 12 and earlier")
    override fun onBackPressed() = back()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (foreground && review == null && camera != null && wicketDialog?.isShowing != true &&
                (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) { action("Volume shortcut"); captureBall() }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        matchReview.active = true
        if ((settingsNeeded && hasCameraPermission()) || (micSettingsNeeded && hasMicPermission())) {
            if (hasCameraPermission()) settingsNeeded = false
            if (hasMicPermission()) micSettingsNeeded = false
            idle()
        }
        startIfPossible()
    }

    override fun onPause() {
        foreground = false
        matchReview.active = false
        review?.pause()
        if (camera != null) disconnect()
        if (!waitingForPermission) startRequested = false
        super.onPause()
    }

    @Deprecated("Activity result callback for the system document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        highlights.onActivityResult(requestCode, resultCode, data)
        reports.result(requestCode, resultCode, data)
    }

    override fun onDestroy() {
        highlights.close()
        if (!finishingTest) test?.finish {}
        test = null
        VisionQueue.resumeAnalysis(store)
        matchReview.close()
        review?.release()
        super.onDestroy()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) =
        startIfPossible()

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if (camera != null) disconnect()
        return true
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    private companion object {
        const val CAPTURE_PERMISSION = 10
        const val MAX_PENDING_CLIPS = 3
        const val MAX_MARK_LAG_MS = 4_000
        const val LOW_SPACE = "Free at least 64 MB of storage before recording."
    }
}
