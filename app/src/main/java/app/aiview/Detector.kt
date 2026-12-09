package app.aiview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** EfficientDet-Lite running on the phone. Must be used from a single thread. */
class Detector(context: Context, asset: String, private val size: Int) : AutoCloseable {
    private val labels = context.assets.open("labels.txt").bufferedReader().readLines()
    private val interpreter: Interpreter
    private val input = ByteBuffer.allocateDirect(size * size * 3).order(ByteOrder.nativeOrder())
    private val bytes = ByteArray(size * size * 3)
    private val pixels = IntArray(size * size)
    private val scaled = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(scaled)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        val model = context.assets.openFd(asset).use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use {
                it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }
        val cores = Runtime.getRuntime().availableProcessors()
        interpreter = Interpreter(model, Interpreter.Options().setNumThreads(cores.coerceIn(1, 4)))
    }

    fun detect(picture: Bitmap, minScore: Float): List<Detection> {
        canvas.drawBitmap(picture, null, Rect(0, 0, size, size), paint)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        var j = 0
        for (p in pixels) {
            bytes[j++] = (p shr 16).toByte()
            bytes[j++] = (p shr 8).toByte()
            bytes[j++] = p.toByte()
        }
        input.rewind()
        input.put(bytes)
        input.rewind()

        val boxes = Array(1) { Array(25) { FloatArray(4) } }
        val classes = Array(1) { FloatArray(25) }
        val scores = Array(1) { FloatArray(25) }
        val count = FloatArray(1)
        interpreter.runForMultipleInputsOutputs(
            arrayOf<Any>(input), mapOf<Int, Any>(0 to boxes, 1 to classes, 2 to scores, 3 to count)
        )

        val found = ArrayList<Detection>()
        for (i in 0 until count[0].toInt().coerceAtMost(25)) {
            if (scores[0][i] < minScore) continue
            val label = labels.getOrNull(classes[0][i].toInt()) ?: continue
            if (label == "???") continue
            val b = boxes[0][i]   // top, left, bottom, right
            val box = Box(b[1].coerceIn(0f, 1f), b[0].coerceIn(0f, 1f), b[3].coerceIn(0f, 1f), b[2].coerceIn(0f, 1f))
            if (box.width > 0f && box.height > 0f) found.add(Detection(label, scores[0][i], box))
        }
        return found
    }

    override fun close() {
        interpreter.close()
        scaled.recycle()
    }
}
