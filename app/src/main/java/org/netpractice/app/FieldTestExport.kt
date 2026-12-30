package org.netpractice.app

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import kotlin.concurrent.thread

internal class FieldTestExport(private val activity: Activity, private val sessions: SessionStore) {
    private var pending: String? = null
    private val request = 22
    val choosingLocation get() = pending != null

    fun show(session: PracticeSession) {
        val dir = session.directory ?: return
        showFieldTestReport(activity, dir, {
            // Compare an observer's label with the raw estimate, never a later correction.
            sessions.liveSettings(dir)?.analyses.orEmpty().mapValues { (_, analysis) ->
                FieldTestPrediction(analysis.technique?.matchStroke(), analysis.contactMs)
            }
        }) { csv ->
            val save = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/csv"
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                putExtra(Intent.EXTRA_TITLE, "CricLabs-test-${dir.name.substringBefore('-')}.csv")
            }
            try {
                pending = csv
                activity.startActivityForResult(save, request)
            } catch (_: RuntimeException) {
                pending = null
                notice("No file picker available. Your report is still in CricLabs.")
            }
        }
    }

    fun result(code: Int, result: Int, data: Intent?) {
        if (code != request) return
        val csv = pending
        pending = null
        if (result != Activity.RESULT_OK) return
        val uri = data?.data
        if (uri == null || csv == null) return notice("Open the report and export again.")
        thread(name = "field-test-export") {
            val saved = runCatching {
                checkNotNull(activity.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(csv) }
            }.isSuccess
            activity.runOnUiThread {
                if (!activity.isDestroyed) notice(if (saved) "Field report saved" else "Couldn’t save. Try a different folder.")
            }
        }
    }

    private fun notice(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}
