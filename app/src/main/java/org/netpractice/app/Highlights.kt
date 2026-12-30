package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread

/** Hold the private MP4 only until the system picker returns. The app never needs storage access. */
internal class Highlights(private val activity: Activity) {
    private var dialog: AlertDialog? = null
    private var ready: File? = null
    @Volatile private var closed = false
    @Volatile private var cancelled = false
    private val saveCode = 7722
    val choosingLocation get() = ready != null

    fun show(sessions: List<PracticeSession>) {
        if (closed || dialog?.isShowing == true || ready != null) return
        val clips = highlightChoices(sessions)
        if (clips.isEmpty()) return notice("No saved videos available.")
        val selected = BooleanArray(clips.size) { sessions.size == 1 }
        lateinit var picker: AlertDialog
        fun refresh() {
            val count = selected.count { it }
            picker.getButton(AlertDialog.BUTTON_POSITIVE).apply {
                isEnabled = count > 0
                text = "Create ($count)"
            }
            picker.getButton(AlertDialog.BUTTON_NEUTRAL).text =
                if (count == clips.size) "Clear all" else "Select all"
        }
        picker = AlertDialog.Builder(activity)
            .setTitle("Highlights · silent MP4\nOldest first · shot then wheel")
            .setMultiChoiceItems(clips.map { it.selectionLabel(sessions.size > 1) }.toTypedArray(), selected) { _, i, value ->
                selected[i] = value
                refresh()
            }
            .setPositiveButton("Create") { _, _ -> create(clips.filterIndexed { i, _ -> selected[i] }) }
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Select all", null).show()
        picker.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            selected.fill(!selected.all { it })
            selected.forEachIndexed { i, checked -> picker.listView.setItemChecked(i, checked) }
            refresh()
        }
        refresh()
        dialog = picker
    }

    private fun create(clips: List<Highlight>) {
        cancelled = false
        val progress = AlertDialog.Builder(activity).setTitle("Creating highlights")
            .setMessage("Preparing ${clips.size} videos…").setCancelable(false)
            .setNegativeButton("Cancel", null).show()
        progress.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            cancelled = true
            it.isEnabled = false
            progress.setMessage("Cancelling…")
        }
        dialog = progress
        thread(name = "highlights") {
            var temp: File? = null
            try {
                val dir = File(activity.cacheDir, "highlights").apply { mkdirs() }
                dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }
                    ?.forEach { it.delete() }
                temp = File.createTempFile("reel-", ".mp4", dir)
                val movie = temp
                encodeHighlights(movie, clips, { if (cancelled || closed) throw CancellationException() }) { i, percent ->
                    activity.runOnUiThread {
                        if (!closed && !cancelled) progress.setMessage(
                            "Video ${i+1} of ${clips.size}  ·  $percent%\nChoose where to save when ready.")
                    }
                }
                activity.runOnUiThread {
                    progress.dismiss()
                    if (closed || cancelled) movie.delete() else chooseLocation(movie)
                }
            } catch (error: Exception) {
                temp?.delete()
                if (!cancelled) Log.w("CricLabs", "Highlights export failed", error)
                activity.runOnUiThread {
                    progress.dismiss()
                    if (!closed && !cancelled) notice("Couldn’t create highlights. Check free space and try fewer videos.")
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun chooseLocation(file: File) {
        ready = file
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/mp4"
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            putExtra(Intent.EXTRA_TITLE, "CricLabs-${System.currentTimeMillis()}.mp4")
        }
        try {
            activity.startActivityForResult(intent, saveCode)
        } catch (_: RuntimeException) {
            ready = null
            file.delete()
            notice("No file picker available to save the video.")
        }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (closed || requestCode != saveCode) return
        val file = ready
        ready = null
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) {
            file?.delete()
            return
        }
        if (file == null) return notice("Export interrupted. Create highlights again.")
        val saving = AlertDialog.Builder(activity).setMessage("Saving MP4…").setCancelable(false).show()
        dialog = saving
        thread(name = "save-highlights") {
            val message = try {
                checkNotNull(activity.contentResolver.openOutputStream(uri, "wt")).use { output ->
                    file.inputStream().use { check(it.copyTo(output, 128 * 1024) == file.length()) }
                }
                "Highlights saved"
            } catch (error: Exception) {
                Log.w("CricLabs", "Saving highlights failed", error)
                "Couldn’t save MP4. Check storage and try again."
            } finally { file.delete() }
            activity.runOnUiThread {
                saving.dismiss()
                if (!closed) notice(message)
            }
        }
    }

    private fun notice(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    fun close() {
        closed = true
        dialog?.dismiss()
        ready?.delete()
        ready = null
    }
}
