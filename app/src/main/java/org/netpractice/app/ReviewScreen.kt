package org.netpractice.app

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

    /** Returns true when the player handled back by returning to the library. */
    fun onBack(): Boolean {
        if (selectedSession < 0) return false
        showLibrary()
        return true
    }

    fun pause() {
        wantsPlayback = false
        drawResult?.invoke(0, false)
        try { video?.pause() } catch (_: IllegalStateException) { }
        playButton?.text = "Play"
    }

    private val scoring = ScoreReview(activity, store)
    private var techniqueDialog: AlertDialog? = null

    fun release() { scoring.close(); stopPlayer() }

    val atHome get() = selectedSession < 0

    fun refreshLibrary() {
        if (selectedSession >= 0) return
        val y = (root.getChildAt(1) as? ScrollView)?.scrollY ?: 0
        sessions.clear()
        sessions.addAll(store.sessions())
        showLibrary()
        val scroll = root.getChildAt(1) as ScrollView
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun showLibrary() {
        if (selectedSession >= 0) {
            sessions.clear()
            sessions.addAll(store.sessions())
        }
        stopPlayer()
        selectedSession = -1
        speed = 1f
        root.removeAllViews()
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
        val mine = sessions.filterNot { it.guest }
        val personal = mine.filterNot { it.clips.firstOrNull()?.parentFile?.verificationMode == true }
        val matches = mine.filter { it.clips.firstOrNull()?.parentFile?.verificationMode == true }
        val actuals = matches.flatMap { match ->
            val records = MatchLedger.records(checkNotNull(match.clips.first().parentFile))
            match.clips.mapNotNull { records[it.name]?.actual }
        }
        val total = practiceTotals(personal)
        val overview = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18),dp(12),dp(18),dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(23,63,59),panel)).apply { cornerRadius = dp(22).toFloat() }
        }
        val hero = row()
        val runs = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        runs.addView(text("PRACTICE RUNS", 12, lime, true).apply { letterSpacing = .1f })
        runs.addView(text(if (total.scoredBalls == 0) "—" else total.runs.toString(), 46, white, true))
        runs.addView(text("Fours  ${total.fours}   ·   Sixes  ${total.sixes}", 14, muted))
        hero.addView(runs, weight())
        val displayHand = aggregateWheelHand(personal.map { it.hand }, savedWheelHand())
        val shots = ArrayList<Shot>()
        val results = ArrayList<String>()
        for (session in personal) for (index in session.clips.indices) {
            val shot = session.shot(index) ?: continue
            shots.add(shot.copy(angle = aggregateWheelAngle(shot.angle, session.hand, displayHand), distance = 100 * shot.distance / (session.boundaryMeters ?: DEFAULT_BOUNDARY_METERS)))
            results.add(session.result(index).orEmpty())
        }
        hero.addView(WagonWheelView(activity).apply {
            battingHand = displayHand
            bind(100, emptyList(), shots, results)
            contentDescription = "Practice wagon wheel, ${shots.size} shots scaled to each boundary. ${wheelDirectionDescription(displayHand)}"
        }, LinearLayout.LayoutParams(dp(144),dp(144)).apply { marginEnd = -dp(4) })
        overview.addView(hero)
        overview.addView(View(activity).apply { setBackgroundColor(0x334fc9ac) }, LinearLayout.LayoutParams(-1,dp(1)))
        val metrics = row()
        for ((name, value) in listOf("Sessions" to personal.size, "Balls" to total.totalBalls,
                "Overs" to total.overs, "Outs" to total.wickets)) {
            metrics.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(text(value.toString(), 21, white, true))
                addView(text(name, 13, muted))
            }, weight())
        }
        overview.addView(metrics, gap(12))
        val estimates = personal.sumOf { session -> session.clips.indices.count { session.isEstimated(it) } }
        if (total.totalBalls > 0) overview.addView(text(
            "${total.scoredBalls} of ${total.totalBalls} scored" +
                if (estimates > 0) "  ·  $estimates estimated" else "", 12, muted
        ).apply { gravity = Gravity.CENTER }, gap(12))
        if (total.extras > 0) overview.addView(text(total.extraSummary, 13, white).apply { gravity = Gravity.CENTER }, gap(8))
        if (matches.isNotEmpty()) overview.addView(text(
            "Match sessions · ${matches.size}\n" + verifiedSummary(actuals), 14, white),gap(12))
        overview.addView(text("View practice analysis  ›",14,lime,true).apply { gravity = Gravity.CENTER },gap(10))
        overview.isFocusable = true
        overview.setOnClickListener { showAnalysis(personal, shots, results) }
        content.addView(overview)
        val actions = row()
        actions.addView(button(if (store.activeSession == null) "+  New session" else "Paused session", true, onExit),
            LinearLayout.LayoutParams(0,dp(52),1.55f))
        actions.addView(button("Accuracy", false) { showAccuracy(activity, store) { file ->
            val i = sessions.indexOfFirst { file in it.clips }
            if (i >= 0) openClip(i, sessions[i].clips.indexOf(file))
        } }.apply {
            background = rounded(panel, 12)
        }, LinearLayout.LayoutParams(0,dp(52),1f).apply { marginStart = dp(10) })
        content.addView(actions, gap(14))
        val heading = row()
        heading.addView(text("Sessions", 22, white, true), weight())
        if (store.activeSession == null && sessions.any { session -> session.clips.any { it.isFile } }) {
            heading.addView(button("Create highlights", false) { highlights(null) }.apply {
                setTextColor(lime)
                background = rounded(panel, 12)
            })
        }
        content.addView(heading, gap(24))
        if (sessions.isEmpty()) {
            content.addView(text("Start your first session to see scores, shot analysis and replays here.", 15, muted), gap(10))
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
            if (dir == store.activeSession) top.addView(text("Paused",14,lime,true))
            else top.addView(button("Manage", false) {
                val actions = linkedMapOf<String, () -> Unit>()
                if (videos > 0) {
                    if (store.activeSession == null) actions["Create highlights"] = { highlights(session) }
                    actions["Delete videos only"] = { manageVideos(session) }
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
                if (session.clips.isEmpty()) {
                    card.addView(text("No clips saved",14,muted),gap(6))
                    content.addView(card, gap(12))
                    return@forEachIndexed
                }
            }
            val line = row()
            val totalText = if (score.scoredBalls == 0) "—" else "${score.runs}/${score.wickets}"
            line.addView(text((if (dir.verificationMode) "Virtual " else "") + totalText,
                if (dir.verificationMode) 17 else 25, lime, true), weight())
            line.addView(text("${score.overs} overs  ·  ${score.scoredBalls}/${score.totalBalls} scored", 14, white))
            card.addView(line)
            if (score.extras > 0) card.addView(text(score.extraSummary, 13, muted), gap(4))
            val queued = session.clips.count { VisionQueue.pending(it) }
            if (queued > 0) {
                val progress = if (store.activeSession != null) "Analysis queued · resumes after Finish"
                    else "Analysing on device · ${session.clips.size-queued} of ${session.clips.size} complete"
                card.addView(text(progress, 13, lime), gap(6))
            }
            if (dir.verificationMode) {
                val records = MatchLedger.records(dir)
                card.addView(text(verifiedSummary(session.clips.mapNotNull { records[it.name]?.actual }),14,white),gap(6))
            }
            val sets = session.practiceSets()
            sets.lastOrNull()?.let { latest ->
                card.addView(button("Drill · ${latest.summary}  ›", false) {
                    showDrills(session,index,sets)
                }.apply { setTextColor(lime) }, gap(6))
            }
            val links = row()
            links.addView(button("Scorecard", false) {
                scoring.showCard(session) { openClip(index, it) }
            }.apply { setTextColor(lime) }, weight())
            links.addView(button("Review balls  ›", false) { openClip(index,0) }, weight())
            card.addView(links, gap(8))
            content.addView(card, gap(12))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun showDrills(session: PracticeSession, index: Int, sets: List<DrillSet>) {
        val dir = checkNotNull(session.clips.first().parentFile)
        val labels = dir.shotLabels()
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20),dp(8),dp(20),dp(12))
        }
        val dialog = AlertDialog.Builder(activity).setTitle("12-ball drills")
            .setView(ScrollView(activity).apply { addView(layout) }).setNegativeButton("Close",null).create()
        layout.addView(text("Matched means you labelled the target shot. It does not rate execution. Tap a ball to review it.",14,muted))
        sets.forEachIndexed { n, set ->
            layout.addView(text("Set ${n+1} · ${set.summary}",16,lime,true).apply { setPadding(0,dp(16),0,dp(6)) })
            if (store.activeSession == null) layout.addView(button("Repeat ${set.target} next practice",false) {
                val hand = session.hand ?: return@button
                if (store.selectDrill(hand,set.target)) {
                    dialog.dismiss()
                    Toast.makeText(activity,"Saved for your next ${hand.label.lowercase()} nets session",Toast.LENGTH_LONG).show()
                }
            })
            set.balls.forEach { ball ->
                layout.addView(button("Ball ${ball+1}  ·  ${labels[session.clips[ball].name] ?: "Label shot"}  ›",false) {
                    dialog.dismiss()
                    openClip(index,ball)
                }.apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL })
            }
        }
        dialog.show()
    }

    private fun savedWheelHand(): BattingHand = BattingHand.entries.firstOrNull {
        it.name == activity.getSharedPreferences("camera", Activity.MODE_PRIVATE).getString("hand", null)
    } ?: BattingHand.RIGHT

    private fun showAnalysis(personal: List<PracticeSession>, shots: List<Shot>, results: List<String>) {
        val displayHand = aggregateWheelHand(personal.map { it.hand }, savedWheelHand())
        val total = practiceTotals(personal)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18),dp(8),dp(18),dp(18))
        }
        fun line(label: String, size: Int = 14, color: Int = white) {
            content.addView(text(label,size,color,size > 14).apply { setPadding(0,dp(6),0,dp(4)) })
        }
        fun rate(value: Double, denominator: Int, suffix: String = "") =
            if (denominator == 0) "—" else String.format(Locale.getDefault(), "%.1f",value / denominator) + suffix
        val runs = if (total.runs == 1) "1 run" else "${total.runs} runs"
        val outs = if (total.wickets == 1) "1 out" else "${total.wickets} outs"
        line("$runs  ·  $outs  ·  ${total.overs} overs",18,lime)
        val count = if (personal.size == 1) "1 session" else "${personal.size} sessions"
        val balls = if (total.totalBalls == 1) "1 ball" else "${total.totalBalls} balls"
        line("$count  ·  $balls  ·  ${total.scoredBalls} scored",14,muted)
        lateinit var report: AlertDialog
        var selected: WheelGroup? = null
        fun openZone(zone: Int) {
            val balls = personal.flatMap { session -> session.clips.indices.filter { i ->
                selected.includes(session.result(i)) && session.shot(i)?.let { !it.wicket && wheelZone(wheelAngle(it.angle, session.hand)) == zone } == true
            }.map { i -> session to i } }
            if (balls.isEmpty()) {
                Toast.makeText(activity,"No plotted shots in this sector",Toast.LENGTH_SHORT).show()
                return
            }
            val items = balls.map { (session, i) ->
                "${session.title} · Ball ${i+1} · ${session.result(i)}" + if (session.clips[i].exists()) "" else " · Video removed"
            }.toTypedArray()
            AlertDialog.Builder(activity).setTitle("${zones[zone]} · ${items.size} shots")
                .setItems(items) { _, which ->
                    val (session,i) = balls[which]
                    val position = sessions.indexOfFirst { it.clips == session.clips }
                    if (position >= 0) { report.dismiss(); openClip(position,i) }
                }.setNegativeButton("Back",null).show()
        }
        val directionRows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun updateDirections(group: WheelGroup?) {
            selected = group
            directionRows.removeAllViews()
            zones.forEachIndexed { sector, label ->
                val indices = shots.indices.filter { group.includes(results[it]) && !shots[it].wicket &&
                    wheelZone(wheelAngle(shots[it].angle, displayHand)) == sector }
                val sectorRuns = indices.sumOf { results[it].toIntOrNull() ?: 0 }
                val ballText = if (indices.size == 1) "1 ball" else "${indices.size} balls"
                val runText = if (sectorRuns == 1) "1 run" else "$sectorRuns runs"
                val row = if (indices.isEmpty()) text("$label   ·   $ballText",14,muted).apply { setPadding(0,dp(6),0,dp(4)) }
                    else button("$label   ·   $ballText   ·   $runText  ›",false) { openZone(sector) }
                directionRows.addView(row, LinearLayout.LayoutParams(-1,-2))
            }
        }
        if (shots.isEmpty()) line("Score a ball in a personal session to plot your first shot.")
        else {
            val wheel = WagonWheelView(activity).apply {
                battingHand = displayHand
                bind(100,emptyList(),shots,results)
                onShot = { angle, _ -> openZone(wheelZone(wheelAngle(angle, displayHand))) }
                contentDescription = "${wheelDirectionDescription(displayHand)} Use the sector buttons below to open replays."
            }
            content.addView(wheel, LinearLayout.LayoutParams(-1,-2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            line("Tap a sector for replays. The ring is each session’s boundary.",13,muted)
            if (personal.map { it.hand ?: BattingHand.RIGHT }.distinct().size > 1)
                line("Mixed batting hands are aligned by off and leg side.",13,muted)
            content.addView(wheelLegend(activity, wheel, results, ::updateDirections))
        }
        line("Scoring shots",18,lime)
        content.addView(AnalysisBars(activity, listOf("Dots" to results.count { it == "0" },
            "1–3" to results.count { it in listOf("1", "2", "3") }, "Fours" to total.fours,
            "Sixes" to total.sixes, "Wickets" to total.wickets)))
        line("Batting summary",18,lime)
        if (total.extras > 0) line(total.extraSummary,14,white)
        line("Strike rate  ${rate(100.0*total.runs,total.scoredBalls-total.wides)}     Average  ${rate(total.runs.toDouble(),total.wickets)}")
        line("Fours  ${total.fours}    Sixes  ${total.sixes}    Dots  ${results.count { it == "0" }}")
        line("Virtual ground  ${shots.count { !it.aerial }}    Aerial  ${shots.count { it.aerial }}")
        line("Runs from boundaries  ${rate(100.0*(4*total.fours+6*total.sixes),total.runs,"%")}")
        val estimates = personal.sumOf { session -> session.clips.indices.count { session.isEstimated(it) } }
        line("$estimates estimated  ·  ${total.totalBalls-total.scoredBalls} unscored",14,muted)
        if (shots.isNotEmpty()) {
            line("Shot direction",18,lime)
            content.addView(directionRows)
        }
        if (personal.isNotEmpty()) {
            line("Shot types",18,lime)
            val drills = CalibrationSummary(store)
            val reviews = personal.flatMap { it.reviews(drills) }
            val families = reviews.groupingBy { it.name }.eachCount()
            content.addView(AnalysisBars(activity, families.toList().sortedByDescending { it.second }))
            line("${reviews.count { it.edits.name != null }} verified by you. Other labels are estimates or unclassified.",13,muted)
            line("Timing, flight and power",18,lime)
            line(reviews.reviewSummary())
            line("Includes estimates and edits. Missing readings are excluded.",13,muted)
            content.addView(WeightTransferView(activity, reviews.mapNotNull { it.transfer }))
            line("Batting hand",18,lime)
            personal.groupBy { it.hand }.forEach { (hand, entries) ->
                val card = practiceTotals(entries)
                line("${hand?.label ?: "Earlier sessions"}   ·   ${card.runs}/${card.wickets}   ·   ${card.overs} overs")
            }
        }
        line("Guest and match sessions are excluded. Overs count six legal balls. Strike rate excludes wides and extras. Average uses runs per dismissal.",13,muted)
        report = AlertDialog.Builder(activity).setTitle("Practice analysis")
            .setView(ScrollView(activity).apply { addView(content) })
            .setPositiveButton("Close", null).show()
    }

    private fun manageVideos(session: PracticeSession) {
        if (session.clips.any { VisionQueue.pending(it) }) {
            Toast.makeText(activity, "Analysis in progress. Try again when it finishes.", Toast.LENGTH_LONG).show()
            return
        }
        val available = session.clips.indices.filter { session.clips[it].isFile }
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
                AlertDialog.Builder(activity).setTitle("Remove $count · $space?")
                    .setMessage("${warning}This permanently removes the selected videos. All deliveries, scores, saved analysis and feedback will stay on this phone.")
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
        val warning = if (session.clips.isEmpty()) "This permanently removes the field test, its logged deliveries and report."
            else "This permanently removes the session, including all videos, scores, analysis, feedback and any field test report."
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

    private fun openClip(sessionIndex: Int, clipIndex: Int) {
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
        header.addView(button("‹  Home", false) { showLibrary() })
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
        speedButton = button(speedLabel(), false) { cycleSpeed() }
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
        info.addView(speedButton)
        controls.addView(info)
        val delay = session.impactDelayMs(clipIndex)
        val captureDescription = when {
            session.clips[clipIndex].nameWithoutExtension.endsWith("-swing") -> "Automatic · Swing detected"
            session.clips[clipIndex].nameWithoutExtension.endsWith("-manual") -> "Manual · Midpoint estimate"
            delay != null -> "Automatic capture · Click to hit: $delay ms"
            session.isAutomatic(clipIndex) -> "Machine click only · No hit detected"
            else -> "Manual capture"
        }
        val profile = session.clips[clipIndex].ballProfile()
        controls.addView(text(captureDescription + (profile?.let { " · " + it.label } ?: ""), 13, muted).apply {
            setPadding(0, dp(4), 0, dp(4))
        })
        val tracking = text("", 13, white, true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        controls.addView(tracking)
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
        val previous = button("Prev", false) { if (selectedClip > 0) openClip(selectedSession, selectedClip - 1) }
        previous.isEnabled = clipIndex > 0
        previous.alpha = if (previous.isEnabled) 1f else .35f
        actions.addView(previous, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(button("Replay", false) {
            if (prepared) { wantsPlayback = true; player.seekTo(0); player.start(); playButton?.text = "Pause" }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        playButton = button("Pause", true) {
            if (prepared) {
                if (player.isPlaying) { pause() }
                else { wantsPlayback = true; player.start(); playButton?.text = "Pause" }
            }
        }
        actions.addView(playButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        val next = button("Next", false) { if (selectedClip < session.clips.lastIndex) openClip(selectedSession, selectedClip + 1) }
        next.isEnabled = clipIndex < session.clips.lastIndex
        next.alpha = if (next.isEnabled) 1f else .35f
        actions.addView(next, LinearLayout.LayoutParams(0, dp(48), 1f))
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
            badge.contentDescription = outcome.code?.let { "${matchOutcomes[it]}, ${outcome.source}" } ?: outcome.source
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
        fun refreshResult() {
            val entry = if (directory.verificationMode) MatchLedger.records(directory)[matchClip.name] else null
            outcome = replayOutcome(entry, session.outcome(clipIndex), session.isEstimated(clipIndex), session.call(clipIndex))
            event = session.analysis(clipIndex)?.let { it.contactMs ?: it.deflectionMs ?: it.technique?.eventMs }
            paint(0, false)
        }
        val shotReview = ShotReviewView(activity,store,session,clipIndex) { pause() }
        controls.addView(shotReview)
        val verifyButton = button("Verify outcome", false) {}
        if (directory.verificationMode) {
            fun refreshVerification() {
                refreshResult()
                val value = MatchLedger.records(directory)[matchClip.name]?.actual
                verifyButton.text = value?.let { "Actual · ${matchOutcomes[it]} · Edit" } ?: "Verify outcome & shot"
            }
            refreshVerification()
            verifyButton.setOnClickListener {
                pause()
                matchReview.offer(matchClip, false) { refreshVerification(); shotReview.refresh() }
            }
            controls.addView(verifyButton, LinearLayout.LayoutParams(-1,dp(48)))
        }
        val callButton = button("Delivery", false) {}.apply {
            setTextColor(lime)
            background = rounded(panel, 12)
        }
        if (!directory.verificationMode) controls.addView(callButton, LinearLayout.LayoutParams(-1,-2))
        val scoringRow = LinearLayout(activity).apply { setPadding(0, dp(8), 0, 0) }
        val edit = button("Score ball", true) {}
        val card = button("Scorecard", false) {
            pause()
            store.snapshot(session.clips[clipIndex])?.let { session.scoring = it }
            scoring.showCard(session) { index -> openClip(sessionIndex, index) }
        }
        fun refreshScore() {
            refreshResult()
            shotReview.refresh()
            verifyButton.isEnabled = session.analysis(clipIndex) != null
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
                    val status = if (estimate) "Virtual estimate" else "Virtual score"
                    val type = if (shot.aerial) "Aerial" else "Ground"
                    if (shot.wicket) "Virtual score  ·  Wicket"
                    else "$status  ·  $type  ·  ${zones[wheelZone(wheelAngle(shot.angle,session.hand))]}  ·  ${shot.distance.roundToInt()} m"
                }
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
        callButton.setOnClickListener {
            pause()
            val choices = listOf(null, BallCall.WIDE, BallCall.HEIGHT)
            val labels = arrayOf("Legal delivery", "Wide  ·  +1 extra", "Height no-ball  ·  +1 extra")
            AlertDialog.Builder(activity).setTitle("Delivery · Ball ${clipIndex + 1}")
                .setSingleChoiceItems(labels, choices.indexOf(session.call(clipIndex))) { dialog, which ->
                    if (store.setCall(session, clipIndex, choices[which])) {
                        dialog.dismiss()
                        refreshScore()
                    } else Toast.makeText(activity, "Couldn’t save this delivery. Try again.", Toast.LENGTH_LONG).show()
                }.setNegativeButton("Cancel", null).show()
        }
        shotReview.onChanged = { refreshScore() }
        edit.setOnClickListener {
            pause()
            scoring.editShot(session, clipIndex) { refreshScore() }
        }
        var tracks: TrackingOverlay? = null
        var tracksButton: TextView? = null
        val frameReview = button("Frame review", false) {
            val analysis = session.analysis(clipIndex) ?: return@button
            pause()
            val aspect = media?.let { if (it.videoHeight > 0) it.videoWidth.toFloat() / it.videoHeight else 1f } ?: 1f
            showFrameReview(activity, session.clips[clipIndex], analysis.poses, aspect)
        }.apply { visibility = View.GONE }
        controls.addView(frameReview, LinearLayout.LayoutParams(-1, dp(48)))
        fun showTracking() {
            refreshScore()
            val analysis = session.analysis(clipIndex)
            val report = session.personalReport(clipIndex)
            frameReview.visibility = if (!removed && analysis != null && analysis.poses.isNotEmpty()) View.VISIBLE else View.GONE
            technique.isEnabled = true
            technique.alpha = 1f
            technique.text = if (report == null) "Retry analysis" else "Technique"
            technique.contentDescription = if (report == null) "Retry local technique analysis"
                else "Review technique and coaching, ${report.displayStroke}"
            if (analysis == null) {
                if (session.shot(clipIndex) == null && session.call(clipIndex) == null) tracking.text = "Tracking unavailable  ·  Score manually"
                return
            }
            tracks?.let { videoFrame.removeView(it) }
            tracksButton?.let { videoFrame.removeView(it) }
            jump.visibility = if (analysis.contactMs != null || analysis.deflectionMs != null || report != null) View.VISIBLE else View.GONE
            if (analysis.deflectionMs != null) {
                jump.text = "Deflection"
                jump.contentDescription = "Pause at possible deflection"
            } else if (analysis.contactMs == null) {
                jump.text = "Marker"
                jump.contentDescription = "Pause at the capture marker"
            } else {
                jump.text = "Contact"
                jump.contentDescription = "Pause at estimated bat contact"
            }
            if (analysis.ball.isEmpty() && analysis.bat.isEmpty() && analysis.poses.isEmpty()) return
            val overlay = TrackingOverlay(activity, analysis, player)
            tracks = overlay
            videoFrame.addView(overlay, 1, FrameLayout.LayoutParams(-1, -1))
            val toggle = button("Hide tracks", false) {}.apply {
                background = rounded(0xBB09171B.toInt(), 8)
                setTextColor(lime)
                textSize = 12f
                setOnClickListener {
                    val visible = overlay.visibility == View.VISIBLE
                    overlay.visibility = if (visible) View.INVISIBLE else View.VISIBLE
                    text = if (visible) "Show tracks" else "Hide tracks"
                }
            }
            tracksButton = toggle
            videoFrame.addView(toggle, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.TOP))
        }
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
                        session.analysis(clipIndex)?.deflectionMs != null -> "View deflection"
                        session.analysis(clipIndex)?.contactMs != null -> "View contact"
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
        scoringRow.addView(card, LinearLayout.LayoutParams(0, -2, 1.2f))
        controls.addView(scoringRow)
        if (!removed && store.activeSession == null && session.clips.count { it.isFile } > 1) {
            controls.addView(button("Compare two shots  ›",false) {
                pause()
                showShotComparison(activity, session, clipIndex)
            }.apply { setTextColor(lime) }, LinearLayout.LayoutParams(-1,dp(48)))
        }
        // Keep the video visible and the last action reachable on small displays and large text.
        val lower = ScrollView(activity).apply { addView(controls) }
        root.addView(lower, LinearLayout.LayoutParams(-1,0,1.55f))
        if (removed) {
            videoFrame.removeAllViews()
            videoFrame.addView(text("Video removed\nBall ${clipIndex + 1} of ${session.clips.size}", 18, muted, true)
                .apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1,-1))
            info.visibility = View.GONE
            progress.visibility = View.GONE
            actions.getChildAt(1).visibility = View.GONE
            playButton?.visibility = View.GONE
            technique.isEnabled = session.analysis(clipIndex)?.technique != null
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
            rounded(if (primary) lime else Color.TRANSPARENT,12), rounded(white,12)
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
