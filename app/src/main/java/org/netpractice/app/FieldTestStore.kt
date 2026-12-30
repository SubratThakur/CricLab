package org.netpractice.app

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** One private sidecar per test. All times use the camera event clock (System.nanoTime). */
internal class FieldTestStore private constructor(private val directory: File) {
    private val file = File(directory, FILE)

    val marked: Int get() = synchronized(lock) { read().getProperty("observations").toInt() }

    fun mark(atNanos: Long): Boolean = update {
        require(getProperty("revealed") == null)
        val number = getProperty("observations").toInt() + 1
        setProperty("observations", number.toString())
        setProperty("mark.$number", atNanos.toString())
    }

    fun label(number: Int, expected: String?): Boolean = update {
        require(getProperty("revealed") == null && getProperty("mark.$number") != null &&
            (expected == null || expected in fieldTestShots))
        if (expected == null) remove("shot.$number") else setProperty("shot.$number", expected)
    }

    fun contact(number: Int, clip: String, timeMs: Long?): Boolean = update {
        require(getProperty("revealed") == null && getProperty("mark.$number") != null &&
            getProperty("clip.$clip") != null && '|' !in clip &&
            (timeMs == null || timeMs in 0..MAX_REVIEW_CONTACT_MS))
        if (timeMs == null) remove("contact.$number") else setProperty("contact.$number", "$clip|$timeMs")
    }

    fun conditions(value: String): Boolean = update {
        require(value.length <= 200)
        setProperty("conditions", value.trim())
    }

    fun reveal(): Boolean = update { setProperty("revealed", "true") }

    fun freezePredictions(predictions: Map<String, FieldTestPrediction>): Boolean = synchronized(lock) {
        if (predictions.isEmpty()) return true
        try {
            val data = read()
            var changed = false
            predictions.forEach { (clip, prediction) ->
                if (data.getProperty("clip.$clip") != null && data.getProperty("prediction.$clip") == null) {
                    data.setProperty("prediction.$clip", "${prediction.shot.orEmpty()}|${prediction.contactMs?.toString().orEmpty()}")
                    changed = true
                }
            }
            if (changed) write(data)
            true
        } catch (_: IOException) { false }
        catch (_: IllegalArgumentException) { false }
    }

    fun started(file: File, eventNanos: Long, triggeredNanos: Long, source: String): Boolean = update {
        require(getProperty("revealed") == null && file.parentFile == directory && file.extension == "mp4" && '|' !in source)
        val key = "clip.${file.name}"
        require(getProperty(key) == null)
        setProperty(key, "$eventNanos|$triggeredNanos|$source")
    }

    fun finished(file: File, savedAtNanos: Long, saved: Boolean): Boolean = update {
        require(getProperty("revealed") == null && file.parentFile == directory && getProperty("clip.${file.name}") != null)
        setProperty("done.${file.name}", if (saved) savedAtNanos.toString() else "failed")
    }

    fun report(predictions: Map<String, FieldTestPrediction>): FieldTestReport = synchronized(lock) {
        val data = read()
        val observations = (1..data.getProperty("observations").toInt()).map { number ->
            val reference = data.getProperty("contact.$number")?.split('|', limit = 2)?.let { fields ->
                fields.getOrNull(1)?.toLongOrNull()?.let { FieldTestContact(fields[0], it) }
            }
            FieldTestObservation(number, data.getProperty("mark.$number").toLong(), data.getProperty("shot.$number"), reference)
        }
        val attempts = data.stringPropertyNames().filter { it.startsWith("clip.") }.map { key ->
            val name = key.removePrefix("clip.")
            val (event, triggered, source) = data.getProperty(key).split('|', limit = 3)
            val done = data.getProperty("done.$name")
            val savedAt = done?.toLongOrNull()
            val outcome = when {
                done == "failed" -> FieldTestOutcome.FAILED
                savedAt != null -> FieldTestOutcome.SAVED
                File(directory, name).let { it.isFile && it.length() > 0 } ||
                    File(directory, "$name.removed").isFile -> FieldTestOutcome.RECOVERED
                else -> FieldTestOutcome.UNFINISHED
            }
            FieldTestAttempt(name, event.toLong(), triggered.toLong(), savedAt, source, outcome, File(directory, name).isExcluded())
        }
        val setup = FieldTestSetup(data.getProperty("epochMillis").toLong(), data.getProperty("device", ""),
            data.getProperty("requestedFps")?.toIntOrNull(), data.getProperty("deliverySource", ""),
            data.getProperty("conditions", ""), data.getProperty("revealed") == "true")
        val frozen = attempts.mapNotNull { attempt ->
            val saved = data.getProperty("prediction.${attempt.clip}")?.split('|', limit = 2) ?: return@mapNotNull null
            attempt.clip to FieldTestPrediction(saved.first().ifEmpty { null }, saved.getOrNull(1)?.toLongOrNull())
        }.toMap()
        fieldTestReport(setup, data.getProperty("started").toLong(), observations, attempts, predictions + frozen)
    }

    private fun update(change: Properties.() -> Unit): Boolean = synchronized(lock) {
        try {
            write(read().apply(change))
            true
        } catch (_: IOException) { false }
        catch (_: IllegalArgumentException) { false }
    }

    private fun read(): Properties = Properties().also { data ->
        file.inputStream().use(data::load)
        if (data.getProperty("version") != "1") throw IOException("Unknown field test file version")
    }

    private fun write(data: Properties) {
        val staging = File(directory, TEMP)
        try {
            staging.outputStream().use { output ->
                data.store(output, null)
                output.fd.sync()
            }
            Files.move(staging.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            staging.delete()
        }
    }

    companion object {
        const val FILE = "field-test.properties"
        const val TEMP = "$FILE.new"
        private val lock = Any()

        fun exists(dir: File): Boolean = File(dir, FILE).isFile

        fun existing(dir: File): FieldTestStore? = dir.takeIf(::exists)?.let(::FieldTestStore)

        fun open(dir: File, device: String = "", requestedFps: Int? = null, deliverySource: String = "",
                 atNanos: Long = System.nanoTime()): FieldTestStore = synchronized(lock) {
            existing(dir) ?: FieldTestStore(dir).apply {
                write(Properties().apply {
                    setProperty("version", "1")
                    setProperty("observations", "0")
                    setProperty("epochMillis", System.currentTimeMillis().toString())
                    setProperty("started", atNanos.toString())
                    setProperty("device", device)
                    requestedFps?.let { setProperty("requestedFps", it.toString()) }
                    setProperty("deliverySource", deliverySource)
                })
            }
        }
    }
}
