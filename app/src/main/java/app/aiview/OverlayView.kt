package app.aiview

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View

/** Draws the boxes. Between camera results it slides them along their motion, so they look smooth. */
class OverlayView(context: Context) : View(context) {
    class Label(val id: Int, val text: String, val box: Box, val vx: Float, val vy: Float, val at: Long)

    private var items = emptyList<Label>()
    private val dp = resources.displayMetrics.density
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f * dp }
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; textSize = 15f * dp; typeface = Typeface.DEFAULT_BOLD
    }
    private val colors = intArrayOf(
        0xFF3DF5A6.toInt(), 0xFF4FC3F7.toInt(), 0xFFFFD54F.toInt(), 0xFFFF8A65.toInt(),
        0xFFCE93D8.toInt(), 0xFFAED581.toInt(), 0xFFF48FB1.toInt()
    )

    /** Call on the UI thread with copies: the camera thread keeps changing its tracks. */
    fun show(labels: List<Label>) {
        items = labels
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.elapsedRealtime()
        var moving = false
        for (item in items) {
            val dt = (now - item.at).coerceIn(0L, Track.MAX_PREDICT_MS)
            if (dt < Track.MAX_PREDICT_MS) moving = true
            val b = item.box.shifted(item.vx * dt, item.vy * dt)
            val l = b.left * width
            val t = b.top * height
            val color = colors[item.id % colors.size]
            boxPaint.color = color
            tagPaint.color = color
            canvas.drawRoundRect(l, t, b.right * width, b.bottom * height, 8 * dp, 8 * dp, boxPaint)

            val w = textPaint.measureText(item.text) + 12 * dp
            val h = 22 * dp
            val x = l.coerceIn(0f, (width - w).coerceAtLeast(0f))
            val y = (if (t - h >= 0) t - h else t).coerceIn(0f, (height - h).coerceAtLeast(0f))
            canvas.drawRect(x, y, x + w, y + h, tagPaint)
            canvas.drawText(item.text, x + 6 * dp, y + h - 6 * dp, textPaint)
        }
        if (moving) postInvalidateOnAnimation()
    }
}
