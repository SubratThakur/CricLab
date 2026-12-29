package org.netpractice.app

import android.Manifest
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
    private var moved = false
    private var review: ReviewScreen? = null
    private var camera: RollingCamera? = null
    private var automatic = true
    private var humanBowler = true
    private var recording = false
    private var target: String? = null
    private val drill get() = if (guest || verify || testing) null else target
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

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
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
        restoreBatter()
        capture.preview.surfaceTextureListener = this
        matchReview = MatchReview(this,store)
        monitor = MountMonitor(capture.preview) {
            if (camera != null && ready && stopAction == null && wicketDialog?.isShowing != true) {
                if (recording) stopBall()
                moved = true
                closeDetection()
                render()
            } else if (camera != null) monitor.start()
        }
        capture.guideButton.setOnClickListener { cameraGuide(this) }
        capture.cameraSettings.setOnClickListener { configureCamera(false) }
        capture.practiceMode.setOnClickListener { purpose(false, false) }
        capture.verifyMode.setOnClickListener { purpose(true, false) }
        capture.fieldTestMode.setOnClickListener { purpose(false, true) }
        capture.ballButton.setOnClickListener {
            chooseBall(this, profile) { selected ->
                val changed = selected != profile
                profile = selected
                if (!guest) preferences.edit().putString("ball", selected?.let { "${it.type}:${it.color}" } ?: "ANY").apply()
                capture.ballButton.text = "Ball · " + (selected?.label ?: "Any")
                if (changed && automatic && camera != null) calibrate()
            }
        }
        capture.fieldButton.setOnClickListener {
            editField(this, boundaryMeters, field, hand) { updated ->
                val active = session
                if (active != null) {
                    val next = store.changeLiveField(active, updated)
                    if (next == null) {
                        Toast.makeText(this, "Field could not be saved.", Toast.LENGTH_LONG).show()
                        return@editField
                    }
                    revision = next
                    Toast.makeText(this, "Field updated for the next delivery.", Toast.LENGTH_SHORT).show()
                }
                field = updated.toList()
                capture.fieldButton.text = "Field ✓"
            }
        }
        capture.wicketButton.setOnClickListener {
            val dir = session ?: return@setOnClickListener
            if (camera == null || !ready || pending > 0 || wicketDialog?.isShowing == true) return@setOnClickListener
            wicketDialog = editWicket(this, capture.preview) { guide ->
                try {
                    WicketHistory.save(dir, guide)
                    capture.guide.wicket = guide
                    moved = false
                    monitor.reset()
                    if (preferences.getBoolean("motion",true)) monitor.start()
                    if (automatic) calibrate()
                    Toast.makeText(this, "Wicket aligned for the next delivery.", Toast.LENGTH_SHORT).show()
                    render()
                    true
                } catch (_: IOException) { false }
            }
            if (wicketDialog == null) Toast.makeText(this, "Wait for the preview and try again.", Toast.LENGTH_SHORT).show()
        }
        capture.library.setOnClickListener { showLibrary() }
        capture.training.setOnClickListener {
            showShotCalibration(this,store,hand) { selected ->
                target = selected
                if (selected != null) verify = false
                renderDetection()
            }
        }
        capture.source.setOnClickListener {
            if (testing && session != null) return@setOnClickListener
            android.app.AlertDialog.Builder(this).setTitle("Delivery source")
                .setSingleChoiceItems(arrayOf("Bowler or throwdowns", "Bowling machine"),
                    if (humanBowler) 0 else 1) { dialog, which ->
                    humanBowler = which == 0
                    dialog.dismiss()
                    renderDetection()
                }.setNegativeButton("Cancel",null).show()
        }
        capture.modeManual.setOnClickListener { useManual() }
        capture.modeAutomatic.setOnClickListener {
            automatic = true
            renderDetection()
        }
        capture.calibrate.setOnClickListener { calibrate() }
        listOf(55 to capture.boundary55, 70 to capture.boundary70, 75 to capture.boundary75, 85 to capture.boundary85)
            .forEach { (meters, button) ->
                button.setOnClickListener {
                    if (meters != boundaryMeters) {
                        field = field.map { it.copy(distance = (it.distance * meters / boundaryMeters).coerceAtMost(meters.toDouble())) }
                    }
                    boundaryMeters = meters
                    if (!guest) preferences.edit().putInt("boundary",meters).apply()
                    renderDetection()
                }
            }
        capture.primary.setOnClickListener {
            when {
                camera != null && moved -> {
                    moved = false
                    monitor.reset()
                    if (preferences.getBoolean("motion",true)) monitor.start()
                    if (automatic) calibrate()
                    render()
                }
                camera != null -> captureBall()
                settingsNeeded -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)))
                else -> requestAccess()
            }
        }
        capture.pause.setOnClickListener { stop(Stop.PAUSE) }
        capture.finish.setOnClickListener { stop(Stop.FINISH) }
        setContentView(root)
        capture.batter.setOnClickListener { chooseBatter(false) }
        capture.modeInfo.setOnClickListener {
            if (testing) {
                android.app.AlertDialog.Builder(this).setTitle("Test automatic capture")
                    .setMessage("Keep the full batter in view and mark the wicket. For a machine, finish the three practice balls first.\n\nAsk an observer to tap Log delivery or press a volume key once as each ball reaches the batter. Leave at least three seconds between balls. Taps only log the time. They never start recordings.\n\nFinish and open Field test report. Label the shots, check misses and export the CSV. Tests stay out of your practice totals.")
                    .setPositiveButton("Got it", null).show()
                return@setOnClickListener
            }
            android.app.AlertDialog.Builder(this).setTitle("How to capture a ball")
                .setMessage("Automatic · Bowler or throwdowns\nHold your normal stance with your hands and whole body in view. The camera watches for your swing and saves about three seconds on each side. Small movements can be missed and practice swings can trigger a clip. Tap Mark ball or press a volume key as backup.\n\nAutomatic · Bowling machine\nChoose Machine, allow the microphone, hold your stance and play three trial balls. The app listens for the machine click and impact. Audio stays in memory.\n\nManual\nTap Start ball before delivery and Stop ball after the follow-through. Keep the shot near the middle of the clip for analysis. Volume keys also work.")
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

    override fun onRestart() {
        super.onRestart()
        if (session == null && !waitingForPermission && !highlights.choosingLocation && !reports.choosingLocation) welcome()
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
        root.addView(screen)
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            logo.rotation = -50f
            logo.translationY = size * .45f
            logo.animate().rotation(0f).translationY(0f).setDuration(420).withEndAction {
                screen.animate().alpha(0f).setDuration(180).withEndAction { finishWelcome() }.start()
            }.start()
        } else screen.post { finishWelcome() }
    }

    private fun purpose(match: Boolean, fieldTest: Boolean) {
        if (session != null) return
        testing = fieldTest
        verify = match
        if (testing) automatic = true
        idle()
    }

    private fun restoreBatter() {
        guest = false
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
        target = store.calibrationTarget(hand)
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
                guest = choice >= 2
                hand = BattingHand.entries[choice % 2]
                target = store.calibrationTarget(hand)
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
        cameraSetup(this,first,camera != null,preferences.getInt("fps",0),preferences.getBoolean("motion",true)) { fps, enabled ->
            preferences.edit().putInt("fps",fps).putBoolean("motion",enabled).apply()
            if (!enabled) { monitor.stop(); monitor.reset() }
            else if (ready && !moved) monitor.start()
            capture.cameraSettings.contentDescription = "Settings · $fps fps"
        }
    }

    private fun hasCameraPermission() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun hasMicPermission() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestAccess() {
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
                    idle("Machine tests need microphone access. Allow it in Settings or choose Bowler.")
                    return
                }
                useManual("Microphone access denied. Use Start ball and Stop ball.")
            }
            requestStart()
        } else {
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
                moved = false
                // Reuse guest isolation so experimental captures cannot affect drills, learning or totals.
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
                revision = 1
            } else {
                val savedSettings = store.liveSettings(checkNotNull(session)) ?: throw IOException()
                field = savedSettings.field
                revision = savedSettings.revisions.keys.maxOrNull() ?: 1
            }
            capture.guide.wicket = session?.let { WicketHistory.read(it) }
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
        val callbacks = CameraCallbacks()
        val device = RollingCamera(this, capture.preview, callbacks, preferences.getInt("fps",30))
        callbacks.owner = device
        camera = device
        render()
        device.start()
    }

    // Completed writes from a previous camera may arrive after pause or after a new session starts.
    private inner class CameraCallbacks : RollingCamera.Listener {
        lateinit var owner: RollingCamera
        override fun onStatus(message: String, ready: Boolean) {
            if (owner !== camera) return
            status = message
            if (ready && !this@MainActivity.ready && !moved && preferences.getBoolean("motion",true)) monitor.start()
            this@MainActivity.ready = ready
            if (ready && automatic && detection == null && stopAction == null) calibrate()
            render()
        }
        override fun onSaved(file: File) {
            recordSave(file, true)
            queueAnalysis(file, prompt = true)
            clipMarks.remove(file)
            if (file.parentFile == session) savedClips.add(file)
            completed(file)
        }
        override fun onSaveFailed(file: File, message: String) {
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
            if (owner === camera) disconnect(message)
        }
        private fun recordSave(file: File, success: Boolean) {
            val now = System.nanoTime()
            if (file.parentFile == session) test?.log { finished(file, now, success) }
        }

        private fun completed(file: File) {
            if (!inFlight.remove(file)) return
            val action = stopAction
            when {
                pending == 0 && action != null -> stop(action)
                owner === camera -> render()
                review == null && file.parentFile == session -> idle(pauseNotice)
            }
        }
    }

    private fun calibrate() {
        if (moved || !foreground || camera == null || !ready || stopAction != null || !automatic) return
        if (!humanBowler && !hasMicPermission()) return useManual("Microphone unavailable. Use Start ball and Stop ball.")
        closeDetection()
        stanceText = "Preparing"
        audioText = if (humanBowler) "Watching for a stance" else "Mic starts after stance setup"
        detection = DeliveryMonitor(capture.preview, gate, { stance, audio ->
            stanceText = stance
            audioText = audio
            renderDetection()
        }, { message -> useManual(message) }, { release, hit -> markBall(release, hit) }, humanBowler, capture.guide.wicket)
        detection?.start()
        renderDetection()
    }

    private fun closeDetection() {
        detection?.close()
        detection = null
    }

    private fun useManual(message: String? = null) {
        if (testing) {
            if (camera != null) stop(Stop.PAUSE)
            Toast.makeText(this, "Test paused. Automatic detection is unavailable. Check permissions and resume.", Toast.LENGTH_LONG).show()
            return
        }
        automatic = false
        closeDetection()
        if (camera == null) renderDetection() else render()
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun captureBall() {
        if (testing) {
            if (ready && !moved && camera != null && stopAction == null && !finishingTest && wicketDialog?.isShowing != true) {
                test?.observe(System.nanoTime())
                renderDetection()
            }
            return
        }
        if (automatic) return markBall()
        if (recording) return stopBall()
        val device = camera ?: return
        val dir = session ?: return
        if (!ready || pending != 0 || moved || stopAction != null || wicketDialog?.isShowing == true) return
        if (!store.hasRoom()) {
            Toast.makeText(this,LOW_SPACE,Toast.LENGTH_LONG).show()
            return
        }
        val clip = store.nextClip(dir, profile = profile, revision = revision)
        val file = File(dir, clip.nameWithoutExtension + "-manual.mp4")
        inFlight.add(file)
        recording = true
        render()
        device.startBall(file)
    }

    private fun stopBall() {
        if (!recording) return
        recording = false
        camera?.stopBall()
        render()
    }

    private fun markBall(release: Long? = null, hit: Long? = null) {
        val device = camera ?: return
        val dir = session ?: return
        if (!automatic || !foreground || moved || wicketDialog?.isShowing == true || stopAction != null) return
        if (!ready || pending >= MAX_PENDING_CLIPS) {
            if (release == null) Toast.makeText(this,
                if (ready) "Three clips are saving. Try again in a moment." else "Wait for the camera buffer to get ready.",
                Toast.LENGTH_SHORT).show()
            return
        }
        val now = System.nanoTime()
        // Without a detected impact, center on expected arrival using the trial balls.
        val event = hit ?: release?.let { it + (detection?.travelNanos ?: 0L) } ?: now
        val lagMs = (now - event) / NANOS_PER_MS
        if (lagMs > MAX_MARK_LAG_MS) return
        val mark = gate.reserve(now, event, release) ?: run {
            if (release == null) Toast.makeText(this, "This ball is already marked.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!store.hasRoom()) {
            gate.release(mark)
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
        val file = if (swing) File(dir, clip.nameWithoutExtension + "-swing.mp4") else clip
        test?.log { started(file, event, now, when {
            swing -> "swing"
            hit != null -> "machine impact"
            else -> "machine click"
        }) }
        clipMarks[file] = mark
        inFlight.add(file)
        render()
        device.saveClip(file, event)
    }

    private fun renderDetection() {
        capture.purpose(verify, session != null, guest)
        capture.batter.text = (if (guest) "Guest" else "Me") + " · " + hand.label + if (session == null) "  ▾" else ""
        capture.training.visibility = if (guest || verify || testing || session != null) android.view.View.GONE else android.view.View.VISIBLE
        val idle = camera == null
        capture.modeAutomatic.isEnabled = idle && !automatic
        capture.modeManual.isEnabled = automatic && stopAction == null
        for (button in listOf(capture.boundary55, capture.boundary70, capture.boundary75, capture.boundary85)) {
            button.isEnabled = session == null
        }
        capture.configureDetection(automatic, humanBowler, drill, boundaryMeters, stanceText, audioText,
            !idle && automatic && ready && stopAction == null)
        capture.source.isEnabled = !testing || session == null
        if (testing && session != null) capture.cameraSettings.isEnabled = false
        capture.configureFieldTest(testing, session != null,
            !idle && ready && !moved && stopAction == null, test?.observed ?: 0)
    }

    private fun render() {
        capture.live(if (moved) "Camera may have moved · Check alignment" else status,
            ready, pending < MAX_PENDING_CLIPS, saved, pending, stopAction != null, automatic, recording, drill)
        if (moved && stopAction == null) capture.warnMovement(pending)
        renderDetection()
    }

    private fun idle(notice: String? = null) {
        savedClips.clear()
        session?.let { savedClips.addAll(store.clips(it)) }
        capture.idle(session != null, saved, notice, settingsNeeded, pending > 0)
        renderDetection()
    }

    private fun stop(action: Stop) {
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
            if (camera != null) render()
            log.finish {
                test = null
                finishingTest = false
                if (!isDestroyed) stop(Stop.FINISH)
            }
            return
        }
        val completed = session
        if (action == Stop.FINISH) { session = null; store.activeSession = null }
        if (action == Stop.FINISH) { automatic = true; testing = false }
        if (action == Stop.FINISH && guest) restoreBatter()
        disconnect()
        if (action == Stop.FINISH) VisionQueue.resumeAnalysis(store)
        if (action == Stop.FINISH && completed != null) {
            if (store.clips(completed).isNotEmpty() || FieldTestStore.exists(completed)) showLibrary()
            else {
                store.discardEmptySession(completed)
                idle("No balls were marked. Start another session when you're ready.")
            }
        }
    }

    private fun disconnect(notice: String? = null) {
        startRequested = false
        closeDetection()
        wicketDialog?.dismiss()
        wicketDialog = null
        monitor.stop()
        if (recording) stopBall()
        val previous = camera
        camera = null
        previous?.close()
        ready = false
        stopAction = null
        pauseNotice = notice
        idle(pauseNotice)
    }

    private var refreshPosted = false

    private fun queueAnalysis(file: File, prompt: Boolean) {
        val owner = java.lang.ref.WeakReference(this)
        VisionQueue.enqueue(store, file) {
            val screen = owner.get() ?: return@enqueue
            if (screen.isFinishing || screen.isDestroyed || screen.session != null) return@enqueue
            // Avoid rebuilding every scorecard repeatedly on a long session.
            if (!screen.refreshPosted) {
                screen.refreshPosted = true
                screen.root.postDelayed({
                    screen.refreshPosted = false
                    if (!screen.isDestroyed && screen.session == null) screen.review?.refreshLibrary()
                }, 450)
            }
            if (prompt && screen.foreground && screen.review?.atHome == true && file.isFile) {
                if (file.drillTarget != null) {
                    promptCalibrationShot(screen, screen.store, file) { screen.target = it }
                } else if (file.parentFile?.verificationMode == true) {
                    screen.matchReview.offer(file) { screen.review?.refreshLibrary() }
                }
            }
        }
    }

    private fun showLibrary(recover: Boolean = false) {
        if (guest && session == null) restoreBatter()
        startRequested = false
        val entries = store.sessions()
        if (recover) {
            // Published clips are the durable work list, including interrupted sessions.
            for (entry in entries) for ((index, clip) in entry.clips.withIndex()) {
                if (clip.isFile && entry.analysis(index)?.technique?.needsRefresh != false)
                    queueAnalysis(clip, prompt = false)
            }
        }
        val library = ReviewScreen(this, store, entries, matchReview, { configureCamera(false) }, { selected ->
            val current = store.sessions().filter { selected == null || it.directory == selected.directory }
            highlights.show(current)
        }, reports::show, store::delete) { returnToCapture() }
        review = library
        root.removeAllViews()
        root.addView(library.view)
    }

    private fun returnToCapture() {
        review?.release()
        review = null
        root.removeAllViews()
        root.addView(capture)
        target = store.calibrationTarget(hand)
        session?.let { store.liveSettings(it) }?.let {
            field = it.field
            revision = it.revisions.keys.maxOrNull() ?: revision
        }
        idle()
    }

    private fun back() {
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
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) captureBall()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        matchReview.active = true
        if (settingsNeeded && hasCameraPermission()) {
            settingsNeeded = false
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
