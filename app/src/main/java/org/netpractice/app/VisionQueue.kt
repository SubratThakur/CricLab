package org.netpractice.app

import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/** Main-thread queue. Only one clip can use a decoder, and an open session takes priority. */
internal object VisionQueue {
    lateinit var assets: android.content.res.AssetManager
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "clip-analysis")
    }
    private class Job(
        val store: SessionStore,
        val callbacks: MutableList<() -> Unit>,
        val refresh: Boolean = false,
        val progress: ((File, Int) -> Unit)? = null,
        val report: ((File, DecodeFrameReport?, Boolean) -> Unit)? = null,
    )
    private val waiting = linkedMapOf<File, Job>()
    private var running = false
    @Volatile private var captureOwner: SessionStore? = null

    fun hasPending() = waiting.isNotEmpty()
    fun pending(file: File) = file in waiting

    fun prioritizeCapture(store: SessionStore) {
        captureOwner = store
    }

    fun resumeAnalysis(store: SessionStore) {
        if (captureOwner === store) {
            captureOwner = null
            pump()
        }
    }

    // Throwing releases the codec and MoveNet via finally/use before the next camera needs them.
    class Yield : Exception()
    fun checkpoint() {
        if (captureOwner != null) throw Yield()
    }

    fun request(store: SessionStore, session: PracticeSession, index: Int, done: () -> Unit) {
        val file = session.clips[index]
        enqueue(store, file) {
            store.snapshot(file)?.let { session.scoring = it }
            done()
        }
    }

    fun enqueue(store: SessionStore, file: File, done: () -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        waiting.getOrPut(file) { Job(store, mutableListOf()) }.callbacks.add(done)
        pump()
    }

    /** Explicit local replay. A clean decode replaces observations only after a successful pass.
     * Keep the existing score and edits readable until the new snapshot commits. */
    fun refreshSession(store: SessionStore, session: PracticeSession,
        report: ((File, DecodeFrameReport?, Boolean) -> Unit)? = null,
        progress: ((File, Int) -> Unit)? = null, changed: () -> Unit): Int {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (store.activeSession != null || session.directory?.refreshAllowed != true ||
            session.clips.any { pending(it) }) return 0
        val files = session.clips.filter { it.isFile && !it.isExcluded() }
        for (file in files) waiting[file] = Job(store, mutableListOf(changed), refresh = true, report = report, progress = progress)
        pump()
        return files.size
    }

    private fun pump() {
        if (running || captureOwner != null) return
        val (file, job) = waiting.entries.firstOrNull() ?: return
        running = true
        worker.execute {
            var retry = false
            var report: DecodeFrameReport? = null
            var updated = false
            try {
                checkpoint()
                val snapshot = job.store.snapshot(file)
                if (file.isFile && snapshot != null && (job.refresh || snapshot.analyses[file.name]?.needsReviewRefresh != false)) {
                    checkpoint()
                    val decoder = ClipDecoder(file, assets) { percent ->
                        job.progress?.let { update ->
                            ui.post { if (waiting[file] === job && captureOwner == null) update(file, percent) }
                        }
                    }
                    val result = decoder.analyze(snapshot.analyses[file.name], fullClip = job.refresh)
                    report = decoder.frameReport
                    checkpoint()
                    updated = job.store.recordAnalysis(file, result, refresh = job.refresh)
                }
            } catch (_: Yield) {
                retry = true
            } catch (error: LinkageError) {
                Log.w("NetPractice", "Pose runtime unavailable", error)
            } catch (problem: Exception) {
                Log.w("NetPractice", "Retry analysis on next open: ${problem.javaClass.simpleName}")
            } finally {
                ui.post {
                    running = false
                    if (!retry) {
                        waiting.remove(file)
                        job.report?.invoke(file, report, updated)
                        job.callbacks.forEach { it() }
                    }
                    pump()
                }
            }
        }
    }
}
