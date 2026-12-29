package org.netpractice.app

fun main() {
    fun pose(t: Long, x: Float, missing: Int = -1, mirror: Boolean = false): PoseFrame {
        val joints = MutableList(17) { Joint(.5f, .3f, .8f) }
        for (i in 9..10) joints[i] = Joint(x, .4f, .8f)
        for (i in 11..12) joints[i] = Joint(.4f, .5f, .8f)
        joints[15] = Joint(.2f, .9f, .8f)
        joints[16] = Joint(.8f, .9f, .8f)
        if (missing >= 0) joints[missing] = Joint(.2f, .3f, .1f)
        return PoseFrame(t, if (mirror) joints.map { it.copy(x = 1f-it.x) } else joints)
    }
    val sequence = listOf(pose(0,.2f), pose(40,.24f), pose(120,.4f), pose(160,.48f))
    val frames = motionFrames(sequence.reversed() + sequence.first(), 1f)
    check(frames.map { it.timeMs } == listOf(0L,40L,120L,160L))
    check(frames.all { it.leftPercent == 67 })
    check(frames.map { it.swingPercent } == listOf(50,83,100,100))
    check(motionFrames(listOf(pose(0,.3f,mirror=true)),1f).single().leftPercent == 67)
    val uncertain = motionFrames(sequence + pose(200,.5f,9) + pose(240,.5f,15) + pose(500,.6f),1f)
    check(uncertain[4].swingPercent == null && uncertain[5].leftPercent == null)
    check(uncertain.last().swingPercent == null)
    check(motionFrames(sequence.map { pose(it.timeMs,.3f) },1f).all { it.swingPercent == null })
    check(motionFrames(sequence,Float.NaN).isEmpty())
    println("PASS: timestamped balance, wrist motion, mirroring and missing evidence")
}
