package org.netpractice.app

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val WIDTH = 360
private const val HEIGHT = 640
private val wicket = Wicket(Pin(0.46f, 0.80f), Pin(0.54f, 0.80f), Pin(0.50f, 0.65f))

fun main() {
    followsBallAcrossContactAndOcclusion()
    tracksSwingBladeWithoutInventingABall()
    rejectsEquallyPlausibleBallPaths()
    rejectsStaticFramesAndExposureChanges()
    followsSelectedColorAmidCompetingMotion()
    followsLowContrastLeather()
    for (fps in listOf(30, 60, 120)) {
        followsOverlappingBallAtCaptureRate(fps)
        followsContinuousSwingAtCaptureRate(fps)
        followsBladeAboveTheHandle(fps)
    }
    estimatesAndScoresTrackedFlight()
    estimatesAndScoresTrackedFlight(risingBlade = true)
    estimatesAndScoresTrackedFlight(profile = BallProfile(BallType.LEATHER, BallColor.RED))
    println("PASS: ball and blade tracking at 30/60/120 fps, ball profiles, occlusion, ambiguity, exposure changes and a scored shot")
}

private fun followsBallAcrossContactAndOcclusion() {
    val tracker = BallBatTracker(WIDTH, HEIGHT, wicket)
    tracker.add(0, practiceFrame())
    val positions = listOf(210 to 320, 205 to 350, 200 to 380, 195 to 410,
        190 to 440, 185 to 470, 205 to 452, 225 to 434, null, 265 to 398, 285 to 380)
    for ((index, position) in positions.withIndex()) {
        val frame = practiceFrame()
        if (position != null) disc(frame, position.first, position.second, 2, 0xffd7253b.toInt())
        disc(frame, 25 + index * 5, 200, 2, 0xfffafafa.toInt()) // adjacent net
        val top = 260 + index * 5
        for (y in top until top + 100) for (x in 35 until 70) frame[y * WIDTH + x] = 0xff2964e4.toInt()
        tracker.add((index + 1) * 33L, frame)
    }
    val track = tracker.ball
    check(track.size >= 9) { "Ball track: $track" }
    check(track.any { it.timeMs <= 66 } && track.any { it.timeMs >= 330 })
    check(track.none { it.timeMs == 297L }) // only actual observations survive the gap
    for (point in track) {
        val expected = checkNotNull(positions[(point.timeMs / 33 - 1).toInt()])
        check(hypot(point.x * WIDTH - expected.first, point.y * HEIGHT - expected.second) < 2.0)
        check(point.confidence in 0.65f..1.0f)
    }
}

private fun tracksSwingBladeWithoutInventingABall() {
    val tracker = BallBatTracker(WIDTH, HEIGHT, wicket)
    tracker.add(0, practiceFrame())
    val tips = listOf(115 to 470, 142 to 489, 175 to 498, 209 to 486, 240 to 463)
    for ((index, tip) in tips.withIndex()) {
        val frame = practiceFrame()
        blade(frame, 166, 414, tip.first, tip.second)
        tracker.add((index + 1) * 33L, frame)
    }
    check(tracker.ball.isEmpty()) { "Swing alone produced a ball track: ${tracker.ball}" }
    val track = tracker.bat
    check(track.size >= 4) { "Blade track: $track" }
    for (point in track) {
        val expected = tips[(point.timeMs / 33 - 1).toInt()]
        check(hypot(point.x * WIDTH - expected.first, point.y * HEIGHT - expected.second) < 8.0)
        check(point.confidence in 0.55f..1.0f)
    }
}

private fun rejectsEquallyPlausibleBallPaths() {
    val tracker = BallBatTracker(WIDTH, HEIGHT, wicket)
    val plain = IntArray(WIDTH * HEIGHT) { 0xff255b55.toInt() }
    tracker.add(0, plain)
    repeat(8) { index ->
        val frame = plain.copyOf()
        disc(frame, 138 + index * 7, 325 + index * 16, 2, 0xfff9f9f9.toInt())
        disc(frame, 166 + index * 7, 325 + index * 16, 2, 0xfff9f9f9.toInt())
        tracker.add((index + 1) * 33L, frame)
    }
    check(tracker.ball.isEmpty()) { "Selected one of two equally plausible paths: ${tracker.ball}" }
}

private fun rejectsStaticFramesAndExposureChanges() {
    val tracker = BallBatTracker(WIDTH, HEIGHT, wicket)
    val dim = practiceFrame()
    val bright = IntArray(dim.size) { index -> dim[index] + 0x383838 }
    for (index in 0..12) tracker.add(index * 33L, if (index < 6) dim else bright)
    tracker.add(100, practiceFrame()) // a decoder duplicate/out-of-order frame is ignored
    check(tracker.ball.isEmpty())
    check(tracker.bat.isEmpty())

    val interrupted = BallBatTracker(WIDTH, HEIGHT, wicket)
    interrupted.add(0, dim)
    for (index in 1..5) {
        val frame = if (index < 3) dim.copyOf() else bright.copyOf()
        if (index != 3) disc(frame, 155 + index * 10, 380 + index * 12, 2, 0xffed1234.toInt())
        interrupted.add(index * 33L, frame)
    }
    check(interrupted.ball.isEmpty()) { "Linked sparse motion across an exposure jump: ${interrupted.ball}" }
}

private fun followsSelectedColorAmidCompetingMotion() {
    val red = 0xff9c2833.toInt()
    val pink = 0xffdf458e.toInt()
    val white = 0xffe7e0dd.toInt()
    val neon = 0xffc8ed37.toInt()
    val cases = listOf(
        Triple(BallProfile(BallType.LEATHER, BallColor.RED), red, pink),
        Triple(BallProfile(BallType.SYNTHETIC, BallColor.WHITE), white, neon),
        Triple(BallProfile(BallType.LEATHER, BallColor.PINK), pink, red),
        Triple(BallProfile(BallType.TENNIS, BallColor.NEON), neon, white),
    )
    val plain = IntArray(WIDTH * HEIGHT) { 0xff255b55.toInt() }
    for ((profile, color, distractor) in cases) {
        val tracker = BallBatTracker(WIDTH, HEIGHT, wicket, profile)
        tracker.add(0, plain)
        repeat(8) { index ->
            val frame = plain.copyOf()
            disc(frame, 134 + index * 7, 325 + index * 16, 2, color)
            disc(frame, 170 + index * 7, 325 + index * 16, 2, distractor)
            tracker.add((index + 1) * 33L, frame)
        }
        val track = tracker.ball
        check(track.size == 8) { "$profile yielded $track" }
        for ((index, point) in track.withIndex()) {
            check(hypot(point.x * WIDTH - (134 + index * 7), point.y * HEIGHT - (325 + index * 16)) < 2.0)
        }
    }
}

private fun followsLowContrastLeather() {
    val plain = IntArray(WIDTH * HEIGHT) { 0xff71343d.toInt() }
    val selected = BallBatTracker(WIDTH, HEIGHT, wicket, BallProfile(BallType.LEATHER, BallColor.RED))
    val generic = BallBatTracker(WIDTH, HEIGHT, wicket)
    selected.add(0, plain)
    generic.add(0, plain)
    repeat(8) { index ->
        val frame = plain.copyOf()
        disc(frame, 139 + index * 7, 325 + index * 16, 2, 0xff812c3d.toInt())
        val time = (index + 1) * 33L
        selected.add(time, frame)
        generic.add(time, frame)
    }
    check(selected.ball.size == 8) { "Low contrast leather track: ${selected.ball}" }
    check(generic.ball.isEmpty())
}

private fun followsOverlappingBallAtCaptureRate(fps: Int) {
    val plain = IntArray(WIDTH * HEIGHT) { 0xff255b55.toInt() }
    val tracker = BallBatTracker(WIDTH, HEIGHT, wicket, BallProfile(BallType.LEATHER, BallColor.RED))
    val expected = mutableMapOf<Long, Pair<Int, Int>>()
    tracker.add(0, plain)
    for (index in 1..fps / 2) {
        val time = (1000.0 * index / fps).roundToInt().toLong()
        val frame = plain.copyOf()
        if (time !in 230..270) {
            val x = 145 + (time * 0.075).roundToInt()
            val y = 350 + (time * 0.23).roundToInt()
            expected[time] = x to y
            disc(frame, x, y, 4, 0xffc63243.toInt())
        }
        tracker.add(time, frame)
    }
    val track = tracker.ball
    check(track.size >= expected.size * 0.80) { "$fps fps ball coverage: ${track.size}/${expected.size}" }
    for (point in track) {
        val (x, y) = checkNotNull(expected[point.timeMs]) { "$fps fps invented an occluded observation" }
        check(hypot(point.x * WIDTH - x, point.y * HEIGHT - y) < 3.0) { "$fps fps mislocated ball: $point" }
    }
}

private fun followsContinuousSwingAtCaptureRate(fps: Int) =
    followsSwingAtCaptureRate(fps, -0.85, 0.0051)

private fun followsBladeAboveTheHandle(fps: Int) =
    followsSwingAtCaptureRate(fps, 0.55, 0.0045)

private fun followsSwingAtCaptureRate(fps: Int, startAngle: Double, radiansPerMs: Double) {
    val plain = IntArray(WIDTH * HEIGHT) { 0xff255b55.toInt() }
    val tracker = BallBatTracker(WIDTH, HEIGHT, wicket)
    val expected = mutableMapOf<Long, Pair<Int, Int>>()
    tracker.add(0, plain)
    for (index in 1..fps / 3) {
        val time = (1000.0 * index / fps).roundToInt().toLong()
        val angle = startAngle + time * radiansPerMs
        val x = 174 + (sin(angle) * 72).roundToInt()
        val y = 415 + (cos(angle) * 72).roundToInt()
        expected[time] = x to y
        val frame = plain.copyOf()
        blade(frame, 174, 415, x, y)
        tracker.add(time, frame)
    }
    val track = tracker.bat
    check(track.size >= expected.size * 0.75) { "$fps fps blade coverage: ${track.size}/${expected.size}" }
    for (point in track) {
        val (x, y) = expected.getValue(point.timeMs)
        check(hypot(point.x * WIDTH - x, point.y * HEIGHT - y) < 8.0) { "$fps fps mislocated blade: $point" }
    }
    check(tracker.ball.isEmpty()) { "$fps fps swing produced a ball track" }
}

private fun estimatesAndScoresTrackedFlight(risingBlade: Boolean = false, profile: BallProfile? = null) {
    val tracker = BallBatTracker(WIDTH, HEIGHT, wicket, profile)
    val contactMs = 330L
    val tips = mapOf(-66L to (116 to 454), -33L to (143 to 471),
        0L to (if (profile != null) 180 to 465 else 168 to 466),
        33L to (if (risingBlade) 176 to 438 else 204 to 490),
        66L to (if (risingBlade) 185 to 410 else 228 to 475))
    for (timeMs in 0L..600 step 33) {
        val frame = practiceFrame()
        val offset = timeMs - contactMs
        tips[offset]?.let { (x, y) -> blade(frame, 130, 399, x, y) }
        if (offset in -132L..231L) {
            val (x, y) = if (offset < 0) {
                180 - offset.toInt() / 14 to 465 + offset.toInt() / 2
            } else {
                val time = offset / 1000.0
                val scale = 1.0 - 15.0 * time / 18.0
                val height = 0.35 + 5.5 * time - 4.905 * time * time
                (180 + (2.5 * time / scale) * 96 / .711).roundToInt() to
                    (512 - (1.3 + (height - 1.3) / scale) * 96 / .711).roundToInt()
            }
            disc(frame, x, y, 3, 0xffe62545.toInt())
        }
        tracker.add(timeMs, frame)
    }
    val ballTrack = tracker.ball
    val batTrack = tracker.bat
    if (profile != null) {
        check(ballTrack.any { it.timeMs == contactMs }) { "Colored ball disappeared against the bat." }
        check(batTrack.any { it.timeMs == contactMs }) { "Blade disappeared when the ball touched it." }
    }
    val analysis = estimateShot(ballTrack, batTrack, wicket, WIDTH, HEIGHT, contactMs)
    val shot = checkNotNull(analysis.shot) { "Synthetic flight yielded ${analysis.reason}. $analysis" }
    check(analysis.contactMs == contactMs && shot.aerial)
    val report = analyzeTechnique(emptyList(), analysis, wicket, contactMs, WIDTH.toFloat()/HEIGHT)
    if (risingBlade) {
        check(report.stroke == "Possible lofted drive") { report }
        check(report.swing != null && report.feedback.isNotEmpty() && report.drill.isNotEmpty())
    } else check(report.stroke == null)
    check(report.transfer == null && report.posture == null)
    check(shot.angle in 275.0..355.0 && shot.distance in 10.0..40.0) { "Unexpected flight: $shot" }
    check(scoreShot(shot, emptyList(), DEFAULT_BOUNDARY_METERS) in setOf("1", "2"))
}

private fun practiceFrame() = IntArray(WIDTH * HEIGHT) { index ->
    val x = index % WIDTH
    val y = index / WIDTH
    val wicket = y in 417..512 && listOf(166, 180, 194).any { abs(x - it) <= 1 }
    when {
        wicket -> 0xffa79e77.toInt()
        x % 18 == 0 || y % 24 == 0 -> 0xff4c6752.toInt()
        y > 520 -> 0xff497147.toInt()
        else -> 0xff284f45.toInt()
    }
}

private fun blade(frame: IntArray, x0: Int, y0: Int, x1: Int, y1: Int) {
    val steps = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).roundToInt()
    for (step in 0..steps) {
        val fraction = step / steps.toDouble()
        val x = (x0 + (x1 - x0) * fraction).roundToInt()
        val y = (y0 + (y1 - y0) * fraction).roundToInt()
        disc(frame, x, y, 2, 0xffd3aa75.toInt())
    }
}

private fun disc(frame: IntArray, cx: Int, cy: Int, radius: Int, color: Int) {
    for (y in cy - radius..cy + radius) for (x in cx - radius..cx + radius) {
        if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= radius * radius) frame[y * WIDTH + x] = color
    }
}
