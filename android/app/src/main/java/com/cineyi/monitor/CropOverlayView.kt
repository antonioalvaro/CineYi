package com.cineyi.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

enum class FrameMask(
    val label: String,
    val aspect: Float,
    val zoomToFill: Boolean
) {
    ZOOM_16_9("16:9\nZOOM", 16f / 9f, true),
    MASK_16_9("16:9\nMASK", 16f / 9f, false),
    C4K("C4K\n1.90:1", 4096f / 2160f, true),
    RATIO_3_2("3:2\nMASK", 3f / 2f, true),
    RATIO_1_1("1:1\nMASK", 1f, false),
    RATIO_9_16("9:16\nMASK", 9f / 16f, false),
    OFF("MASK\nOFF", 0f, false);

    fun next(): FrameMask = entries[(ordinal + 1) % entries.size]
}

/**
 * Draws framing masks (16:9 Zoom/Mask, C4K 1.90:1, 3:2, 1:1, 9:16) matching
 * GlVideoMonitorView's exact desqueeze & zoom transform, plus a red tally border when recording.
 */
class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var frameMask: FrameMask = FrameMask.ZOOM_16_9
        set(value) {
            field = value
            invalidate()
        }

    var desqueeze133: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var isRecording: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var videoAspectRatio: Float = 4f / 3f
        set(value) {
            if (value > 0.1f) {
                field = value
                invalidate()
            }
        }

    private val maskPaint = Paint().apply {
        color = Color.argb(185, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val linePaint = Paint().apply {
        color = Color.argb(210, 255, 255, 255)
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }
    private val recBorderPaint = Paint().apply {
        color = Color.parseColor("#EF4444")
        strokeWidth = 10f
        style = Paint.Style.STROKE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return

        // Match GlVideoMonitorView exact video rectangle (with 1.33x desqueeze & zoom-to-crop)
        val viewAspect = vw / vh
        val effAspect = videoAspectRatio * (if (desqueeze133) 1.333333f else 1f)
        var vidW: Float
        var vidH: Float
        if (effAspect > viewAspect) {
            vidW = vw
            vidH = vw / effAspect
        } else {
            vidH = vh
            vidW = vh * effAspect
        }

        if (frameMask.zoomToFill && frameMask.aspect > effAspect + 0.01f) {
            val maxZoomH = frameMask.aspect / effAspect
            val maxZoomW = (viewAspect / effAspect).coerceAtLeast(1f)
            val zoom = minOf(maxZoomH, maxZoomW).coerceAtLeast(1f)
            vidW *= zoom
            vidH *= zoom
        }

        val vidLeft = (vw - vidW) / 2f
        val vidTop = (vh - vidH) / 2f
        val vidRight = vidLeft + vidW
        val vidBottom = vidTop + vidH

        // Visible video bounds clamped to screen
        val visLeft = vidLeft.coerceAtLeast(0f)
        val visTop = vidTop.coerceAtLeast(0f)
        val visRight = vidRight.coerceAtMost(vw)
        val visBottom = vidBottom.coerceAtMost(vh)

        var frameLeft = visLeft
        var frameTop = visTop
        var frameRight = visRight
        var frameBottom = visBottom

        // Apply framing mask
        val targetAr = frameMask.aspect
        if (targetAr > 0f) {
            if (effAspect < targetAr - 0.01f) {
                // Wider mask than video -> letterbox top/bottom
                val cropH = vidW / targetAr
                val cropTop = (vh - cropH) / 2f
                val cropBottom = cropTop + cropH
                if (cropTop > visTop + 1f) {
                    canvas.drawRect(visLeft, visTop, visRight, cropTop, maskPaint)
                    canvas.drawRect(visLeft, cropBottom, visRight, visBottom, maskPaint)
                    canvas.drawLine(visLeft, cropTop, visRight, cropTop, linePaint)
                    canvas.drawLine(visLeft, cropBottom, visRight, cropBottom, linePaint)
                }
                frameTop = cropTop.coerceAtLeast(0f)
                frameBottom = cropBottom.coerceAtMost(vh)
            } else if (effAspect > targetAr + 0.01f) {
                // Narrower mask than video (e.g. 1:1 or 9:16) -> pillarbox left/right
                val cropW = vidH * targetAr
                val cropLeft = (vw - cropW) / 2f
                val cropRight = cropLeft + cropW
                if (cropLeft > visLeft + 1f) {
                    canvas.drawRect(visLeft, visTop, cropLeft, visBottom, maskPaint)
                    canvas.drawRect(cropRight, visTop, visRight, visBottom, maskPaint)
                    canvas.drawLine(cropLeft, visTop, cropLeft, visBottom, linePaint)
                    canvas.drawLine(cropRight, visTop, cropRight, visBottom, linePaint)
                }
                frameLeft = cropLeft.coerceAtLeast(0f)
                frameRight = cropRight.coerceAtMost(vw)
            }
        }

        // Red tally border framing the active image area when recording
        if (isRecording) {
            val half = recBorderPaint.strokeWidth / 2f
            canvas.drawRect(
                frameLeft + half,
                frameTop + half,
                frameRight - half,
                frameBottom - half,
                recBorderPaint
            )
        }
    }
}
