package org.netpractice.app

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Keep file syncs off the capture thread. Callers take timestamps before enqueueing. */
internal class FieldTestCapture(val store: FieldTestStore, private val onFailure: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor()
    private var failed = false
    var observed = store.marked
        private set

    fun observe(now: Long) {
        observed++
        log { mark(now) }
    }

    fun log(change: FieldTestStore.() -> Boolean) {
        writer.execute {
            if (!runCatching { store.change() }.getOrDefault(false)) main.post {
                if (!failed) {
                    failed = true
                    onFailure()
                }
            }
        }
    }

    // Finish waits for this barrier, including sessions where no clip was recorded.
    fun finish(done: () -> Unit) {
        writer.execute { main.post { done() } }
        writer.shutdown()
    }
}
