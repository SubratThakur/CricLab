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
    private class Job(val store: SessionStore, val callbacks: MutableList<() -> Unit>)
    private val waiting = linkedMapOf<File, Job>()
    private var running = false
    @Volatile private var captureOwner: SessionStore? = null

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

    private fun pump() {
        if (running || captureOwner != null) return
        val (file, job) = waiting.entries.firstOrNull() ?: return
        running = true
        worker.execute {
            var retry = false
            try {
                checkpoint()
                val snapshot = job.store.snapshot(file)
                if (file.isFile && snapshot != null && snapshot.analyses[file.name]?.needsReviewRefresh != false) {
                    checkpoint()
                    val result = ClipDecoder(file,assets).analyze(snapshot.analyses[file.name])
                    checkpoint()
                    job.store.recordAnalysis(file, result)
                }
            } catch (_: Yield) {
                retry = true
            } catch (problem: Exception) {
                Log.w("NetPractice", "Retry analysis on next open: ${problem.javaClass.simpleName}")
            } finally {
                ui.post {
                    running = false
                    if (!retry) waiting.remove(file)?.callbacks?.forEach { it() }
                    pump()
                }
            }
        }
    }
}
