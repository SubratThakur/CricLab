package org.netpractice.app

import java.nio.file.Files

fun main() {
    val root = Files.createTempDirectory("storage").toFile()
    try {
        val s = SessionStore(root)
        val dir = s.newSession(70, emptyList(), true)
        repeat(3) {
            val file = s.nextClip(dir).apply { writeText("video") }
            check(s.recordAnalysis(file, ClipAnalysis(shot=Shot(30.0,35.0))))
        }
        val entry = s.sessions().single()
        val score = entry.scorecard()
        s.activeSession = dir
        check(!s.delete(entry) && s.deleteVideos(entry, setOf(0,2)) == 0)
        s.activeSession = null
        check(s.deleteVideos(entry, setOf(0,2)) == 2)
        val loaded = SessionStore(root).sessions().single()
        check(loaded.clips == entry.clips && loaded.scorecard() == score)
        check(loaded.clips.map { it.isFile } == listOf(false,true,false))
        check(loaded.analysis(0) != null && s.snapshot(loaded.clips[2]) != null)
        check(s.deleteVideos(loaded, setOf(1)) == 1)
        check(!s.discardEmptySession(dir) && s.sessions().single().scorecard() == score)
        check(s.saveShot(loaded, 0, Shot(20.0,80.0)))
        check(s.delete(loaded) && s.sessions().isEmpty())
        println("Storage tests passed")
    } finally { root.deleteRecursively() }
}
