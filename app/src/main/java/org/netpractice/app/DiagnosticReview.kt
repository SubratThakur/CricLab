package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaPlayer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/** Only opens completed sessions. The timeline never captures screen contents or microphone audio. */
internal class DiagnosticReview(
    private val activity: Activity, private val store: SessionStore,
    private val session: PracticeSession, private val refresh: () -> Unit
) {
    private val dir = requireNotNull(session.directory)
    private val worker = Executors.newSingleThreadExecutor()
    private val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar)
    private val lime = Color.rgb(197,249,101)
    private val ink = Color.rgb(9,23,27)
    private val text = Color.rgb(233,242,240)
    private val muted = Color.rgb(180,204,205)
    private val video = VideoView(activity)
    private val seek = SeekBar(activity)
    private val clock = label("0:00", 13)
    private val playerRow = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private val play = button("Play")
    private val recover = button("Save missed ball")
    private val timeline = ListView(activity)
    private val audit = label("Checking the recording…", 14)
    private val summary = label("Reading capture log…", 15)
    private val parts = dir.sessionVideos()
    private val choose = button("Recording")
    private var selected = 0
    private var events = emptyList<DiagnosticEntry>()
    private var prepared = false
    private var saving = false
    private var revision = 0
    private var currentMs = 0
    private var media: MediaPlayer? = null
    private var task: java.util.concurrent.Future<*>? = null

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density + .5f).toInt()
    private fun label(value: String, size: Int = 14, colour: Int = text) = TextView(activity).apply {
        this.text = value
        textSize = size.toFloat()
        setTextColor(colour)
        setPadding(dp(6),dp(5),dp(6),dp(5))
    }
    private fun button(value: String) = Button(activity).apply {
        text = value
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(48)
        setTextColor(lime)
    }
    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private fun weight() = LinearLayout.LayoutParams(0,-2,1f)
    private fun stamp(ms: Long) = String.format(Locale.getDefault(), "%d:%02d", ms / 60000, ms / 1000 % 60)
    private fun showTime(pos: Int) {
        currentMs = pos
        clock.text = stamp(pos.toLong()) + " / " + stamp(seek.max.toLong())
        seek.progress = pos
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!prepared || !dialog.isShowing || !video.isPlaying) return
            showTime(video.currentPosition)
            video.postDelayed(this, 180)
        }
    }
    fun pause() {
        video.removeCallbacks(tick)
        if (prepared) video.pause()
        play.text = "Play"
    }
    fun close() = dialog.dismiss()

    private fun jump(ms: Int) {
        if (!prepared) return
        pause()
        val position = ms.coerceIn(0, seek.max)
        runCatching { media?.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST) }
        showTime(position)
    }

    fun show() {
        val panel = column().apply {
            setPadding(dp(12),dp(8),dp(12),dp(10))
            setBackgroundColor(ink)
        }
        panel.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("Capture review",21).apply { setTypeface(typeface, Typeface.BOLD) }, weight())
            addView(button("Close").apply { setOnClickListener { if (!saving) close() } })
        })
        panel.addView(choose)
        choose.visibility = if (parts.size > 1) View.VISIBLE else View.GONE
        choose.setOnClickListener {
            pause()
            AlertDialog.Builder(activity).setTitle("Recording after each start")
                .setItems(parts.indices.map { "Part ${it+1}" }.toTypedArray()) { _, i -> load(i) }
                .setNegativeButton("Cancel",null).show()
        }
        val frame = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            addView(video, FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
        }
        panel.addView(frame, LinearLayout.LayoutParams(-1,0,1f))
        playerRow.addView(play)
        playerRow.addView(seek,weight())
        playerRow.addView(clock)
        panel.addView(playerRow)
        panel.addView(recover,LinearLayout.LayoutParams(-1,-2))
        recover.setOnClickListener { confirmRecovery() }
        recover.isEnabled = false
        play.isEnabled = false
        play.setOnClickListener {
            if (video.isPlaying) pause() else {
                if (currentMs >= seek.max - 100) jump(0)
                video.start()
                play.text = "Pause"
                video.removeCallbacks(tick)
                video.postDelayed(tick,100)
            }
        }
        seek.contentDescription = "Seek through full session"
        seek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) = pause()
            override fun onStopTrackingTouch(bar: SeekBar) = jump(bar.progress)
            override fun onProgressChanged(bar: SeekBar, pos: Int, fromUser: Boolean) {
                if (fromUser) jump(pos)
            }
        })
        if (parts.isEmpty()) {
            frame.visibility = View.GONE
            playerRow.visibility = View.GONE
            recover.visibility = View.GONE
        }
        val header = column().apply {
            addView(summary)
            addView(audit)
            addView(label("Capture log",17,lime))
        }
        timeline.addHeaderView(header, null, false)
        timeline.dividerHeight = dp(1)
        panel.addView(timeline, LinearLayout.LayoutParams(-1,0,1.15f))
        dialog.setContentView(FrameLayout(activity).apply {
            fitsSystemWindows = true
            setBackgroundColor(ink)
            addView(panel)
        })
        dialog.setOnDismissListener {
            pause()
            video.stopPlayback()
            revision++
            worker.shutdownNow()
        }
        dialog.show()
        worker.execute {
            val entries = DiagnosticLog.read(dir).sortedBy { it.nanos }
            activity.runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                events = entries
                val issue = DiagnosticAnalysis.explain(events)
                val deliveries = if (session.clips.size == 1) "1 delivery" else "${session.clips.size} deliveries"
                val recordings = if (parts.size == 1) "1 full recording" else "${parts.size} full recordings"
                summary.text = if (session.clips.isEmpty() && issue != null) "${issue.summary} ${issue.action}"
                    else "$deliveries · $recordings"
                DiagnosticAnalysis.observations(events).forEach { summary.append("\n$it") }
                if (parts.isEmpty()) {
                    audit.text = if (events.any { it.event == DiagnosticEvent.VIDEO_FAILED })
                        "Full recording failed. See the capture log below." else "No full video. This log shows what happened during capture."
                    populate(events, events.firstOrNull()?.nanos ?: 0)
                } else load(0)
            }
        }
    }

    private fun load(index: Int) {
        pause()
        selected = index
        val version = ++revision
        val file = parts[index]
        val start = events.videoStart(file) ?: 0L
        val next = parts.getOrNull(index + 1)?.let { events.videoStart(it) } ?: Long.MAX_VALUE
        val rows = events.filter { (index == 0 || it.nanos >= start) && it.nanos < next }
        choose.text = "Part ${index+1} of ${parts.size}  ·  Change recording"
        prepared = false
        media = null
        play.isEnabled = false
        recover.isEnabled = false
        video.stopPlayback()
        audit.text = "Checking framing near capture events…"
        populate(rows,start)
        video.setOnPreparedListener { player ->
            if (revision == version && dialog.isShowing) {
                prepared = true
                media = player
                play.isEnabled = true
                recover.isEnabled = !FieldTestStore.exists(dir)
                if (FieldTestStore.exists(dir)) recover.visibility = View.GONE
                seek.max = video.duration.coerceAtLeast(1)
                jump(0)
                populate(rows,start)
            }
        }
        video.setOnCompletionListener { pause(); showTime(seek.max) }
        video.setOnErrorListener { _,_,_ ->
            prepared = false
            play.isEnabled = false
            recover.isEnabled = false
            summary.text = "Video unavailable. The event log is still readable."
            true
        }
        video.setVideoPath(file.absolutePath)
        task?.cancel(true)
        task = worker.submit {
            val result = DiagnosticAudit.inspect(activity.applicationContext, file, start, rows)
            activity.runOnUiThread {
                if (version == revision && dialog.isShowing) audit.text = result +
                    if (FieldTestStore.exists(dir)) "\nTap a timed event to check the video."
                    else "\n\nTap a timed event or drag the slider to contact, then save a missed ball."
            }
        }
    }

    private fun populate(rows: List<DiagnosticEntry>, start: Long) {
        timeline.adapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(position: Int) = rows[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun areAllItemsEnabled() = false
            override fun isEnabled(position: Int) = prepared && rows[position].videoMs(start) in 0L..seek.max.toLong()
            override fun getView(position: Int, convert: View?, parent: ViewGroup): View {
                val e = rows[position]
                val time = e.videoMs(start)
                val whenText = if (time < 0) "Setup" else stamp(time)
                val title = when (e.event) {
                    DiagnosticEvent.UI_ACTION -> "Control used"
                    DiagnosticEvent.MIC_READY -> "Microphone ready"
                    DiagnosticEvent.MIC_UNAVAILABLE -> "Microphone unavailable"
                    else -> e.event.name.lowercase().replace('_',' ').replaceFirstChar { it.uppercase() }
                }
                val detail = e.detail.takeUnless { it.endsWith(".mp4") || it.isBlank() }
                return (convert as? TextView ?: label("").apply { minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL }).apply {
                    text = "$whenText   $title" + if (detail == null) "" else "\n$detail"
                    setTextColor(if (isEnabled(position)) lime else muted)
                }
            }
        }
        timeline.setOnItemClickListener { _,_,i,_ -> rows.getOrNull(i - 1)?.let { jump(it.videoMs(start).toInt()) } }
    }

    private fun confirmRecovery() {
        if (!prepared || saving) return
        pause()
        val source = parts[selected]
        val offset = currentMs.toLong()
        val start = events.videoStart(source) ?: return
        val event = start + offset * 1_000_000
        val wall = source.name.substringBefore('-').toLongOrNull() ?: return
        val origin = source.nameWithoutExtension.substringAfterLast('-').toLongOrNull() ?: start
        val time = wall + (event - origin) / 1_000_000
        val duplicate = session.clips.any {
            val prior = it.name.substringBefore('-').toLongOrNull()
            prior != null && kotlin.math.abs(prior - time) < 1500
        }
        AlertDialog.Builder(activity).setTitle("Save ball at ${stamp(offset)}?")
            .setMessage((if (duplicate) "A delivery already exists near this time. " else "") +
                "Saves about three seconds on either side as a new delivery and updates the scorecard after analysis.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton(if (duplicate) "Save anyway" else "Save ball") { _,_ ->
                extract(source,time,event,offset)
            }.show()
    }

    private fun extract(source: File, time: Long, event: Long, offset: Long) {
        val setup = events.filter { it.nanos <= event && it.event == DiagnosticEvent.UI_ACTION }
        val field = setup.lastOrNull { it.detail.startsWith("Field ") }?.detail?.substringAfter("Field ")?.toIntOrNull()
        val profile = setup.lastOrNull { it.detail.startsWith("Ball ") }?.detail?.split(" ")?.let {
            if (it.size == 3) runCatching { BallProfile(BallType.valueOf(it[1]),BallColor.valueOf(it[2])) }.getOrNull() else null
        }
        val base = store.nextClip(dir,profile=profile,revision=field).nameWithoutExtension.substringAfter('-')
        val target = File(dir,"$time-$base.mp4")
        var result = target
        saving = true
        dialog.setCancelable(false)
        recover.isEnabled = false
        recover.text = "Saving ball…"
        choose.isEnabled = false
        task?.cancel(true)
        worker.execute {
            val ok = store.hasRoom() && DiagnosticRecovery.extract(source, target, offset) { marker ->
                File(dir,"$time-$base-restore-$marker.mp4").also { result = it }
            }
            activity.runOnUiThread {
                if (ok) VisionQueue.enqueue(store,result,refresh)
                if (!dialog.isShowing || activity.isDestroyed) return@runOnUiThread
                if (ok) {
                    dialog.dismiss()
                    refresh()
                    Toast.makeText(activity,"Ball saved. Analysis queued.",Toast.LENGTH_SHORT).show()
                } else {
                    saving = false
                    dialog.setCancelable(true)
                    choose.isEnabled = true
                    recover.isEnabled = true
                    recover.text = "Save missed ball"
                    Toast.makeText(activity,"Could not save this ball. Check free space and try again.",Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
