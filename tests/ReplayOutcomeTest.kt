package org.netpractice.app

fun main() {
    val w = ShotOutcome("W",ShotRule.CONFIRMED_WICKET)
    val four = ShotOutcome("4",ShotRule.GROUND_BOUNDARY)
    val m = MatchEntry("", "6", "4", "0")
    check(replayOutcome(m,w,false).corner == "0  ·  Match")
    check(replayOutcome(m.copy(actual = null),null,true).corner == "4  ·  Prediction")
    check(replayOutcome(m.copy(actual = null,suggestion = "W"),null,true).headline == null)
    check(replayOutcome(null,w,false).headline == "WICKET")
    check(replayOutcome(null,w,true).code == null)
    check(replayOutcome(null,null,false).corner == "Unscored")
    check(replayOutcome(null,four,false).corner == "4  ·  Nets")
    check(replayOutcome(null, four, false, matchSession = true).corner == "4  ·  Virtual")
    check(replayOutcome(null, w, false, matchSession = true).source == "Virtual")
    check(replayOutcome(m, four, false, matchSession = true).source == "Match")
    for (code in matchOutcomes.keys) {
        val result = replayOutcome(m.copy(actual = code),four,true)
        check(result.code == code)
        check(result.inCentre(3500,6000,null,true) == (code in setOf("4","6","W")))
    }
    val prediction = m.copy(actual = null, suggestion = "6")
    check(replayOutcome(prediction, four, true).corner == "4  ·  Estimate")
    val noBallFour = MatchDelivery(bat = 4, call = MatchCall.NO_BALL, boundary = MatchBoundary.FOUR)
    check(ReplayOutcome(noBallFour.primary, "Match", noBallFour).rayCode == "4")
    val r = replayOutcome(null,four,true)
    check(!r.inCentre(2349,6000,2000,true))
    check(r.inCentre(2350,6000,2000,true))
    check(!r.inCentre(3300,6000,2000,true))
    check(!r.inCentre(2400,6000,2000,false))
    check(!r.inCentre(6000,6000,5800,true))
    check(r.inCentre(3600,6000,-1,true))
    println("PASS: replay precedence, all match outcomes, review states, contact and pause")
}
