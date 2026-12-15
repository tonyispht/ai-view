package app.aiview

import kotlin.math.exp
import kotlin.math.ln

/**
 * Turns D-FINE's raw output into detections.
 * [logits] holds one score per class for each candidate box, [boxes] holds centre x, centre y,
 * width and height (0..1) for each. Names of "???" are unused classes.
 */
fun decode(
    logits: FloatArray, boxes: FloatArray, labels: List<String>, minScore: Float, limit: Int = 25
): List<Detection> {
    val classes = labels.size
    // Compare before the sigmoid, so most of the thousands of values need no maths.
    val cut = ln(minScore / (1f - minScore))
    val found = ArrayList<Detection>()
    for (i in 0 until boxes.size / 4) {
        var best = -1
        var top = cut
        for (c in 0 until classes) {
            val v = logits[i * classes + c]
            if (v >= top && labels[c] != "???") { top = v; best = c }
        }
        if (best < 0) continue
        val cx = boxes[i * 4]
        val cy = boxes[i * 4 + 1]
        val w = boxes[i * 4 + 2]
        val h = boxes[i * 4 + 3]
        val box = Box(
            (cx - w / 2).coerceIn(0f, 1f), (cy - h / 2).coerceIn(0f, 1f),
            (cx + w / 2).coerceIn(0f, 1f), (cy + h / 2).coerceIn(0f, 1f)
        )
        if (box.width > 0f && box.height > 0f) {
            found.add(Detection(labels[best], 1f / (1f + exp(-top)), box))
        }
    }
    // The model sometimes reports one object twice; keep the surer copy.
    val kept = ArrayList<Detection>()
    for (d in found.sortedByDescending { it.score }) {
        if (kept.size >= limit) break
        if (kept.none { it.label == d.label && it.box.iou(d.box) > 0.7f }) kept.add(d)
    }
    return kept
}
