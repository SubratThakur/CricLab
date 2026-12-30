package org.netpractice.app

fun main() {
    for (sensor in listOf(0,90,180,270)) for (display in listOf(0,90,180,270)) {
        val fixed = portraitDisplayRotation(sensor, display)
        check((sensor - fixed + 360) % 180 == 90)
        if ((sensor - display + 360) % 180 == 90) check(fixed == display)
    }
    val full = batterWindow(200f,0f,600f,1000f,null)
    check(full == BatterWindow(0f,0f,1000f))
    val pins = Wicket(Pin(.47f,.8f),Pin(.53f,.8f),Pin(.5f,.70f))
    val focus = batterWindow(200f,0f,600f,1000f,pins)
    check(focus.size == 450f && focus.x+focus.size/2 == 500f)
    check(focus.y < 700f && focus.y+focus.size > 800f)
    val now = 10_000_000_000L
    val elapsed = now + 8_000_000_000L
    check(frameTime(now-20_000_000, now, elapsed) == now-20_000_000)
    check(frameTime(elapsed-80_000_000, now, elapsed) == now-80_000_000)
    check(frameTime(10L,now,elapsed) == now)
    val joints = MutableList(17) { Joint(.4f,.40f,.8f) }
    joints[15] = Joint(.4f,.85f,.9f)
    val pose = PoseFrame(0,joints)
    check(framingHint(pose,120) == null)
    check(framingHint(pose,19)?.contains("Low light") == true)
    check(framingHint(pose,249)?.contains("Glare") == true)
    joints[15] = Joint(.4f,.99f,.9f)
    check(framingHint(pose,120)?.contains("room") == true)
    joints[15] = Joint(.4f,.8f,.1f)
    joints[16] = joints[15]
    check(framingHint(pose,120)?.contains("feet") == true)
    println("PASS: camera clock alignment, bounded wicket crop and framing advice")
}
