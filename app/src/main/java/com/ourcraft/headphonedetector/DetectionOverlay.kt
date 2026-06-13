package com.ourcraft.headphonedetector

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class DetectionOverlay(context: Context) : View(context) {
    // ── Box paint with glow ──
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 12f
        alpha = 40
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        pathEffect = CornerPathEffect(16f)
    }

    // ── Corner accent markers ──
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }

    // ── Label background ──
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 30f
        setFakeBoldText(true)
        letterSpacing = 0.02f
    }
    private val confPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 22f
        letterSpacing = 0.01f
    }

    // ── Pulse ring ──
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        alpha = 0
    }

    // ── State ──
    private var detections: List<Detection> = emptyList()
    private var prevDetections: Map<String, RectF> = emptyMap()
    private var animationProgress = 1f
    private var pulseProgress = 0f
    private var pulseAnimator: ValueAnimator? = null

    // Per-detection alphas for fade-in
    private val detectionAlphas = mutableMapOf<String, Float>()
    private val detectionKeys = mutableMapOf<String, String>() // key -> stable key

    fun setDetections(next: List<Detection>) {
        // Build stable keys for tracking individual detections across frames
        val newKeys = mutableMapOf<String, String>()
        for (det in next) {
            val stableKey = "${det.label}_${(det.box.centerX() * 10).toInt()}_${(det.box.centerY() * 10).toInt()}"
            val displayKey = detKey(det)
            newKeys[displayKey] = stableKey
        }

        // Fade in new detections
        for ((displayKey, stableKey) in newKeys) {
            val prevKey = detectionKeys[displayKey]
            if (prevKey == null) {
                // New detection — start fade-in
                detectionAlphas[stableKey] = 0f
                triggerPulse()
            }
            // Carry over alpha from previous frame
            if (prevKey != null && prevKey != stableKey) {
                detectionAlphas[stableKey] = detectionAlphas[prevKey] ?: 0f
                detectionAlphas.remove(prevKey)
            }
        }

        // Clean up alphas for disappeared detections
        val activeStableKeys = newKeys.values.toSet()
        detectionAlphas.keys.retainAll { it in activeStableKeys }
        detectionKeys.clear()
        detectionKeys.putAll(newKeys)

        prevDetections = detections.associate { detKey(it) to RectF(it.box) }
        detections = next

        // Animate fade-in for new boxes
        if (animationProgress < 0.95f) {
            animationProgress += 0.05f
        }
        invalidate()
    }

    private fun triggerPulse() {
        pulseAnimator?.cancel()
        pulseProgress = 0f
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 600L
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener {
                pulseProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // Fade-in animation
        for (key in detectionAlphas.keys) {
            val current = detectionAlphas[key] ?: 0f
            if (current < 1f) {
                detectionAlphas[key] = min(1f, current + 0.08f)
            }
        }

        detections.forEachIndexed { index, detection ->
            val alpha = detectionAlphas.values.elementAtOrNull(index) ?: 1f
            val rect = RectF(
                detection.box.left * width,
                detection.box.top * height,
                detection.box.right * width,
                detection.box.bottom * height
            )

            val conf = detection.confidence
            val color = confidenceColor(conf)

            // ── 1. Glow halo ──
            glowPaint.color = color
            glowPaint.alpha = (40 * alpha).toInt()
            canvas.drawRect(rect, glowPaint)

            // ── 2. Main box ──
            boxPaint.color = color
            boxPaint.alpha = (255 * alpha).toInt()
            canvas.drawRect(rect, boxPaint)

            // ── 3. Corner accents ──
            cornerPaint.color = color
            cornerPaint.alpha = (200 * alpha).toInt()
            val cornerLen = min(rect.width(), rect.height()) * 0.2f
            drawCorners(canvas, rect, cornerLen)

            // ── 4. Pulse ring on fresh detection ──
            if (pulseProgress > 0f && index == 0) {
                val pulseScale = 1f + (1f - pulseProgress) * 0.3f
                val pulseAlpha = (pulseProgress * 100).toInt()
                val cx = rect.centerX()
                val cy = rect.centerY()
                val pw = rect.width() * pulseScale
                val ph = rect.height() * pulseScale
                pulsePaint.color = color
                pulsePaint.alpha = pulseAlpha
                canvas.drawRoundRect(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2, 24f, 24f, pulsePaint)
            }

            // ── 5. Label background with gradient ──
            val labelText = detection.label
            val confText = "${(conf * 100).toInt()}%"
            val fullText = "$labelText  $confText"
            val textWidth = labelPaint.measureText(fullText) + 28f
            val textHeight = 46f
            val top = max(0f, rect.top - textHeight - 8f)
            val labelRect = RectF(rect.left, top, rect.left + textWidth, top + textHeight)

            // Gradient background
            val gradient = LinearGradient(
                labelRect.left, labelRect.top,
                labelRect.right, labelRect.bottom,
                intArrayOf(
                    Color.argb((220 * alpha).toInt(), Color.red(color), Color.green(color), Color.blue(color)),
                    Color.argb((180 * alpha).toInt(), Color.red(color) / 2, Color.green(color) / 2, Color.blue(color) / 2)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            labelBgPaint.shader = gradient
            canvas.drawRoundRect(labelRect, 12f, 12f, labelBgPaint)
            labelBgPaint.shader = null

            // ── 6. Text ──
            labelPaint.alpha = (255 * alpha).toInt()
            canvas.drawText(labelText, labelRect.left + 14f, labelRect.top + 30f, labelPaint)

            confPaint.color = Color.argb((200 * alpha).toInt(), 255, 255, 255)
            val labelTextWidth = labelPaint.measureText(labelText)
            canvas.drawText(confText, labelRect.left + 16f + labelTextWidth, labelRect.top + 30f, confPaint)

            // ── 7. Confidence bar at bottom of label ──
            val barWidth = labelRect.width() - 12f
            val barHeight = 4f
            val barLeft = labelRect.left + 6f
            val barTop = labelRect.bottom - barHeight - 3f
            val barBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb(60, 255, 255, 255)
            }
            canvas.drawRoundRect(barLeft, barTop, barLeft + barWidth, barTop + barHeight, 2f, 2f, barBgPaint)
            val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb((200 * alpha).toInt(), 255, 255, 255)
            }
            canvas.drawRoundRect(barLeft, barTop, barLeft + barWidth * conf, barTop + barHeight, 2f, 2f, barFillPaint)
        }
    }

    private fun drawCorners(canvas: Canvas, rect: RectF, len: Float) {
        // Top-left
        canvas.drawLine(rect.left, rect.top + len, rect.left, rect.top, cornerPaint)
        canvas.drawLine(rect.left, rect.top, rect.left + len, rect.top, cornerPaint)
        // Top-right
        canvas.drawLine(rect.right - len, rect.top, rect.right, rect.top, cornerPaint)
        canvas.drawLine(rect.right, rect.top, rect.right, rect.top + len, cornerPaint)
        // Bottom-left
        canvas.drawLine(rect.left, rect.bottom - len, rect.left, rect.bottom, cornerPaint)
        canvas.drawLine(rect.left, rect.bottom, rect.left + len, rect.bottom, cornerPaint)
        // Bottom-right
        canvas.drawLine(rect.right - len, rect.bottom, rect.right, rect.bottom, cornerPaint)
        canvas.drawLine(rect.right, rect.bottom - len, rect.right, rect.bottom, cornerPaint)
    }

    private fun confidenceColor(conf: Float): Int {
        return when {
            conf >= 0.7f -> Color.rgb(16, 185, 129)   // green
            conf >= 0.45f -> Color.rgb(6, 182, 212)    // cyan
            conf >= 0.3f -> Color.rgb(245, 158, 11)    // amber
            else -> Color.rgb(239, 68, 68)              // red
        }
    }

    private fun detKey(d: Detection): String = "${d.label}_${d.box.left}_${d.box.top}"

}
