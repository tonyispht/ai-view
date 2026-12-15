package app.aiview

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** D-FINE running on the phone. Must be used from a single thread. */
class Detector(context: Context, asset: String, labelAsset: String) : AutoCloseable {
    private val labels = context.assets.open(labelAsset).bufferedReader().readLines().filter { it.isNotEmpty() }
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val input = ByteBuffer.allocateDirect(3 * SIZE * SIZE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val values = FloatArray(3 * SIZE * SIZE)
    private val pixels = IntArray(SIZE * SIZE)
    private val scaled = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(scaled)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        val model = context.assets.open(asset).use { it.readBytes() }
        val cores = Runtime.getRuntime().availableProcessors()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(cores.coerceIn(1, 4))
            session = env.createSession(model, options)
        }
    }

    fun detect(picture: Bitmap, minScore: Float): List<Detection> {
        canvas.drawBitmap(picture, null, Rect(0, 0, SIZE, SIZE), paint)
        scaled.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        // The model wants all red values, then all green, then all blue, each 0..1.
        val plane = SIZE * SIZE
        for (i in 0 until plane) {
            val p = pixels[i]
            values[i] = ((p shr 16) and 0xFF) / 255f
            values[plane + i] = ((p shr 8) and 0xFF) / 255f
            values[2 * plane + i] = (p and 0xFF) / 255f
        }
        input.rewind()
        input.put(values)
        input.rewind()

        val shape = longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())
        OnnxTensor.createTensor(env, input, shape).use { tensor ->
            session.run(mapOf("images" to tensor)).use { result ->
                return decode(floats(result, "logits"), floats(result, "boxes"), labels, minScore)
            }
        }
    }

    private fun floats(result: OrtSession.Result, name: String): FloatArray {
        val buffer = (result.get(name).get() as OnnxTensor).floatBuffer
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    override fun close() {
        session.close()
        scaled.recycle()
    }

    private companion object { const val SIZE = 640 }
}
