package com.cineyi.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

enum class CropMode(val label: String) {
    OFF("CROP\nOFF"),
    SHADED_16_9("16:9\nGUIDE"),
    SOLID_16_9("16:9\nMASK");

    fun next(): CropMode = entries[(ordinal + 1) % entries.size]
}

/**
 * Draws 16:9 open-gate crop guides AND a crisp red tally border framing the live feed when recording.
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

        // Compute exact rendered video rectangle (matches GlVideoMonitorView aspect-fit)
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
        val vidRight = vidLeft + vidW
        val vidBottom = vidTop + vidH

        // 16:9 open-gate crop bars
        if (cropMode != CropMode.OFF) {
            val targetAspect = 16f / 9f
            if (videoAspectRatio < targetAspect - 0.02f) {
                val cropH = vidW / targetAspect
                val barH = (vidH - cropH) / 2f
                if (barH > 1f) {
                    val topBarBottom = vidTop + barH
                    val bottomBarTop = vidBottom - barH
                    val maskPaint = if (cropMode == CropMode.SOLID_16_9) solidPaint else shadePaint
                    canvas.drawRect(vidLeft, vidTop, vidRight, topBarBottom, maskPaint)
                    canvas.drawRect(vidLeft, bottomBarTop, vidRight, vidBottom, maskPaint)
                    if (cropMode == CropMode.SHADED_16_9) {
                        canvas.drawLine(vidLeft, topBarBottom, vidRight, topBarBottom, linePaint)
                        canvas.drawLine(vidLeft, bottomBarTop, vidRight, bottomBarTop, linePaint)
                    }
                }
            }
        }

        // Red tally border framing the live feed when recording
        if (isRecording) {
            val half = recBorderPaint.strokeWidth / 2f
            canvas.drawRect(vidLeft + half, vidTop + half, vidRight - half, vidBottom - half, recBorderPaint)
        }
    }
}
