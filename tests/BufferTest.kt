package org.netpractice.app

fun main() {
    checkSessions()
    val gate = DeliveryGate()
    fun stamp(ms: Long) = ms * NANOS_PER_MS
    fun stance(ms: Long, ready: Boolean) = gate.stanceChanged(stamp(ms), ready)
    fun mark(now: Long, event: Long, release: Long? = null) =
        gate.reserve(stamp(now), stamp(event), release?.let(::stamp))
    check(mark(100, 75, 50) == null)
    stance(500, true)
    stance(700, false)
    check(mark(800, 750, 450) == null)
    check(mark(900, 750, 600) != null)
    check(mark(1_000, 1_000) == null) // Fallback pressed just after automatic capture.
    check(mark(1_100, 850, 650) == null) // Same automatic release.
    stance(1_500, true)
    check(mark(2_400, 1_850, 1_600) != null) // Distinct automatic ball within two seconds.
    check(mark(3_300, 3_300) != null)
    check(mark(4_100, 4_100) == null) // A second backup press 800 ms later.
    check(mark(3_400, 3_400) == null) // Touch and volume pressed together.
    stance(3_200, true)
    check(mark(3_900, 3_500, 3_300) == null) // Late automatic callback for fallback.
    check(mark(6_000, 5_750, 5_500) == null)
    stance(5_400, true)
    stance(5_300, false) // A delayed observation cannot overwrite newer state.
    stance(5_600, false)
    val failed = checkNotNull(mark(6_000, 5_750, 5_500))
    check(mark(6_020, 6_020) == null)
    gate.release(failed)
    check(mark(6_030, 6_030) != null)
    check(!gate.inStanceAt(stamp(5_600)))
    println("PASS: stance at release, fast consecutive balls, fallback duplicates and retry after failure")
    fun frame(t: Long, key: Boolean = false) = AvcSample(t, ByteArray(4), key)
    val ring = AvcBuffer(maxDurationUs = 8_000_000, maxBytes = 100_000)
    check(!ring.add(frame(1)))
    check(ring.add(frame(2, true)))
    check(!ring.add(frame(2)))
    check(!ring.add(frame(1)))
    ring.clear()
    check(ring.lastTimeUs == null && ring.firstTimeUs == null)
    for (i in 0..54000) {
        val time = i * 1_000_000L / 30
        check(ring.add(frame(time, i % 30 == 0)))
        if (i >= 270 && i % 17 == 0) {
            val start = time - 6_000_000
            val frames = ring.samplesForClip(start + 3_000_000, 3_000_000)
            check(frames.first().keyframe && frames.first().timeUs in (start - 999999)..start)
            check(frames.last().timeUs == time)
            check(frames.zipWithNext().all { (a,b) -> a.timeUs < b.timeUs })
            check(time - ring.firstTimeUs!! in 8_000_000..9_000_000)
        }
    }
    val tiny = AvcBuffer(maxDurationUs = 1000, maxBytes = 16)
    for (t in 0L..60L) {
        tiny.add(frame(t, t % 3 == 0L))
        val stored = tiny.samplesForClip(t, 1L)
        check(stored.size <= 4)
        check(stored.isEmpty() || stored.first().keyframe)
    }
    val warmup = AvcBuffer(maxDurationUs = 8_000_000, maxBytes = 100_000)
    for (i in 0..90) warmup.add(frame(2_000_000 + i * 1_000_000L / 30, i % 30 == 0))
    val delayed = warmup.samplesForClip(3_100_000, 3_000_000)
    check(delayed.first().keyframe && delayed.first().timeUs == 2_000_000L)
    check(delayed.last().timeUs == 5_000_000L)
    check(warmup.samplesForClip(1_999_999, 3_000_000).isEmpty())
    for (i in 91..150) warmup.add(frame(2_000_000 + i * 1_000_000L / 30, i % 30 == 0))
    check(warmup.samplesForClip(3_100_000, 3_000_000).last().timeUs == 6_100_000L)
    println("PASS: 30 simulated minutes, timestamp rejection, sync frames, retention, byte cap and clear")
}

private fun checkSessions() {
    val root = java.nio.file.Files.createTempDirectory("nets-test").toFile()
    try {
        val store = SessionStore(root)
        val dir = store.newSession()
        val partial = dir.resolve(".pending-failed.mp4.tmp").apply { writeText("incomplete") }
        val empty = store.nextClip(dir).apply { createNewFile() }
        val clip = store.nextClip(dir).apply { writeText("fixture") }
        store.initialize()
        check(!partial.exists())
        check(empty !in store.clips(dir))
        check(store.sessions().single().clips == listOf(clip))
        check(store.sessions().single().boundaryMeters == 75)
        val second = store.newSession(55)
        check(store.sessions().size == 1)
        val manual = store.nextClip(second).apply { writeText("fixture") }
        val click = store.nextClip(second, true).apply { writeText("fixture") }
        val hit = store.nextClip(second, true, 650).apply { writeText("fixture") }
        check(store.sessions().size == 2)
        check(store.delete(store.sessions().single { clip in it.clips }))
        check(!clip.exists())
        val entry = SessionStore(root).sessions().single()
        check(entry.boundaryMeters == 55 && entry.automaticCount == 2)
        check(!entry.isAutomatic(entry.clips.indexOf(manual)))
        check(entry.isAutomatic(entry.clips.indexOf(click)))
        check(entry.impactDelayMs(entry.clips.indexOf(click)) == null)
        check(entry.impactDelayMs(entry.clips.indexOf(hit)) == 650)
        check(store.delete(entry))
        store.nextClip(store.newSession(85)).writeText("fixture")
        check(store.sessions().single().boundaryMeters == 85)
        check(runCatching { store.newSession(65) }.isFailure)
        val legacy = root.resolve("1234567890-legacy").apply { mkdir() }
        legacy.resolve("1234567999-old.mp4").writeText("fixture")
        val old = store.sessions().single { it.boundaryMeters == null }
        check(old.automaticCount == 0 && store.delete(old))
        println("PASS: session grouping, interrupted files, removal, boundaries, automatic and legacy clips")
    } finally {
        root.deleteRecursively()
    }
}
