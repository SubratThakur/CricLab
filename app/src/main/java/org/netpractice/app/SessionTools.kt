package org.netpractice.app

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private fun File.flag(kind: String) = File(parentFile, "$name.$kind")
internal fun File.isExcluded() = flag("excluded").isFile
internal fun File.isFavourite() = flag("favourite").isFile
private fun File.setFlag(kind: String, value: Boolean): Boolean = runCatching {
    if (!isFile && !flag("removed").isFile) return false
    val marker = flag(kind)
    if (value) marker.createNewFile() || marker.isFile else !marker.exists() || marker.delete()
}.getOrDefault(false)

internal fun File.setFavourite(value: Boolean) = setFlag("favourite", value)
internal fun File.setExcluded(value: Boolean) = setFlag("excluded", value)
internal fun File.extraMisses() = runCatching {
    File(this,"misses.txt").readText().trim().toInt().coerceIn(0, 9999)
}.getOrDefault(0)
internal val PracticeSession.missedCount get() = directory?.extraMisses() ?: 0

@Synchronized internal fun File.adjustMisses(delta: Int): Boolean = runCatching {
    if (!isDirectory || delta !in setOf(-1,1)) return false
    val n = extraMisses() + delta
    if (n !in 0..9999) return false
    val temp = File(this, "misses.txt.new")
    temp.writeText(n.toString())
    Files.move(temp.toPath(), File(this, "misses.txt").toPath(),
        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    true
}.getOrDefault(false)

internal fun PracticeSession.needsNetsReview(i: Int) =
    call(i) != BallCall.WIDE && (result(i) == null || isEstimated(i))

internal fun PracticeSession.nextUnreviewed(after: Int = -1): Int? {
    val actual = if (directory?.verificationMode == true) MatchLedger.records(checkNotNull(directory)) else null
    for (step in 1..clips.size) {
        val i = (after + step) % clips.size
        if (if (actual != null) actual[clips[i].name].needsMatchReview()
            else needsNetsReview(i)) return i
    }
    return null
}

internal data class StorageEstimate(val available: Long, val protectedBytes: Long, val reclaimable: Long,
                                    val estimatedClips: Long, val sampled: Boolean)

internal fun storageEstimate(files: List<File>, available: Long): StorageEstimate {
    val clips = files.filter { it.isFile && it.length() > 0 }
    val sizes = clips.map { it.length() }.sorted()
    val typical = sizes.getOrNull(sizes.size / 2) ?: (6L * 1024 * 1024)
    val protectedBytes = clips.filter { it.isFavourite() }.sumOf { it.length() }
    return StorageEstimate(available, protectedBytes, sizes.sum() - protectedBytes,
        (available - 64L * 1024 * 1024).coerceAtLeast(0) / typical, sizes.isNotEmpty())
}

internal data class RepeatSetup(val automated: Boolean, val human: Boolean, val fps: Int,
                                val motion: Boolean, val profile: BallProfile?) {
    val source get() = if (!automated) "Manual" else if (human) "Bowler" else "Machine"
    fun save(dir: File): Boolean = runCatching {
        require(!dir.guestSession && !dir.verificationMode && dir.battingHand != null)
        val tmp = File(dir, "setup.properties.new")
        tmp.writeText(listOf(automated,human,fps,motion,profile?.type?.name ?: "-",profile?.color?.name ?: "-").joinToString("|"))
        Files.move(tmp.toPath(),File(dir,"setup.properties").toPath(),
            StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }.isSuccess

    companion object {
        fun read(dir: File): RepeatSetup? = runCatching {
            if (dir.guestSession || dir.verificationMode || dir.battingHand == null) return null
            val fields = File(dir,"setup.properties").readText().split('|')
            require(fields.size == 6)
            val ball = if (fields[4] == "-") null else BallProfile(BallType.valueOf(fields[4]), BallColor.valueOf(fields[5]))
            RepeatSetup(fields[0].toBooleanStrict(),fields[1].toBooleanStrict(),
                fields[2].toInt().also { require(it in listOf(30,60,120)) },fields[3].toBooleanStrict(),ball)
        }.getOrNull()
    }
}

internal fun PracticeSession.repeatSetup(): RepeatSetup? {
    val dir = directory ?: return null
    if (guest || dir.verificationMode || hand == null) return null
    RepeatSetup.read(dir)?.let { return it }
    val file = clips.lastOrNull() ?: return null
    // Older records lack camera settings. Reuse the current camera preference on repeat.
    return RepeatSetup(!file.name.endsWith("-manual.mp4"), !isAutomatic(clips.lastIndex) ||
        file.name.endsWith("-swing.mp4"), 0, true, file.ballProfile())
}
