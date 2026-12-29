package org.netpractice.app

import android.content.res.AssetManager
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Single-threaded MoveNet inference shared by capture and clip analysis. */
internal class MoveNet(assets: AssetManager) : AutoCloseable {
    private val model = assets.open("movenet.tflite").use { stream ->
        val bytes = stream.readBytes()
        ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply { put(bytes); rewind() }
    }
    private val input = ByteBuffer.allocateDirect(SIZE * SIZE * 3).order(ByteOrder.nativeOrder())
    private val output = Array(1) { Array(1) { Array(17) { FloatArray(3) } } }
    private val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(2))

    fun infer(rgb: ByteArray): List<Joint> {
        input.clear()
        input.put(rgb)
        input.rewind()
        interpreter.run(input, output)
        return output[0][0].map { point -> Joint(point[1], point[0], point[2]) }
    }

    override fun close() = interpreter.close()

    companion object { const val SIZE = 192 }
}
