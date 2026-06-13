package com.ourcraft.headphonedetector

import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

class DetectionProcessor(
    private val iouMatchThreshold: Float = 0.42f,
    private val emaAlpha: Float = 0.35f,
    private val holdFrames: Int = 14
) {
    private data class Track(
        var label: String,
        var box: RectF,
        var confidence: Float,
        var missed: Int = 0,
        var hits: Int = 1
    )

    private val tracks = mutableListOf<Track>()

    fun process(raw: List<Detection>): List<Detection> {
        val matched = BooleanArray(tracks.size)
        val usedRaw = BooleanArray(raw.size)

        raw.forEachIndexed { rawIndex, detection ->
            var bestIndex = -1
            var bestIou = 0f
            tracks.forEachIndexed { trackIndex, track ->
                if (matched[trackIndex]) return@forEachIndexed
                val score = iou(detection.box, track.box)
                if (score > bestIou && score >= iouMatchThreshold) {
                    bestIou = score
                    bestIndex = trackIndex
                }
            }
            if (bestIndex >= 0) {
                val track = tracks[bestIndex]
                track.label = detection.label
                track.box = smooth(track.box, detection.box)
                track.confidence = emaAlpha * detection.confidence + (1f - emaAlpha) * track.confidence
                track.missed = 0
                track.hits += 1
                matched[bestIndex] = true
                usedRaw[rawIndex] = true
            }
        }

        raw.forEachIndexed { index, detection ->
            if (!usedRaw[index]) {
                tracks += Track(detection.label, RectF(detection.box), detection.confidence)
            }
        }

        tracks.forEachIndexed { index, track ->
            if (index !in matched.indices || !matched[index]) {
                track.missed += 1
                track.confidence *= 0.94f
            }
        }
        tracks.removeAll { it.missed > holdFrames || it.confidence < 0.12f }

        return tracks
            .filter { it.hits >= 1 && it.confidence >= 0.18f }
            .map { Detection(it.label, it.confidence, RectF(it.box)) }
            .sortedByDescending { it.confidence }
            .let { suppressOverlaps(it) }
    }

    private fun smooth(old: RectF, next: RectF): RectF {
        return RectF(
            emaAlpha * next.left + (1f - emaAlpha) * old.left,
            emaAlpha * next.top + (1f - emaAlpha) * old.top,
            emaAlpha * next.right + (1f - emaAlpha) * old.right,
            emaAlpha * next.bottom + (1f - emaAlpha) * old.bottom
        )
    }

    private fun suppressOverlaps(detections: List<Detection>): List<Detection> {
        val result = mutableListOf<Detection>()
        for (detection in detections) {
            val overlaps = result.any { iou(it.box, detection.box) > 0.72f }
            if (!overlaps) result += detection
        }
        return result
    }

    private fun iou(a: RectF, b: RectF): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)
        if (right <= left || bottom <= top) return 0f
        val intersection = (right - left) * (bottom - top)
        val union = a.width() * a.height() + b.width() * b.height() - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    fun reset() {
        tracks.clear()
    }
}
