package org.netpractice.app

fun main() {
    val camera = listOf(15..30, 30..30, 30..60, 60..60)
    check(CaptureRates.regularRange(30, camera, 33_366_667) == 30..30)
    check(CaptureRates.regularRange(60, camera, 16_666_667) == 60..60)
    check(CaptureRates.regularRange(60, camera, 33_333_333) == null)
    check(CaptureRates.regularRange(120, camera, 0) == null)
    check(CaptureRates.regularRange(60, listOf(30..60), 0) == 30..60)
    check(CaptureRates.highSpeedRange(120, listOf(30..120)) == null)
    check(CaptureRates.highSpeedRange(120, listOf(30..120, 120..120)) == 120..120)
    check(ClipTiming.automaticMarkerMs(4_350L) == 1_350L) // First mark with 150 ms preview lag.
    check(ClipTiming.automaticMarkerMs(6_500L) == 3_500L) // Legacy lead-in and keyframe.
    check(ClipTiming.automaticMarkerMs(8_250L) == 5_250L) // Longer guard and keyframe.
    check(runCatching { ClipTiming.automaticMarkerMs(4_199L) }.isFailure)
    check(runCatching { ClipTiming.automaticMarkerMs(15_001L) }.isFailure)
    for (fps in CaptureRates.targets) {
        val meter = EncodedFrameRate()
        val ring = AvcBuffer(maxBytes = CaptureRates.historyBytes(fps))
        val payload = ByteArray(when (fps) {
            120 -> 16_667
            60 -> 20_834
            else -> 25_000
        })
        for (i in 0..10*fps) {
            val pts = i * 1_000_000L / fps
            meter.add(pts)
            check(ring.add(AvcSample(pts, payload, i % fps == 0)))
            if (pts == ClipTiming.WARMUP_US) {
                val early = ring.samplesForClip(pts, ClipTiming.MAX_LEAD_US, ClipTiming.TAIL_US)
                check(early.first().timeUs == 0L && early.first().keyframe)
                check(early.last().timeUs == 1_500_000L)
            }
            if (i < fps) check(meter.fps == null)
        }
        check(meter.fps == fps)
        val clip = ring.samplesForClip(7_000_000, 3_000_000)
        check(clip.first().keyframe && clip.size == 6 * fps + 1)
        check(clip.last().timeUs - clip.first().timeUs == 6_000_000L)
        val event = 6_700_000L
        val longGuard = ring.samplesForClip(event, 4_600_000L, ClipTiming.TAIL_US).toMutableList()
        check(longGuard.first().timeUs == 2_000_000L && longGuard.first().keyframe)
        check(longGuard.last().timeUs == event + 3_000_000L) // Analysis still uses the same tail.
        check(longGuard.sumOf { it.data.size } <= CaptureRates.historyBytes(fps))
        check(longGuard.dropExtraLead(event) == fps.toLong() * payload.size)
        check(longGuard.first().timeUs == 3_000_000L && longGuard.first().keyframe)
        check(longGuard.dropExtraLead(event) == 0L)
        check(longGuard == ring.samplesForClip(event, ClipTiming.LEAD_US))
        val longest = ring.samplesForClip(7_000_000, ClipTiming.MAX_LEAD_US, ClipTiming.TAIL_US)
        check(longest.size == 8 * fps + 1 && longest.first().keyframe)
        check(longest.sumOf { it.data.size } <= CaptureRates.historyBytes(fps))
        // A slow encoder produces half as many presentations even if its nominal rate is unchanged.
        for (i in 1..fps / 2) meter.add(10_000_000L + i * 2_000_000L / fps)
        check(meter.fps == fps / 2)
    }
    println("PASS: recording ranges, high-speed constraints, measured FPS and 30/60/120 fps real-time buffers")
}
