package org.netpractice.app

import kotlin.math.abs

fun main() {
    val fit = WicketFraming
    fun wicket(x: Float, base: Float, h: Float) = Wicket(Pin(x-.012f,base),Pin(x+.012f,base),Pin(x,base-h))
    val distant = wicket(.5f,.56f,.038f)
    val wide = FramingCrop.FULL
    val portrait = .5625f
    val centeredWindow = WicketWindow.CENTER.frame(portrait)
    val lowerWindow = WicketWindow.LOWER.frame(portrait)
    check(centeredWindow.width == 1f && centeredWindow.height == portrait)
    check(centeredWindow.y < lowerWindow.y && centeredWindow.y + centeredWindow.height > lowerWindow.y)
    check(lowerWindow.y + lowerWindow.height <= 1f)
    check(WicketWindow.FULL.frame(portrait) == WicketWindow.Tile(0f, 0f, 1f, 1f))
    fun sight(w: Wicket, b: WicketBatter? = null) =
        WicketSight(WicketObservation(w,b,portrait,false), b, portrait)
    check(fit.crop(sight(distant),wide,4f,false).zoom == 4f)
    check(fit.crop(sight(distant),wide,2f,true).zoom == 2f)
    check(fit.crop(sight(distant),wide,1f,true) == wide)
    val offset = sight(wicket(.26f,.61f,.065f))
    val centerOnly = fit.crop(offset,wide,4f,false)
    val offCenter = fit.crop(offset,wide,4f,true)
    check(centerOnly.centerX == .5f && offCenter.zoom > centerOnly.zoom + .6f)
    check(abs(offCenter.centerX - .26f) < .001f)
    val mapped = checkNotNull(wide.map(checkNotNull(offset.wicket).wicket, offCenter))
    check(abs(mapped.top.x - .5f) < .001f && mapped.left.y < .94f)
    val confirmation = FramingConfirmation()
    confirmation.observe(wide, 1_000_000)
    confirmation.observe(offCenter, 1_030_000)
    confirmation.observe(offCenter, 1_030_000) // another result from the same exposure
    confirmation.observe(offCenter, 1_110_000)
    check(confirmation.settled() == null)
    confirmation.observe(offCenter, 1_130_000)
    check(confirmation.settled() == offCenter)
    confirmation.observe(wide, 1_145_000)
    check(confirmation.settled() == null)
    check(wide.contains(offCenter, .02f) && !offCenter.contains(wide, .02f))
    val restored = checkNotNull(offCenter.map(mapped, wide))
    check(fit.agrees(restored, offset.wicket.wicket))
    check(wide.map(distant, FramingCrop(0f,0f,.25f)) == null)
    check(fit.agreesAfterCrop(distant, wicket(.545f,.595f,.042f)))
    check(!fit.agreesAfterCrop(distant, wicket(.66f,.56f,.038f)))
    check(!fit.agreesAfterCrop(distant, wicket(.5f,.56f,.075f)))
    val enlarged = sight(wicket(.5f,.80f,.25f))
    check(fit.crop(enlarged, FramingCrop.centered(3f), 4f, true).zoom < 3f)
    check(fit.crop(sight(mapped),offCenter,4f,true) == offCenter)

    // A 4:3 sensor supplying matching 16:9 preview and encoder buffers with upright quarter turns.
    val sensor = SensorRect(8,12,4008,3012)
    for (rotation in listOf(0,90,180,270)) {
        val geometry = SensorFraming(sensor, 16f/9f, rotation)
        check(geometry.request(wide,4f) == sensor && geometry.upright(sensor) == wide)
        val requested = geometry.request(offCenter,4f)
        check(geometry.upright(requested).near(offCenter,.005f))
        check(requested.width >= sensor.width / 4 && requested.height >= sensor.height / 4)
    }
    val upright = SensorFraming(sensor,16f/9f,90)
    val leftOfPreview = upright.request(FramingCrop(.02f,.23f,.3f),4f)
    check(leftOfPreview.centerY > sensor.centerY && leftOfPreview.centerX < sensor.centerX)
    check(!fit.agrees(distant,null) && fit.agrees(distant,wicket(.502f,.56f,.038f)))
    check(!fit.agrees(distant,wicket(.56f,.56f,.038f)))
    val tile = checkNotNull(fit.inFrame(wicket(.5f,.625f,.12f),0,256,640,640,640,1152))
    check(abs(tile.left.y - 656f/1152) < .0001f)
    // The square model input has 140 pixels of horizontal padding on each side.
    fun posture(center: Int, feet: Int = 310): List<Joint> {
        val pose = MutableList(17) { Joint(0f, 0f, 0f) }
        for ((index, offset) in listOf(5 to 194, 11 to 112, 13 to 60, 15 to 0)) {
            for (side in 0..1) pose[index + side] =
                Joint((center + 140 + side * 8 - 4) / 640f, (feet - offset) / 640f, .85f)
        }
        return pose
    }
    val pose = posture(150)
    val body = checkNotNull(fit.batter(pose,360,640))
    check(abs(body.hipX * 360 - 150) < .001f && abs(body.ankleY * 640 - 310) < .001f)
    check(fit.batter(pose,640,360) == null) // shoulders fall in the top padding
    val landscape = checkNotNull(fit.batter(posture(150,390),640,360))
    check(abs(landscape.ankleY * 360 - 250) < .001f)
    check(fit.batter(posture(-25),360,640) == null)
    check(fit.batter(pose.dropLast(1),360,640) == null)
    check(fit.batter(pose.map { it.copy(confidence = .2f) },360,640) == null)
    val profile = pose.toMutableList()
    profile[16] = Joint(0f,0f,0f)
    check(fit.batter(profile,360,640) != null)
    profile[15] = Joint(0f,0f,0f)
    check(fit.batter(profile,360,640) == null)
    val onlyBatter = checkNotNull(fit.sight(IntArray(360 * 640) { 0x222222 },360,640,0,0,360,640) { pose })
    check(onlyBatter.wicket == null && body.agrees(checkNotNull(onlyBatter.batter),portrait))
    check(onlyBatter.stableWith(onlyBatter)?.wicket == null)
    check(onlyBatter.stableWith(onlyBatter.copy(batter = body.copy(hipX = .90f))) == null)
    check(fit.crop(onlyBatter,wide,4f,true).zoom > 1.25f)
    val withLargeBatter = fit.crop(sight(distant, body),wide,4f,true)
    check(withLargeBatter.zoom < fit.crop(sight(distant),wide,4f,true).zoom)
    check(withLargeBatter.near(fit.crop(onlyBatter,wide,4f,true),.001f))
    // The same session can need a tighter, wider or sideways fit as the view changes.
    val tiny = sight(wicket(.5f,.53f,.032f))
    val far = fit.crop(tiny, wide, 8f, true)
    check(far.zoom > 4f && far.zoom <= 8f)
    check(fit.crop(tiny, wide, 3f, true).zoom == 3f)
    val closer = fit.crop(enlarged, far, 8f, true)
    check(closer.zoom < far.zoom)
    check(fit.crop(sight(checkNotNull(far.map(enlarged.measuredWicket!!, closer))), closer, 8f, true) == closer)
    val remount = FramingSearch(true)
    check(remount.window == WicketWindow.FULL)
    repeat(8) { check(remount.observe(null, 1) == FramingSearch.Decision.WAIT) }
    check(remount.window == WicketWindow.FULL)
    check(remount.observe(null, 2) == FramingSearch.Decision.NEXT)
    check(remount.window == WicketWindow.CENTER)
    check(remount.observe(null, 2) == FramingSearch.Decision.NEXT)
    check(remount.window == WicketWindow.LOWER)
    check(remount.observe(null, 3) == FramingSearch.Decision.WIDEN)
    val initial = FramingSearch(false)
    repeat(4) {
        var delay = 0L
        for (window in WicketWindow.entries) {
            check(initial.window == window)
            check(initial.observe(null, 2) == FramingSearch.Decision.NEXT)
            delay += initial.delayMs
        }
        check(delay <= 500L) // extra waiting per sweep, excluding inference and sampling
    }
    check(initial.observe(onlyBatter, 2) == FramingSearch.Decision.FIT)
    val posts = FramingSearch(true)
    check(posts.observe(tiny, 2) == FramingSearch.Decision.NEXT)
    repeat(2) { check(posts.observe(null, 3) == FramingSearch.Decision.NEXT) }
    check(posts.observe(tiny, 2) == FramingSearch.Decision.FIT)
    val takeover = FramingSearch(true)
    check(takeover.observe(tiny, 2) == FramingSearch.Decision.NEXT)
    check(takeover.observe(onlyBatter, 2) == FramingSearch.Decision.FIT)
    val inferredWicket = sight(distant).copy(wicket = WicketObservation(distant,null,portrait,true))
    check(fit.crop(inferredWicket,wide,4f,true) == wide)
    fun observe(xs: List<Int>, joints: List<Joint>?): WicketObservation? {
        val pixels = IntArray(360 * 640) { 0x222222 }
        for (x in xs) for (y in 210 until 310) for (dx in 0..3) pixels[y*360+x+dx] = 0xeeeeee
        return fit.observe(pixels,360,640,0,256,360,1152) { joints }
    }
    val adjacent = listOf(120,134)
    val partial = checkNotNull(observe(adjacent,pose))
    check(partial.partial && abs(partial.wicket.left.y - 566f/1152) < .001f)
    check(abs(checkNotNull(partial.batter).ankleY - 566f/1152) < .001f)
    check(partial.agrees(checkNotNull(observe(adjacent,posture(152)))))
    check(!partial.agrees(partial.copy(batter = partial.batter.copy(hipX = .82f))))
    val pan = checkNotNull(observe(adjacent.map { it + 12 },posture(162)))
    check(!fit.agrees(partial.wicket, pan.wicket) && partial.agrees(pan))
    check(!partial.agrees(pan.copy(batter = partial.batter)))
    check(observe(adjacent,null) == null && observe(adjacent,profile) == null)
    check(observe(listOf(120),pose) == null)
    val complete = checkNotNull(observe(adjacent + 148,null))
    check(complete.batter == null && complete.agrees(partial))
    check(observe(adjacent + 148,posture(150,500)) == null) // background uprights
    check(observe(adjacent + 148,posture(300)) == null) // other end
    // Four-row horizontal obstructions split both upright tracks into short fragments.
    val net = IntArray(360*640) { 0x444444 }
    for (x in adjacent) for (y in 210 until 310) if (y % 17 >= 4)
        for (dx in 0..3) net[y*360+x+dx] = 0xaaaaaa
    check(WicketDetector.detectWithBatter(net,360,640,body) == null)
    check(fit.observe(net,360,640,0,0,360,640) { null } == null)
    val throughNet = checkNotNull(fit.observe(net,360,640,0,0,360,640) { pose })
    check(throughNet.partial && abs(throughNet.wicket.top.x * 360 - 136) < 1)
    check(fit.observe(net,360,640,0,0,360,640) { posture(300) } == null)
    val dir = java.nio.file.Files.createTempDirectory("align").toFile()
    try {
        WicketHistory.save(dir,distant,10)
        WicketHistory.save(dir,null,20)
        WicketHistory.save(dir,tile,30)
        check(WicketHistory.read(dir,19)==distant && WicketHistory.read(dir,25)==null)
        check(WicketHistory.read(dir)==tile)
    } finally { dir.deleteRecursively() }
    println("PASS: shared sensor crop, off-center framing, posture fallback, stable wicket checks and guide history")
}
