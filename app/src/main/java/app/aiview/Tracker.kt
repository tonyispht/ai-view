package app.aiview

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Box in 0..1 coordinates of the visible camera picture. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val cx get() = (left + right) / 2f
    val cy get() = (top + bottom) / 2f
    private val area get() = max(0f, width) * max(0f, height)

    fun shifted(dx: Float, dy: Float) = Box(left + dx, top + dy, right + dx, bottom + dy)

    fun iou(o: Box): Float {
        val w = min(right, o.right) - max(left, o.left)
        val h = min(bottom, o.bottom) - max(top, o.top)
        if (w <= 0f || h <= 0f) return 0f
        val inter = w * h
        return inter / (area + o.area - inter)
    }
}

data class Detection(val label: String, val score: Float, val box: Box)

class Track(val id: Int, var label: String, var score: Float, var box: Box, var seenAt: Long) {
    var vx = 0f   // picture widths per millisecond
    var vy = 0f
    var hits = 1
    var confirmed = false
    private val votes = HashMap<String, Float>().apply { put(label, score) }

    /** Where the box should be at [time], assuming it keeps moving as it was. */
    fun predict(time: Long): Box {
        val dt = (time - seenAt).coerceIn(0L, MAX_PREDICT_MS).toFloat()
        return box.shifted(vx * dt, vy * dt)
    }

    fun update(d: Detection, time: Long) {
        val dt = (time - seenAt).coerceAtLeast(1L).toFloat()
        vx = 0.5f * vx + 0.5f * (d.box.cx - box.cx) / dt
        vy = 0.5f * vy + 0.5f * (d.box.cy - box.cy) / dt
        val p = predict(time)
        val a = 0.7f   // weight of the new measurement; higher = snappier, lower = steadier
        box = Box(
            p.left + a * (d.box.left - p.left), p.top + a * (d.box.top - p.top),
            p.right + a * (d.box.right - p.right), p.bottom + a * (d.box.bottom - p.bottom)
        )
        // The name is decided by accumulated votes so it does not flicker between look-alikes.
        votes.keys.toList().forEach { votes[it] = votes.getValue(it) * 0.8f }
        votes[d.label] = (votes[d.label] ?: 0f) + d.score
        label = votes.maxByOrNull { it.value }!!.key
        if (d.label == label) score = 0.6f * d.score + 0.4f * score
        seenAt = time
        hits++
    }

    companion object { const val MAX_PREDICT_MS = 250L }
}

/** Gives each object a stable number from frame to frame. */
class Tracker(private val keepMs: Long = 600L) {
    private val tracks = ArrayList<Track>()
    private var nextId = 1

    fun reset() = tracks.clear()

    fun update(detections: List<Detection>, time: Long): List<Track> {
        // Score every possible pairing, then take the best ones first.
        val pairs = ArrayList<Triple<Float, Track, Int>>()
        for (t in tracks) {
            val p = t.predict(time)
            detections.forEachIndexed { i, d ->
                val m = match(t, p, d)
                if (m > 0f) pairs.add(Triple(m, t, i))
            }
        }
        pairs.sortByDescending { it.first }
        val usedTracks = HashSet<Int>()
        val usedDetections = HashSet<Int>()
        for ((_, t, i) in pairs) {
            if (t.id in usedTracks || i in usedDetections) continue
            t.update(detections[i], time)
            usedTracks.add(t.id)
            usedDetections.add(i)
        }
        detections.forEachIndexed { i, d ->
            if (i !in usedDetections) tracks.add(Track(nextId++, d.label, d.score, d.box, time))
        }
        tracks.removeAll {
            val age = time - it.seenAt
            age > keepMs || (!it.confirmed && age > 0L)   // one-frame blips vanish at once
        }
        tracks.forEach { if (it.hits >= 2 || it.score >= 0.7f) it.confirmed = true }
        return tracks.filter { it.confirmed }
    }

    private fun match(t: Track, predicted: Box, d: Detection): Float {
        val iou = predicted.iou(d.box)
        if (t.label == d.label) {
            if (iou >= 0.2f) return 1f + iou
            // Fast camera pans: boxes may not overlap, so allow a nearby, similar-sized one.
            val dist = hypot(predicted.cx - d.box.cx, predicted.cy - d.box.cy)
            val reach = 0.8f * max(predicted.width, predicted.height)
            val ratio = (d.box.width * d.box.height) / max(1e-6f, predicted.width * predicted.height)
            return if (dist < reach && ratio in 0.5f..2f) 0.5f * (1f - dist / reach) else 0f
        }
        return if (iou >= 0.6f) iou else 0f
    }
}
