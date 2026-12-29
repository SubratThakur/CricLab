package org.netpractice.app

fun main() {
    val dir = java.nio.file.Files.createTempDirectory("wickets").toFile()
    try {
        val a = Wicket(Pin(.4f,.7f), Pin(.49f,.7f), Pin(.45f,.51f))
        val b = a.copy(top = Pin(.45f,.53f))
        check(runCatching { a.copy(right = a.left) }.isFailure)
        check(runCatching { a.copy(top = Pin(.42f,.8f)) }.isFailure)
        check(runCatching { a.copy(top = Pin(Float.NaN,.5f)) }.isFailure)
        WicketHistory.save(dir,a,10)
        WicketHistory.save(dir,b,50)
        check(WicketHistory.read(dir,9) == null)
        check(WicketHistory.read(dir,20) == a)
        check(WicketHistory.read(dir,50) == b)
        dir.resolve("wicket.txt").appendText("bad record\n")
        check(WicketHistory.read(dir) == b)
        println("PASS: wicket pin validation, calibration history, damaged record")
    } finally { dir.deleteRecursively() }
}
