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

    var showFalseColorLegend: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var showReticle: Boolean = true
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
    private val reticlePaint = Paint().apply {
        color = Color.argb(120, 255, 255, 255)
        strokeWidth = 2f
        style = Paint.Style.STROKE
        isAntiAlias = true
    }
    private val legendBgPaint = Paint().apply {
        color = Color.argb(205, 16, 16, 16)
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    private val legendSwatchPaint = Paint().apply {
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    private val legendTextPaint = Paint().apply {
        color = Color.argb(235, 240, 240, 240)
        textSize = 24f
        typeface = android.graphics.Typeface.MONOSPACE
        isAntiAlias = true
    }

    private data class FcZone(val color: Int, val label: String)
    private val fcZones = listOf(
        FcZone(Color.rgb(242, 31, 31), "CLIP 66%+"),
        FcZone(Color.rgb(245, 219, 38), "HIGH 60%"),
        FcZone(Color.rgb(245, 143, 184), "SKIN 56%"),
        FcZone(Color.rgb(38, 209, 64), "18%G 49%"),
        FcZone(Color.rgb(13, 184, 217), "SHAD 36%"),
        FcZone(Color.rgb(20, 64, 230), "DEEP 25%"),
        FcZone(Color.rgb(115, 13, 166), "CRSH 17%")
    )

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

        // Subtle cinema center crosshair & corner brackets (matches Leica/Super 8 HUD)
        if (showReticle) {
            val cx = (frameLeft + frameRight) / 2f
            val cy = (frameTop + frameBottom) / 2f
            val cross = 22f
            canvas.drawLine(cx - cross, cy, cx + cross, cy, reticlePaint)
            canvas.drawLine(cx, cy - cross, cx, cy + cross, reticlePaint)

            val pad = 28f
            val brk = 24f
            val l = frameLeft + pad
            val r = frameRight - pad
            val t = frameTop + pad
            val b = frameBottom - pad
            if (r - l > brk * 3 && b - t > brk * 3) {
                canvas.drawLine(l, t, l + brk, t, reticlePaint)
                canvas.drawLine(l, t, l, t + brk, reticlePaint)
                canvas.drawLine(r, t, r - brk, t, reticlePaint)
                canvas.drawLine(r, t, r, t + brk, reticlePaint)
                canvas.drawLine(l, b, l + brk, b, reticlePaint)
                canvas.drawLine(l, b, l, b - brk, reticlePaint)
                canvas.drawLine(r, b, r - brk, b, reticlePaint)
                canvas.drawLine(r, b, r, b - brk, reticlePaint)
            }
        }

        // Visual Apple Log False Color IRE Legend Bar (left side of frame when FC is active)
        if (showFalseColorLegend) {
            val density = resources.displayMetrics.density
            legendTextPaint.textSize = 10f * density
            val padX = 8f * density
            val padY = 8f * density
            val rowH = 18f * density
            val swatchSize = 10f * density
            val boxW = 92f * density
            val boxH = padY * 2 + fcZones.size * rowH
            val bx = (frameLeft + 10f * density).coerceAtLeast(100f * density)
            val by = (vh - boxH) / 2f
            val rect = android.graphics.RectF(bx, by, bx + boxW, by + boxH)
            canvas.drawRoundRect(rect, 10f * density, 10f * density, legendBgPaint)

            fcZones.forEachIndexed { idx, z ->
                val ry = by + padY + idx * rowH
                legendSwatchPaint.color = z.color
                val sr = android.graphics.RectF(
                    bx + padX,
                    ry + (rowH - swatchSize) / 2f,
                    bx + padX + swatchSize,
                    ry + (rowH + swatchSize) / 2f
                )
                canvas.drawRoundRect(sr, 2f * density, 2f * density, legendSwatchPaint)
                canvas.drawText(
                    z.label,
                    bx + padX + swatchSize + 6f * density,
                    ry + rowH * 0.72f,
                    legendTextPaint
                )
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
