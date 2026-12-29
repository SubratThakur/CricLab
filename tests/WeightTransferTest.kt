package org.netpractice.app

fun main() {
    val event = 3000L
    fun pose(time: Long, shift: Float): PoseFrame {
        val joints = MutableList(17) { Joint(0f, 0f, 0f) }
        for (side in 0..1) {
            val x = .42f + side * .12f
            joints[5 + side] = Joint(x + shift, .3f, .9f)
            joints[11 + side] = Joint(x + shift, .5f, .9f)
            joints[15 + side] = Joint(x, .76f, .9f)
        }
        return PoseFrame(time, joints)
    }
    fun shot(label: String?, shift: Float): WeightTransferShot {
        val poses = listOf(-800, -720, -640, -80, 0, 80).map { pose(event + it, if (it >= -80) shift else 0f) }
        return WeightTransferShot(label, poses, event, 1f)
    }
    val groups = compareWeightTransfer(listOf(shot("Possible straight drive", .04f),
        shot("angled drive", -.08f), shot("Possible sweep", .02f), shot(null, .04f),
        WeightTransferShot("drive", emptyList(), event, 1f)))
    check(groups.size == 2)
    val drive = groups.single { it.family == "Drive" }
    check(drive.count == 2 && kotlin.math.abs(drive.median - .3f) < .001f)
    check(groups.single { it.family == "Sweep" }.count == 1)
    check(compareWeightTransfer(listOf(shot("unknown", .04f))).isEmpty())
    check(compareWeightTransfer(listOf(shot("drive", .04f).copy(aspectRatio = 0f))).isEmpty())
    check(transferFamily("Possible lofted drive") == "Lofted drive")
    println("PASS: weight transfer family grouping, median and missing evidence")
}
