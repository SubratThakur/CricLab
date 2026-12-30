package org.netpractice.app

import java.io.File
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.util.Locale
import kotlin.math.roundToInt

/** Offline session browser and player. The containing activity owns system bar insets. */
internal class ReviewScreen(
    private val activity: Activity,
    private val store: SessionStore,
    sessions: List<PracticeSession>,
    private val matchReview: MatchReview,
    private val settings: () -> Unit,
    private val highlights: (PracticeSession?) -> Unit,
    private val fieldReport: (PracticeSession) -> Unit,
    private val deleteSession: (PracticeSession) -> Boolean,
    private val repeatSession: (PracticeSession) -> Unit,
    private val onExit: () -> Unit
) {
    private val sessions = sessions.toMutableList()
    private val ink = Color.rgb(9, 23, 27)
    private val panel = Color.rgb(19, 40, 45)
    private val lime = Color.rgb(197, 250, 103)
    private val white = Color.rgb(244, 249, 245)
    private val muted = Color.rgb(171, 194, 194)
    private val handler = Handler(Looper.getMainLooper())
    private val root = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(ink)
    }
    val view: View = root
    private var video: VideoView? = null
    private var media: MediaPlayer? = null
    private var seek: SeekBar? = null
    private var elapsed: TextView? = null
    private var duration: TextView? = null
    private var playButton: TextView? = null
    private var speedButton: TextView? = null
    private var clipLabel: TextView? = null
    private var message: TextView? = null
    private val analysisWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var analysisOpen = false
    private var analysisFilter: WheelGroup? = null
    private var analysisScrollY = 0
    private val progressViews = mutableMapOf<PracticeSession, TextView>()
    private var homeScrollY = 0
    private var selectedSession = -1
    private var selectedClip = 0
    private var speed = 1f
    private var dragging = false
    private var prepared = false
    private var wantsPlayback = false
    private var drawResult: ((Int, Boolean) -> Unit)? = null
    private val ticker = object : Runnable {
        override fun run() {
            val player = video
            if (prepared && player != null && !dragging) {
                val position = try { player.currentPosition } catch (_: IllegalStateException) { 0 }
                drawResult?.invoke(position, runCatching { player.isPlaying }.getOrDefault(false))
                seek?.progress = position
                elapsed?.text = time(position)
            }
            if (video != null) handler.postDelayed(this, 250)
        }
    }

    init { showLibrary() }

    // Replay returns to the screen it was opened from, with fresh scores and its scroll position.
    fun onBack(): Boolean {
        if (atHome) return false
        if (analysisOpen && selectedSession >= 0) {
            stopPlayer()
            selectedSession = -1
            speed = 1f
            reloadSessions()
            showAnalysis()
        } else {
            showLibrary()
            restoreHomePosition()
        }
        return true
    }

    private fun currentScrollY() = (root.getChildAt(1) as? ScrollView)?.scrollY ?: 0

    private fun restoreHomePosition() {
        val scroll = root.getChildAt(1) as? ScrollView ?: return
        scroll.post { scroll.scrollTo(0, homeScrollY) }
    }

    private fun reloadSessions() {
        sessions.clear()
        sessions.addAll(store.sessions())
    }

    fun pause() {
        diagnosticReview?.pause()
        wantsPlayback = false
        drawResult?.invoke(0, false)
        try { video?.pause() } catch (_: IllegalStateException) { }
        playButton?.text = "Play"
    }

    private val scoring = ScoreReview(activity, store)
    private var techniqueDialog: AlertDialog? = null
    private var diagnosticReview: DiagnosticReview? = null

    fun release() {
        diagnosticReview?.close()
        scoring.close()
        stopPlayer()
        analysisWorker.shutdownNow()
    }

    val atHome get() = selectedSession < 0 && !analysisOpen

    fun refreshLibrary() {
        if (selectedSession >= 0 || analysisWorker.isShutdown) return
        reloadSessions()
        if (analysisOpen) {
            analysisScrollY = currentScrollY()
            showAnalysis()
        } else {
            homeScrollY = currentScrollY()
            showLibrary()
            restoreHomePosition()
        }
    }

    private fun frameProgress(file: File, percent: Int) {
        if (analysisWorker.isShutdown) return
        val (session, view) = progressViews.entries.firstOrNull { file in it.key.clips } ?: return
        val videos = session.clips.filter { it.isFile }
        val current = videos.indexOf(file) + 1
        if (current > 0) view.text = "Frame review · Video $current of ${videos.size} · $percent%"
    }

    fun analysisProgress() {
        if (analysisWorker.isShutdown) return
        if (!VisionQueue.hasPending()) {
            refreshLibrary()
            return
        }
        progressViews.forEach { (session, view) ->
            val queued = session.clips.count { VisionQueue.pending(it) }
            view.text = if (store.activeSession != null) "Analysis queued · resumes after Finish"
                else "Analysing on device · ${session.clips.size - queued} of ${session.clips.size} complete"
        }
    }

    private fun showLibrary() {
        if (selectedSession >= 0) reloadSessions()
        analysisOpen = false
        analysisFilter = null
        analysisScrollY = 0
        stopPlayer()
        selectedSession = -1
        speed = 1f
        root.removeAllViews()
        progressViews.clear()
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(12))
        }
        header.addView(android.widget.ImageView(activity).apply {
            setImageResource(activity.applicationInfo.icon)
        }, LinearLayout.LayoutParams(dp(44),dp(44)).apply { marginStart = -dp(10) })
        header.addView(text("CricLabs", 25, white, true), LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("Settings", false, settings))
        root.addView(header)
        val scroll = ScrollView(activity)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(28))
        }
        fun row() = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        fun weight() = LinearLayout.LayoutParams(0,-2,1f)
        fun gap(n: Int) = LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(n) }
        val stats = practiceOverview(sessions, savedWheelHand())
        val personal = stats.sessions
        val matches = sessions.filter { !it.guest && it.directory?.verificationMode == true }
        val actuals = matches.flatMap { it.matchEntries() }
        val total = stats.total
        val overview = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18),dp(12),dp(18),dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(23,63,59),panel)).apply { cornerRadius = dp(22).toFloat() }
        }
        val hero = row()
        val runs = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        runs.addView(text("RUNS", 12, lime, true).apply { letterSpacing = .1f })
        runs.addView(text(if (total.scoredBalls == 0) "—" else total.runs.toString(), 46, white, true))
        runs.addView(text("Fours  ${total.fours}   ·   Sixes  ${total.sixes}", 14, muted))
        hero.addView(runs, weight())
        val displayHand = stats.displayHand
        val shots = stats.shots.map { it.shot }
        val results = stats.shots.map { it.result }
        val heroChart = WagonWheelView(activity).apply {
            battingHand = displayHand
            boundaryLabel = "BOUNDARY"
            bind(100, emptyList(), shots, results)
            contentDescription = "Practice wagon wheel. ${wheelDirectionDescription(displayHand)}"
        }
        hero.addView(heroChart, LinearLayout.LayoutParams(dp(144),dp(144)).apply { marginEnd = -dp(4) })
        overview.addView(hero)
        overview.addView(View(activity).apply { setBackgroundColor(0x334fc9ac) }, LinearLayout.LayoutParams(-1,dp(1)))
        val metrics = row()
        for ((name, value) in listOf("Sessions" to personal.size, "Balls" to total.totalBalls,
                "Overs" to total.overs, "Outs" to total.wickets)) {
            metrics.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(text(value.toString(), 21, white, true).apply { gravity = Gravity.CENTER })
                addView(text(name, 13, muted).apply { gravity = Gravity.CENTER })
            }, weight())
        }
        overview.addView(metrics, gap(12))
        val estimates = stats.estimatedBalls
        if (total.totalBalls > 0) overview.addView(text(
            "${total.scoredBalls} of ${total.totalBalls} scored" +
                if (estimates > 0) "  ·  $estimates estimated" else "", 12, muted
        ).apply { gravity = Gravity.CENTER }, gap(12))
        if (total.extras > 0) overview.addView(text(total.extraSummary, 13, white).apply { gravity = Gravity.CENTER }, gap(8))
        overview.addView(text("Practice overview  ›", 15, lime, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
        }, gap(4))
        overview.isFocusable = true
        overview.setOnClickListener {
            homeScrollY = scroll.scrollY
            showAnalysis(stats)
        }
        content.addView(overview)
        if (matches.isNotEmpty()) content.addView(text(
            "Match sessions · ${matches.size}\n" + verifiedMatchSummary(actuals), 14, white
        ).apply {
            background = rounded(panel, 16)
            setPadding(dp(16),dp(12),dp(16),dp(12))
        }, gap(10))
        val actions = row()
        actions.addView(button(if (store.activeSession == null) "+  New session" else "Paused session", true, onExit),
            LinearLayout.LayoutParams(0,dp(52),1f))
        actions.addView(button("Accuracy", false) { showAccuracy(activity, store) { file ->
            val i = sessions.indexOfFirst { file in it.clips }
            if (i >= 0) openClip(i, sessions[i].clips.indexOf(file))
        } }, LinearLayout.LayoutParams(0,dp(52),1f).apply { marginStart = dp(10) })
        content.addView(actions, gap(14))
        val tools = row()
        val latest = personal.firstOrNull { it.repeatSetup() != null }
        if (latest != null && store.activeSession == null) tools.addView(button("Repeat last setup", false) {
            repeatSession(latest)
        }.apply { setTextColor(lime) }, weight())
        if (store.activeSession == null && sessions.any { s -> s.clips.any { it.isFile } }) {
            tools.addView(button("All highlights", false) { highlights(null) },
                weight().apply { if (tools.childCount > 0) marginStart = dp(10) })
        }
        if (tools.childCount > 0) content.addView(tools, gap(8))
        val heading = row()
        heading.addView(text("Sessions", 22, white, true), weight())
        content.addView(heading, gap(24))
        if (sessions.isEmpty()) {
            content.addView(text("Start with six balls. Check the framing and review each replay before your next over.", 15, muted), gap(10))
        }
        sessions.forEachIndexed { index, session ->
            val dir = session.directory ?: return@forEachIndexed
            val test = FieldTestStore.exists(dir)
            val score = session.scorecard()
            val videos = session.clips.count { it.isFile }
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(panel, 18)
                setPadding(dp(16),dp(10),dp(16),dp(12))
            }
            val top = row()
            top.addView(text(session.title, 16, white, true), weight())
            val writing = DiagnosticRecorder.writing(dir)
            if (writing) top.addView(text("Saving video…",14,lime,true))
            else if (dir == store.activeSession) top.addView(text("Paused",14,lime,true))
            else top.addView(button("Manage", false) {
                val actions = linkedMapOf<String, () -> Unit>()
                actions["Rename session"] = {
                    val input = android.widget.EditText(activity).apply {
                        setText(session.title)
                        selectAll()
                        setSingleLine()
                        hint = "Leave blank to use the date"
                        setPadding(dp(20), dp(14), dp(20), dp(14))
                        filters = arrayOf(android.text.InputFilter.LengthFilter(60))
                    }
                    AlertDialog.Builder(activity).setTitle("Rename session").setView(input)
                        .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                            if (store.renameSession(session, input.text.toString().trim())) refreshLibrary()
                            else toast("Could not rename session")
                        }.show()
                }
                if (!test) {
                    actions["Log missed ball · no score"] = { logMiss(dir,1) }
                    if (session.missedCount > 0) {
                        actions["Score a missed ball"] = { recoverMiss(session) }
                        actions["Undo one miss"] = { logMiss(dir,-1) }
                    }
                    if (session.excluded.isNotEmpty()) actions["Restore false start"] = { restore(session) }
                }
                if (videos > 0) {
                    if (store.activeSession == null) {
                        if (dir.refreshAllowed && session.clips.none { VisionQueue.pending(it) }) {
                            actions["Reanalyse videos"] = {
                                val owner = java.lang.ref.WeakReference(this)
                                var frames = 0
                                var retained = 0
                                var remaining = session.clips.count { it.isFile && !it.isExcluded() }
                                val count = VisionQueue.refreshSession(store, session, { _, pass, updated ->
                                    frames += pass?.decodedFrames ?: 0
                                    if (!updated) retained++
                                    val screen = owner.get()
                                    if (--remaining == 0 && screen != null && !screen.activity.isFinishing && !screen.activity.isDestroyed) {
                                        val kept = if (retained == 0) "" else " · Kept previous data for $retained"
                                        screen.toast("Checked $frames frames$kept")
                                    }
                                }, progress = { file, percent ->
                                    owner.get()?.frameProgress(file, percent)
                                }) {
                                    val screen = owner.get()
                                    if (screen != null && !screen.activity.isFinishing && !screen.activity.isDestroyed)
                                        screen.analysisProgress()
                                }
                                toast(if (count > 0) "Frame-by-frame review queued for $count ${if (count == 1) "video" else "videos"}." else "No videos available for reanalysis.")
                                refreshLibrary()
                            }
                        }
                    }
                    actions["Delete videos only"] = { manageVideos(session) }
                }
                if (dir.diagnostics.isDirectory) actions["Remove full video and log"] = {
                    val size = dir.sessionVideos().sumOf { it.length() } / 1048576.0
                    AlertDialog.Builder(activity).setTitle("Remove recording and capture log?")
                        .setMessage("Frees ${String.format(Locale.getDefault(),"%.1f",size)} MiB. Saved ball clips, scores and analysis stay. Unsaved deliveries cannot be recovered afterwards.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _,_ ->
                            if (dir != store.activeSession && !DiagnosticRecorder.writing(dir)) {
                                if (!dir.diagnostics.deleteRecursively()) toast("Could not remove all recording files.")
                                store.discardEmptySession(dir)
                                refreshLibrary()
                            }
                        }.show()
                }
                actions["Delete session"] = { confirmDelete(session) }
                AlertDialog.Builder(activity).setTitle(session.title).setItems(actions.keys.toTypedArray()) { _, which ->
                    actions.values.elementAt(which).invoke()
                }.setNegativeButton("Cancel", null).show()
            }.apply { minWidth = dp(48); contentDescription = "Manage session ${session.title}" })
            card.addView(top)
            session.hand?.let {
                val owner = if (test) "Field test" else if (session.guest) "Guest · Excluded" else if (dir.verificationMode) "Match" else "Nets"
                card.addView(text("$owner · ${it.label} · ${session.boundaryMeters} m", 13, muted))
            }
            if (test) {
                if (dir != store.activeSession) card.addView(button("Field test report  ›", false) {
                    fieldReport(session)
                }.apply { setTextColor(lime) }, gap(6))
            }
            if (dir.diagnostics.isDirectory && !writing && dir != store.activeSession) {
                val full = dir.sessionVideos().isNotEmpty()
                val title = if (!full) "Capture log  ›" else if (session.clips.isEmpty() && !test)
                    "Review video & recover balls  ›" else "Full video & capture log  ›"
                card.addView(button(title, false) {
                    diagnosticReview?.close()
                    diagnosticReview = DiagnosticReview(activity,store,session) { refreshLibrary() }.also { it.show() }
                }.apply { setTextColor(lime) }, gap(6))
            }
            val misses = session.missedCount
            val stars = session.clips.count { it.isFavourite() }
            val attempts = session.clips.size + misses
            val info = listOfNotNull(
                if (misses > 0) "$misses missed · $attempts ${if (attempts == 1) "attempt" else "attempts"}" else null,
                if (session.excluded.isNotEmpty()) "${session.excluded.size} excluded" else null,
                if (stars > 0) "★ $stars" else null
            )
            if (info.isNotEmpty()) card.addView(text(info.joinToString("  ·  "),14,white),gap(6))
            if (session.clips.isEmpty()) {
                card.addView(text("No ball clips saved",14,muted),gap(6))
                content.addView(card, gap(12))
                return@forEachIndexed
            }
            val line = row()
            val totalText = if (score.scoredBalls > 0) "${score.runs}/${score.wickets}" else "—"
            line.addView(text(totalText, 25, lime, true), weight())
            line.addView(text("${score.overs} overs  ·  ${score.scoredBalls}/${score.totalBalls} scored", 14, white))
            card.addView(line)
            if (score.extras > 0) card.addView(text(score.extraSummary, 13, muted), gap(4))
            val queued = session.clips.count { VisionQueue.pending(it) }
            if (queued > 0) {
                val progress = if (store.activeSession != null) "Analysis queued · resumes after Finish"
                    else "Analysing on device · ${session.clips.size-queued} of ${session.clips.size} complete"
                val progressView = text(progress, 13, lime)
                progressViews[session] = progressView
                card.addView(progressView, gap(6))
            } else if (!dir.verificationMode && score.scoredBalls < score.totalBalls) {
                card.addView(text("Open Review balls to check unscored deliveries.", 13, muted), gap(6))
            }
            if (dir.verificationMode) {
                card.addView(text(verifiedMatchSummary(session.matchEntries()),14,white),gap(6))
            }
            val links = row()
            links.addView(button("Scorecard", false) {
                scoring.showCard(session) { openClip(index, it) }
            }.apply { setTextColor(lime) }, weight())
            links.addView(button("Review balls", false) { openClip(index,0) }, weight().apply { marginStart = dp(8) })
            card.addView(links, gap(8))
            if (videos > 0 && store.activeSession == null && !writing) {
                val videoLinks = row()
                videoLinks.addView(button("Play selection", false) { playlist(index) }, weight())
                videoLinks.addView(button("Create highlights", false) { highlights(session) },
                    weight().apply { marginStart = dp(8) })
                card.addView(videoLinks, gap(8))
            }
            content.addView(card, gap(12))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun savedWheelHand(): BattingHand = BattingHand.entries.firstOrNull {
        it.name == activity.getSharedPreferences("camera", Activity.MODE_PRIVATE).getString("hand", null)
    } ?: BattingHand.RIGHT

    private fun showAnalysis(stats: PracticeOverview = practiceOverview(sessions.toList(), savedWheelHand())) {
        analysisOpen = true
        root.removeAllViews()
        root.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(16), dp(6))
            addView(button("‹  Home", false) { onBack() }.apply {
                contentDescription = "Back to Home"
                setTextColor(lime)
            })
            addView(text("Practice overview", 22, white, true).apply {
                setPadding(dp(10), 0, 0, 0)
                if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        val scroll = ScrollView(activity)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val content = PracticeOverviewView(activity, stats, analysisFilter,
            onFilter = { analysisFilter = it },
            onReplay = { (session, index) ->
                val position = sessions.indexOfFirst { it === session }
                if (position >= 0 && scroll.parent === root) {
                    analysisScrollY = scroll.scrollY
                    openClip(position, index)
                }
            })
        scroll.addView(content)

        // Model comparisons and reading saved labels can take time on a large library.
        // The score, wheel and run filters are already interactive while that work runs.
        if (stats.total.totalBalls == 0) return
        val previousY = analysisScrollY
        val task = analysisWorker.submit {
            val details = try {
                val types = stats.shotTypes(CalibrationSummary(store))
                if (Thread.currentThread().isInterrupted) return@submit
                PracticeDetails(types)
            } catch (_: java.util.concurrent.CancellationException) {
                return@submit
            } catch (error: Exception) {
                android.util.Log.w("PracticeOverview", "Unable to read shot details", error)
                null
            }
            handler.post {
                if (scroll.parent !== root || analysisWorker.isShutdown) return@post
                content.bindDetails(details)
                if (previousY > 0 && scroll.scrollY == 0) {
                    // Restore after the ranking and lower sections have a measured height.
                    content.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                                                    oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                            v.removeOnLayoutChangeListener(this)
                            if (scroll.scrollY == 0) scroll.scrollTo(0, previousY)
                        }
                    })
                }
            }
        }
        scroll.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { task.cancel(true) }
        })
    }

    private fun manageVideos(session: PracticeSession) {
        if (session.clips.any { VisionQueue.pending(it) }) {
            Toast.makeText(activity, "Analysis in progress. Try again when it finishes.", Toast.LENGTH_LONG).show()
            return
        }
        val available = session.clips.indices.filter { session.clips[it].isFile && !session.clips[it].isFavourite() }
        if (available.isEmpty()) {
            toast("All remaining videos are favourites. Unpin a video in replay first.")
            return
        }
        val chosen = mutableSetOf<Int>()
        fun size(bytes: Long) = String.format(Locale.getDefault(), "%.1f MiB", bytes / 1048576.0)
        val items = available.map {
            "Ball ${it + 1}  ·  ${session.displayResult(it) ?: "Unscored"}  ·  ${size(session.clips[it].length())}"
        }.toTypedArray()
        val incomplete = available.any { session.analysis(it) == null }
        val picker = AlertDialog.Builder(activity).setTitle("Select videos")
            .setNegativeButton("Cancel", null).setNeutralButton("Select all", null)
            .setMultiChoiceItems(items, null) { dialog, row, checked ->
                if (checked) chosen.add(available[row]) else chosen.remove(available[row])
                (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = chosen.isNotEmpty()
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).text = if (chosen.size == items.size) "Clear all" else "Select all"
            }.setPositiveButton("Remove") { _, _ ->
                val space = size(chosen.sumOf { session.clips[it].length() })
                val count = if (chosen.size == 1) "1 video" else "${chosen.size} videos"
                val warning = if (incomplete && chosen.any { session.analysis(it) == null })
                    "Some selected videos have no saved analysis. " else ""
                val backup = if (session.directory?.sessionVideos()?.isNotEmpty() == true)
                    " The full recording may still contain these deliveries. Remove it separately in Manage." else ""
                AlertDialog.Builder(activity).setTitle("Remove $count · $space?")
                    .setMessage("${warning}This permanently removes the selected videos. All deliveries, scores, saved analysis and feedback will stay on this phone.$backup")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ ->
                        val removed = store.deleteVideos(session, chosen)
                        Toast.makeText(activity, "Removed $removed of ${chosen.size} videos", Toast.LENGTH_LONG).show()
                        refreshLibrary()
                    }.show()
            }.show()
        picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
        picker.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val all = chosen.size != items.size
            chosen.clear()
            if (all) chosen.addAll(available)
            available.indices.forEach { picker.listView.setItemChecked(it, all) }
            picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = all
            picker.getButton(AlertDialog.BUTTON_NEUTRAL).text = if (all) "Clear all" else "Select all"
        }
    }

    private fun confirmDelete(session: PracticeSession) {
        val pinned = (session.clips + session.excluded).count { it.isFavourite() }
        val warning = "This permanently removes all videos, scores, analysis, feedback and field reports in this session." +
            if (pinned > 0) " This includes $pinned favourite videos." else ""
        AlertDialog.Builder(activity)
            .setTitle("Delete ${session.title}?")
            .setMessage("$warning Files you already exported stay on your device.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                val deleted = try { deleteSession(session) } catch (_: Exception) { false }
                if (deleted) {
                    sessions.remove(session)
                    showLibrary()
                } else {
                    Toast.makeText(activity, "Couldn't delete session. Please try again.", Toast.LENGTH_LONG).show()
                    showLibrary()
                }
            }
            .show()
    }

    private fun toast(value: String) = Toast.makeText(activity,value,Toast.LENGTH_LONG).show()

    private fun reloadLibrary() = refreshLibrary()

    private fun logMiss(dir: java.io.File, delta: Int) {
        if (dir.adjustMisses(delta)) reloadLibrary() else toast("Couldn’t change the missed count")
    }

    private fun recoverMiss(session: PracticeSession) {
        val spots = session.clips.indices.map { "Before ball ${it+1}" } + "At the end"
        AlertDialog.Builder(activity).setTitle("Place a delivery without video")
            .setItems(spots.toTypedArray()) { _, pos ->
                val file = store.recoverMiss(session,pos)
                if (file == null) toast("Couldn’t insert this delivery. Reopen the session and try again.")
                else {
                    reloadLibrary()
                    val index = sessions.indexOfFirst { it.directory == session.directory }
                    if (index < 0) return@setItems
                    val clipIndex = sessions[index].clips.indexOf(file)
                    if (clipIndex < 0) return@setItems
                    openClip(index, clipIndex)
                    if (file.parentFile?.verificationMode == true) matchReview.offer(file,false) {
                        if (selectedSession == index && selectedClip == clipIndex) openClip(index,clipIndex)
                    }
                }
            }.setNegativeButton("Cancel",null).show()
    }

    private fun restore(session: PracticeSession) {
        val hidden = session.excluded
        AlertDialog.Builder(activity).setTitle("Restore to session")
            .setItems(hidden.mapIndexed { n, file ->
                val time = file.name.substringBefore('-').toLongOrNull()?.let {
                    java.text.DateFormat.getTimeInstance().format(java.util.Date(it))
                }
                listOfNotNull("Excluded ${n+1}", time, if (file.isFavourite()) "★" else null).joinToString("  ·  ")
            }.toTypedArray()) { _, n ->
                if (hidden[n].setExcluded(false)) reloadLibrary() else toast("Couldn’t restore this delivery")
            }.setNegativeButton("Cancel",null).show()
    }

    private fun playlist(index: Int) {
        val session = sessions[index]
        val items = session.clips.indices.filter { session.clips[it].isFile }
        val selected = BooleanArray(items.size) { session.clips[items[it]].isFavourite() }
        if (selected.none { it }) selected.fill(true)
        val labels = items.map { i ->
            (if (session.clips[i].isFavourite()) "★  " else "") + "Ball ${i+1}  ·  ${session.displayResult(i) ?: "Unscored"}"
        }
        val dialog = AlertDialog.Builder(activity).setTitle("Play without exporting")
            .setMultiChoiceItems(labels.toTypedArray(),selected) { _,i,checked -> selected[i] = checked }
            .setPositiveButton("Play",null).setNeutralButton("All",null).setNegativeButton("Cancel",null).show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            selected.fill(true)
            items.indices.forEach { dialog.listView.setItemChecked(it,true) }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val queue = items.filterIndexed { i,_ -> selected[i] }
            if (queue.isEmpty()) toast("Choose at least one clip") else {
                dialog.dismiss()
                openClip(index,queue.first(),queue)
            }
        }
    }

    private fun openClip(sessionIndex: Int, clipIndex: Int, queue: List<Int> = emptyList()) {
        if (atHome) homeScrollY = currentScrollY()
        stopPlayer()
        selectedSession = sessionIndex
        selectedClip = clipIndex
        wantsPlayback = true
        root.removeAllViews()
        val session = sessions[sessionIndex]
        val removed = !session.clips[clipIndex].isFile
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        header.addView(button(if (analysisOpen) "‹  Overview" else "‹  Home", false) { onBack() })
        header.addView(text(session.title, 15, white, true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val technique = button("Technique", true) {}
        header.addView(technique)
        root.addView(header)
        val videoFrame = FrameLayout(activity).apply { setBackgroundColor(Color.BLACK) }
        val player = VideoView(activity).apply {
            setAudioFocusRequest(android.media.AudioManager.AUDIOFOCUS_NONE)
        }
        video = player
        videoFrame.addView(player, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        attachWicketGuide(videoFrame, player, session.clips[clipIndex])
        message = text("Loading clip…", 14, white).apply { gravity = Gravity.CENTER }
        videoFrame.addView(message, FrameLayout.LayoutParams(-1, -1))
        root.addView(videoFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(12))
            setBackgroundColor(panel)
        }
        val info = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        clipLabel = text("BALL ${clipIndex + 1} OF ${session.clips.size}", 11, lime, true).apply { letterSpacing = .08f }
        info.addView(clipLabel, LinearLayout.LayoutParams(0, -2, 1f))
        speedButton = button(speedLabel(), false) { cycleSpeed() }.apply {
            minWidth = dp(54)
            setTextColor(lime)
            background = rounded(ink, 12)
        }
        speedButton?.contentDescription = "Playback speed, $speed times"
        fun pauseAt(at: Long) {
            if (prepared) {
                pause()
                try {
                    media?.seekTo(at, MediaPlayer.SEEK_CLOSEST)
                } catch (_: IllegalStateException) { /* Playback stopped. */ }
            }
        }
        val jump = button("Contact", false) {
            session.analysis(clipIndex)?.let { analysis ->
                (analysis.contactMs ?: analysis.deflectionMs ?: analysis.technique?.eventMs)?.let(::pauseAt)
            }
        }.apply {
            visibility = View.GONE
            contentDescription = "Pause at estimated bat contact"
            setTextColor(lime)
        }
        info.addView(jump)
        info.addView(speedButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        controls.addView(info)
        val delay = session.impactDelayMs(clipIndex)
        val captureDescription = when {
            session.clips[clipIndex].nameWithoutExtension.endsWith("-swing") -> "Automatic · Swing detected"
            session.clips[clipIndex].nameWithoutExtension.endsWith("-manual") -> "Manual · Midpoint estimate"
            delay != null -> "Automatic capture · Click to hit: $delay ms"
            session.isAutomatic(clipIndex) -> "Machine click only · No hit detected"
            removed -> "Score only"
            "-restore-" in session.clips[clipIndex].name -> "Recovered from full video"
            session.clips[clipIndex].name.endsWith("-recovered.mp4") -> "Recovered from camera buffer"
            else -> "Manually marked"
        }
        val profile = session.clips[clipIndex].ballProfile()
        val captureInfo = text(captureDescription + (profile?.let { " · " + it.label } ?: ""), 13, muted).apply {
            setPadding(0, dp(4), 0, dp(4))
        }
        val tracking = text("", 13, white, true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val progress = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        elapsed = text("0:00", 12, muted)
        duration = text("0:00", 12, muted)
        progress.addView(elapsed)
        seek = SeekBar(activity).apply {
            max = 0
            contentDescription = "Seek through clip"
            progressTintList = android.content.res.ColorStateList.valueOf(lime)
            thumbTintList = android.content.res.ColorStateList.valueOf(lime)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) {
                        elapsed?.text = time(value)
                        if (!dragging && prepared) try { player.seekTo(value) } catch (_: IllegalStateException) { }
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar) { dragging = true; drawResult?.invoke(0, false) }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    if (prepared) try { player.seekTo(bar.progress) } catch (_: IllegalStateException) { }
                    dragging = false
                }
            })
        }
        progress.addView(seek, LinearLayout.LayoutParams(0, dp(48), 1f))
        progress.addView(duration)
        controls.addView(progress)
        val actions = LinearLayout(activity).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        val order = queue.ifEmpty { session.clips.indices.toList() }
        val pos = order.indexOf(clipIndex)
        val previous = button("Prev", false) { order.getOrNull(pos-1)?.let { openClip(sessionIndex,it,queue) } }
        previous.isEnabled = pos > 0
        previous.alpha = if (previous.isEnabled) 1f else .35f
        fun playbackCell() = LinearLayout.LayoutParams(0, -2, 1f).apply {
            if (actions.childCount > 0) marginStart = dp(6)
        }
        actions.addView(previous, playbackCell())
        actions.addView(button("Replay", false) {
            if (prepared) { wantsPlayback = true; player.seekTo(0); player.start(); playButton?.text = "Pause" }
        }, playbackCell())
        playButton = button("Pause", true) {
            if (prepared) {
                if (player.isPlaying) { pause() }
                else { wantsPlayback = true; player.start(); playButton?.text = "Pause" }
            }
        }
        actions.addView(playButton, playbackCell())
        val next = button("Next", false) { order.getOrNull(pos+1)?.let { openClip(sessionIndex,it,queue) } }
        next.isEnabled = pos < order.lastIndex
        next.alpha = if (next.isEnabled) 1f else .35f
        actions.addView(next, playbackCell())
        controls.addView(actions)
        val matchClip = session.clips[clipIndex]
        val directory = checkNotNull(matchClip.parentFile)
        val badge = text("", 14, white, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(5), dp(10), dp(5))
            visibility = View.GONE
        }
        videoFrame.addView(badge, FrameLayout.LayoutParams(-2, -2))
        var outcome = ReplayOutcome(null, "Unscored")
        var rendered: Pair<ReplayOutcome, Boolean>? = null
        var event: Long? = null
        fun paint(position: Int, playing: Boolean) {
            if (video !== player || !prepared) {
                badge.visibility = View.GONE
                return
            }
            val big = outcome.inCentre(position, seek?.max ?: 0, event, playing)
            if (rendered?.first == outcome && rendered?.second == big) return
            rendered = outcome to big
            badge.visibility = View.VISIBLE
            badge.text = if (big) "${outcome.headline}  ·  ${outcome.source}" else outcome.corner
            badge.contentDescription = outcome.description
            badge.textSize = if (big) 20f else 14f
            val accent = if (outcome.code == "W") Color.rgb(255,147,128) else lime
            badge.background = rounded(if (big) accent else 0xEB09171B.toInt(), 10)
            badge.setTextColor(if (big) ink else if (outcome.code == null) white else accent)
            badge.layoutParams = if (big) FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)
                else FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT or Gravity.TOP).apply {
                    rightMargin = (videoFrame.width - player.right).coerceAtLeast(0) + dp(8)
                    topMargin = player.top + dp(8)
                }
        }
        drawResult = ::paint
        player.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->
            rendered = null
            paint(0, false)
        }
        val shotReview = ShotReviewView(activity,store,session,clipIndex) { pause() }
        fun refreshResult() {
            val entry = if (directory.verificationMode) MatchLedger.records(directory)[matchClip.name] else null
            outcome = replayOutcome(entry, session.outcome(clipIndex), session.isEstimated(clipIndex), session.call(clipIndex), directory.verificationMode)
            event = session.analysis(clipIndex)?.let { it.contactMs ?: it.deflectionMs ?: it.technique?.eventMs }
            paint(0, false)
        }
        controls.addView(shotReview)
        controls.addView(tracking)
        controls.addView(captureInfo)
        val verifyButton = button("Verify outcome", false) {}
        if (directory.verificationMode) {
            fun refreshVerification() {
                refreshResult()
                val value = MatchLedger.records(directory)[matchClip.name]?.actualLabel
                verifyButton.text = value?.let { "Actual · $it · Edit" } ?: "Verify outcome & shot"
            }
            refreshVerification()
            verifyButton.setOnClickListener {
                pause()
                matchReview.offer(matchClip, false) { refreshVerification(); shotReview.refresh() }
            }
            controls.addView(verifyButton, LinearLayout.LayoutParams(-1,-2))
        }
        val callButton = button("Delivery", false) {}.apply {
            setTextColor(lime)
        }
        val scoringRow = LinearLayout(activity).apply { setPadding(0, dp(8), 0, 0) }
        val edit = button("Score ball", true) {}
        val card = button("Scorecard", false) {
            pause()
            store.snapshot(session.clips[clipIndex])?.let { session.scoring = it }
            scoring.showCard(session) { index -> openClip(sessionIndex, index) }
        }
        fun refreshScore() {
            shotReview.refresh()
            refreshResult()
            verifyButton.isEnabled = !VisionQueue.pending(matchClip) || session.analysis(clipIndex) != null
            val call = session.call(clipIndex)
            callButton.text = "Delivery  ·  ${call?.label ?: "Legal"}  ▾"
            edit.isEnabled = call != BallCall.WIDE
            val result = session.result(clipIndex)
            val estimate = session.isEstimated(clipIndex)
            edit.text = when {
                call == BallCall.WIDE -> "Wide  ·  +1"
                result == null -> "Score ball"
                estimate -> "Review  ·  $result"
                else -> "Edit ball  ·  $result"
            }
            val shot = session.shot(clipIndex)
            tracking.text = when {
                call == BallCall.WIDE -> "Wide · 1 extra · Does not count in the over"
                call == BallCall.HEIGHT && shot == null -> "Height no-ball · 1 extra · Score any runs off the bat separately"
                shot != null -> {
                    val status = if (estimate) "Estimated shot" else "Score"
                    val type = if (shot.aerial) "Aerial" else "Ground"
                    if (shot.wicket) "Score  ·  Wicket"
                    else "$status  ·  $type  ·  ${cricketRegion(wheelAngle(shot.angle,session.hand))}  ·  ${shot.distance.roundToInt()} m"
                }
                result != null -> "Score · $result · Runs entered"
                removed && session.analysis(clipIndex) == null -> "No video analysis available"
                session.analysis(clipIndex) == null && store.activeSession != null -> "Analysis starts after Finish"
                session.analysis(clipIndex) == null -> "Tracking ball and bat…"
                session.analysis(clipIndex)?.shot != null -> "Estimate cleared  ·  Score manually"
                session.analysis(clipIndex)?.deflectionMs != null ->
                    session.analysis(clipIndex)!!.reason.substringBefore('.') + " · Score ball for details"
                else -> "Needs review  ·  Tap Score ball for details"
            }
            val totals = session.scorecard()
            card.text = if (directory.verificationMode || totals.scoredBalls == 0) "Scorecard" else "Scorecard  ${totals.runs}/${totals.wickets}"
        }
        val undo = button("Undo last score or delivery call",false) {}.apply { visibility = View.GONE }
        fun remember(before: SessionScoring) {
            val after = session.scoring
            if (before == after) return
            undo.visibility = View.VISIBLE
            undo.setOnClickListener {
                if (store.undoBall(session,clipIndex,before,after)) refreshScore()
                else toast("Score changed since this edit. Reopen the delivery.")
                undo.visibility = View.GONE
            }
        }
        callButton.setOnClickListener {
            pause()
            val choices = listOf(null, BallCall.WIDE, BallCall.HEIGHT)
            val labels = arrayOf("Legal delivery", "Wide  ·  +1 extra", "Height no-ball  ·  +1 extra")
            AlertDialog.Builder(activity).setTitle("Delivery · Ball ${clipIndex + 1}")
                .setSingleChoiceItems(labels, choices.indexOf(session.call(clipIndex))) { dialog, which ->
                    val before = session.scoring
                    if (store.setCall(session, clipIndex, choices[which])) {
                        remember(before)
                        dialog.dismiss()
                        refreshScore()
                    } else Toast.makeText(activity, "Couldn’t save this delivery. Try again.", Toast.LENGTH_LONG).show()
                }.setNegativeButton("Cancel", null).show()
        }
        shotReview.onScore = { edit.performClick() }
        if (directory.verificationMode) shotReview.onVerify = { verifyButton.performClick() }
        else shotReview.onDelivery = { callButton.performClick() }
        edit.setOnClickListener {
            pause()
            val before = session.scoring
            scoring.editShot(session, clipIndex) { remember(before); refreshScore() }
        }
        val frameReview = button("Frame review", false) {
            val analysis = session.analysis(clipIndex) ?: return@button
            pause()
            val aspect = media?.let { if (it.videoHeight > 0) it.videoWidth.toFloat() / it.videoHeight else 1f } ?: 1f
            showFrameReview(activity, session.clips[clipIndex], analysis.poses, aspect, shotReview::openContact)
        }.apply { visibility = View.GONE }
        val reviewRow = LinearLayout(activity)
        if (!directory.verificationMode) reviewRow.addView(callButton, LinearLayout.LayoutParams(0, -2, 1f))
        reviewRow.addView(frameReview, LinearLayout.LayoutParams(0, -2, 1f).apply {
            if (!directory.verificationMode) marginStart = dp(8)
        })
        controls.addView(reviewRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        fun showTracking() {
            refreshScore()
            val analysis = session.analysis(clipIndex)
            val report = session.personalReport(clipIndex)
            frameReview.visibility = if (!removed && analysis != null && analysis.poses.isNotEmpty()) View.VISIBLE else View.GONE
            technique.visibility = if (removed && report == null) View.GONE else View.VISIBLE
            technique.isEnabled = !removed || report != null
            technique.alpha = 1f
            technique.text = if (report == null) "Retry analysis" else "Technique"
            technique.contentDescription = if (report == null) "Retry local technique analysis"
                else "Review technique and coaching, ${report.displayStroke}"
            jump.visibility = View.GONE
            if (analysis == null) {
                if (session.result(clipIndex) == null && session.call(clipIndex) == null) tracking.text = "Tracking unavailable  ·  Score manually"
                return
            }
            jump.visibility = if (analysis.contactMs != null || analysis.deflectionMs != null || analysis.technique?.eventMs != null) View.VISIBLE else View.GONE
            if (analysis.contactMs != null) {
                jump.text = "Contact"
                jump.contentDescription = if (session.scoring.edits[matchClip.name]?.contactMs != null) "Pause at reviewed bat contact" else "Pause at estimated bat contact"
            } else if (analysis.deflectionMs != null) {
                jump.text = "Deflection"
                jump.contentDescription = "Pause at possible deflection"
            } else {
                jump.text = "Marker"
                jump.contentDescription = "Pause at the capture marker"
            }
        }
        shotReview.onChanged = { showTracking() }
        fun requestAnalysis() {
            technique.text = "Analysing…"
            technique.isEnabled = false
            technique.alpha = .75f
            technique.contentDescription = "Analysing technique on this device"
            VisionQueue.request(store, session, clipIndex) {
                if (video === player) showTracking()
            }
        }
        technique.setOnClickListener {
            val report = session.personalReport(clipIndex)
            if (report == null) requestAnalysis()
            else {
                pause()
                val scroll = ScrollView(activity).apply {
                    val confirmed = session.reviews(CalibrationSummary(store), listOf(clipIndex)).single().edits.name
                    addView(TechniqueReportCard(activity, report, confirmed))
                }
                if (removed) {
                    AlertDialog.Builder(activity).setView(scroll).setNegativeButton("Close", null).show()
                    return@setOnClickListener
                }
                val dialog = AlertDialog.Builder(activity)
                    .setView(scroll)
                    .setNegativeButton("Close", null)
                    .setPositiveButton(when {
                        session.analysis(clipIndex)?.contactMs != null -> "View contact"
                        session.analysis(clipIndex)?.deflectionMs != null -> "View deflection"
                        else -> "View marker"
                    }) { _, _ ->
                        pauseAt(report.eventMs)
                    }.create()
                techniqueDialog = dialog
                dialog.setOnDismissListener { if (techniqueDialog === dialog) techniqueDialog = null }
                dialog.show()
                dialog.window?.setBackgroundDrawable(rounded(panel, 18))
            }
        }
        if (session.analysis(clipIndex) != null) showTracking() else refreshScore()
        if (!removed && session.analysis(clipIndex)?.needsReviewRefresh != false) requestAnalysis()
        scoringRow.addView(edit, LinearLayout.LayoutParams(0, -2, 1f))
        scoringRow.addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        controls.addView(scoringRow)
        controls.addView(undo)
        val actionButtons = mutableListOf<View>()
        actionButtons.add(button("Next unresolved  ›",false) {
            val jump = session.nextUnreviewed(clipIndex)
            if (jump == null) toast("All deliveries reviewed")
            else if (jump == clipIndex) toast("Only this ball needs review")
            else openClip(sessionIndex,jump)
        })
        if (!removed) {
            fun pinLabel() = if (matchClip.isFavourite()) "★  Remove favourite" else "☆  Save favourite"
            val pin = button(pinLabel(),false) {}
            pin.setOnClickListener {
                if (matchClip.setFavourite(!matchClip.isFavourite())) pin.text = pinLabel()
                else toast("Couldn’t save favourite")
            }
            actionButtons.add(pin)
        }
        if (store.activeSession != directory && !FieldTestStore.exists(directory)) {
            actionButtons.add(button("Not a delivery",false) {
                pause()
                AlertDialog.Builder(activity).setTitle("Exclude ball ${clipIndex+1}?")
                    .setMessage("Keep the clip but remove it from scores and analysis. Restore it from Manage.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Exclude") { _,_ ->
                        if (matchClip.setExcluded(true)) onBack() else toast("Couldn’t exclude this delivery")
                    }.show()
            })
        }
        actionButtons.chunked(2).forEach { pair ->
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { position, action ->
                row.addView(action, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (position > 0) marginStart = dp(8)
                })
            }
            controls.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        // Keep the video visible and the last action reachable on small displays and large text.
        val lower = ScrollView(activity).apply { addView(controls) }
        root.addView(lower, LinearLayout.LayoutParams(-1,0,1.55f))
        if (removed) {
            videoFrame.removeAllViews()
            val notice = if (matchClip.name.endsWith("-scoreonly.mp4")) "Missed ball · No video" else "Video removed"
            videoFrame.addView(text("$notice\nBall ${clipIndex + 1} of ${session.clips.size}", 18, muted, true)
                .apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1,-1))
            info.visibility = View.GONE
            progress.visibility = View.GONE
            actions.getChildAt(1).visibility = View.GONE
            playButton?.visibility = View.GONE
            technique.isEnabled = session.personalReport(clipIndex) != null
            if (!technique.isEnabled) technique.visibility = View.GONE
            return
        }
        player.setOnPreparedListener { mp ->
            if (video !== player) return@setOnPreparedListener
            media = mp
            prepared = true
            message?.visibility = View.GONE
            seek?.max = mp.duration.coerceAtLeast(0)
            duration?.text = time(mp.duration)
            paint(0, false)
            applySpeed()
            if (wantsPlayback) player.start()
            playButton?.text = if (wantsPlayback) "Pause" else "Play"
        }
        player.setOnCompletionListener {
            if (video === player) {
                if (queue.isNotEmpty() && pos < queue.lastIndex) {
                    openClip(sessionIndex,queue[pos+1],queue)
                    return@setOnCompletionListener
                }
                wantsPlayback = false
                playButton?.text = "Play"
                paint(0, false)
                seek?.progress = seek?.max ?: 0
            }
        }
        player.setOnErrorListener { _, _, _ ->
            if (video !== player) return@setOnErrorListener true
            prepared = false
            badge.visibility = View.GONE
            wantsPlayback = false
            message?.apply { text = "This clip couldn't be played."; visibility = View.VISIBLE }
            playButton?.text = "Play"
            true
        }
        player.setVideoPath(session.clips[clipIndex].absolutePath)
        handler.post(ticker)
    }

    private fun cycleSpeed() {
        val previousSpeed = speed
        speed = when (speed) { 1f -> .25f; .25f -> .5f; else -> 1f }
        speedButton?.text = speedLabel()
        speedButton?.contentDescription = "Playback speed, $speed times"
        applySpeed(previousSpeed)
    }

    private fun speedLabel() = when (speed) { .25f -> "0.25×"; .5f -> "0.5×"; else -> "1×" }

    private fun applySpeed(previousSpeed: Float = 1f) {
        val mp = media ?: return
        try {
            val wasPlaying = mp.isPlaying
            mp.playbackParams = mp.playbackParams.setSpeed(speed)
            if (!wasPlaying) mp.pause()
        } catch (_: RuntimeException) {
            speed = previousSpeed
            speedButton?.text = speedLabel()
            speedButton?.contentDescription = "Playback speed, $speed times"
        }
    }

    private fun stopPlayer() {
        techniqueDialog?.dismiss()
        techniqueDialog = null
        drawResult = null
        handler.removeCallbacks(ticker)
        wantsPlayback = false
        val oldVideo = video
        video = null
        try { oldVideo?.stopPlayback() } catch (_: IllegalStateException) { }
        media = null
        prepared = false
        dragging = false
        seek = null
        elapsed = null
        duration = null
        playButton = null
        speedButton = null
        clipLabel = null
        message = null
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        includeFontPadding = true
    }
    private fun button(label: String, primary: Boolean, click: () -> Unit) = text(label, 14, if (primary) ink else white, true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(8), 0, dp(8), 0)
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x3399bbbb),
            rounded(if (primary) lime else Color.rgb(32, 62, 66), 12).apply {
                if (!primary) setStroke(dp(1), Color.rgb(62, 98, 98))
            }, rounded(white,12)
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { click() }
    }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density + .5f).toInt()
    private fun time(ms: Int): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
    }
}
