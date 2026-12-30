package org.netpractice.app

fun main() {
    checkSessions()
    checkAdjacentSwings()
    checkStanceLead()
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
    val manual = AvcBuffer()
    manual.add(frame(0, true))
    manual.add(frame(500_000))
    check(manual.manualFallback(500_000).isEmpty()) // no frames since Start
    manual.add(frame(600_000))
    check(manual.manualFallback(500_000).map { it.timeUs } == listOf(0L, 500_000L, 600_000L))
    manual.add(frame(700_000, true)) // requested keyframe immediately before Stop
    check(manual.manualFallback(500_000).size == 4)
    manual.add(frame(3_000_000))
    check(manual.manualFallback(700_000).first().timeUs == 700_000L)
    check(manual.manualFallback(2_900_000).isEmpty()) // stale GOP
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

private fun checkAdjacentSwings() {
    fun frames() = (0L..6_000_000L step 50_000L).map {
        AvcSample(it, ByteArray(1), it % 1_000_000L == 0L)
    }.toMutableList()
    val first = frames()
    val next = frames()
    check(first.endBeforeSwing(3_000_000L, 5_500_000L))
    check(first.last().timeUs == 4_250_000L)
    next.startAfterSwing(3_000_000L, 5_500_000L)
    check(next.first().keyframe && next.first().timeUs == 4_000_000L)
    val afterGap = frames()
    afterGap.startAfterSwing(-3_000_000L, 5_500_000L)
    check(afterGap.first().timeUs == 2_000_000L)
    val sparse = frames().apply { removeAll { it.keyframe && it.timeUs > 3_000_000L } }
    sparse.startAfterSwing(3_000_000L, 5_500_000L)
    check(sparse.first().timeUs == 0L)
    check(!frames().endBeforeSwing(3_000_000L, 4_100_000L))
    check(!frames().endBeforeSwing(3_000_000L, 6_100_000L))
    check(!frames().endBeforeSwing(900_000L, 3_000_000L))
    val root = java.nio.file.Files.createTempDirectory("swing-test").toFile()
    try {
        val store = SessionStore(root)
        val dir = store.newSession()
        val orphan = dir.resolve("orphan-swing.mp4.anchor").apply { writeText("2000") }
        val clip = dir.resolve("first-swing.mp4").apply { writeText("fixture") }
        val later = dir.resolve("next-swing.mp4").apply { writeText("fixture") }
        check(clip.automaticMarkerMs(6_000L) == 3_000L)
        clip.swingAnchor.writeText("3000")
        later.swingAnchor.writeText("1500")
        store.initialize()
        check(!orphan.exists())
        check(clip.automaticMarkerMs(4_250L) == 3_000L)
        check(runCatching { clip.automaticMarkerMs(3_500L) }.isFailure)
        val session = store.sessions().single()
        check(session.automaticCount == 2)
        check(store.deleteVideos(session, setOf(0)) == 1 && !clip.swingAnchor.exists())
        check(store.delete(session))
    } finally {
        root.deleteRecursively()
    }
}

private fun checkStanceLead() {
    fun ms(value: Long) = value * NANOS_PER_MS
    val gate = DeliveryGate()
    // A long guard with a 600 ms visibility gap, then several brief occlusions.
    for (t in 900L..5_100L step 50L) {
        val visible = t in 900..1_400 || t in 2_050..2_400 || t in 2_700..3_050 ||
            t in 3_350..4_600 || t in 4_700..4_750 || t in 4_850..4_900
        gate.stanceChanged(ms(t), visible)
    }
    check(gate.reserve(ms(5_200), ms(5_000), ms(4_950)) == null) // No widening of the release gate.
    val shot = checkNotNull(gate.reserve(ms(5_200), ms(5_000), ms(4_900)))
    check(shot.leadInUs == 4_600_000L)
    for (t in 5_200L..7_200L step 100L) gate.stanceChanged(ms(t), true)
    val next = checkNotNull(gate.reserve(ms(7_500), ms(7_300), ms(7_200)))
    check(next.leadInUs == 3_000_000L) // Cannot inherit the previous batter's guard.
    for (t in 7_300L..14_000L step 63L) gate.stanceChanged(ms(t), true)
    check(gate.reserve(ms(14_100), ms(14_000), ms(13_990))?.leadInUs == 5_000_000L)
    check(gate.reserve(ms(16_000), ms(16_000), null)?.leadInUs == 3_000_000L)
    val reset = DeliveryGate()
    reset.stanceChanged(ms(100), true)
    reset.stanceChanged(ms(200), false)
    reset.stanceChanged(ms(4_900), true)
    check(reset.reserve(ms(5_100), ms(5_000), ms(4_900))?.leadInUs == 3_000_000L)
    println("PASS: stance-aware lead-in, strict release, guard reset and bounded pre-roll")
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
