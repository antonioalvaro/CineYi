package com.cineyi.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

enum class CropMode(val label: String) {
    OFF("CROP: OFF"),
    SHADED_16_9("16:9 GUIDE"),
    SOLID_16_9("16:9 MASK");

    fun next(): CropMode = entries[(ordinal + 1) % entries.size]
}

/**
 * Draws an accurate 16:9 crop overlay inside the rendered 4:3 open-gate video frame.
 */
class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var cropMode: CropMode = CropMode.SHADED_16_9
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

    private val shadePaint = Paint().apply {
        color = Color.argb(145, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val solidPaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val linePaint = Paint().apply {
        color = Color.argb(200, 255, 255, 255)
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (cropMode == CropMode.OFF) return

        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return

        // Compute the actual rendered video rectangle (AspectRatioFrameLayout RESIZE_MODE_FIT)
        val viewAspect = vw / vh
        val vidW: Float
        val vidH: Float
        val vidLeft: Float
        val vidTop: Float
        if (videoAspectRatio > viewAspect) {
            vidW = vw
            vidH = vw / videoAspectRatio
            vidLeft = 0f
            vidTop = (vh - vidH) / 2f
        } else {
            vidH = vh
            vidW = vh * videoAspectRatio
            vidLeft = (vw - vidW) / 2f
            vidTop = 0f
        }

        // Compute 16:9 rectangle inside the rendered video rectangle
        val targetAspect = 16f / 9f
        if (videoAspectRatio >= targetAspect - 0.02f) {
            // Already 16:9 or wider; no top/bottom open-gate crop needed
            return
        }

        val cropH = vidW / targetAspect
        val barH = (vidH - cropH) / 2f
        if (barH <= 1f) return

        val topBarBottom = vidTop + barH
        val bottomBarTop = vidTop + vidH - barH
        val maskPaint = if (cropMode == CropMode.SOLID_16_9) solidPaint else shadePaint

        // Top & bottom crop bars
        canvas.drawRect(vidLeft, vidTop, vidLeft + vidW, topBarBottom, maskPaint)
        canvas.drawRect(vidLeft, bottomBarTop, vidLeft + vidW, vidTop + vidH, maskPaint)

        // Crisp 16:9 frame guide lines
        if (cropMode == CropMode.SHADED_16_9) {
            canvas.drawLine(vidLeft, topBarBottom, vidLeft + vidW, topBarBottom, linePaint)
            canvas.drawLine(vidLeft, bottomBarTop, vidLeft + vidW, bottomBarTop, linePaint)
        }
    }
}
