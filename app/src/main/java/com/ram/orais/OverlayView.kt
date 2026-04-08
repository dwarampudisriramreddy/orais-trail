package com.ram.orais

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import kotlin.math.max
import kotlin.math.min

class OverlayView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    init {
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    private var boxes: List<DetectionBox> = emptyList()
    private var imageWidth: Int = 0
    private var imageHeight: Int = 0
    private var scaleType: PreviewView.ScaleType = PreviewView.ScaleType.FILL_CENTER
    private var lensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var isDetectionEnabled: Boolean = true

    private val paintBox = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
        isAntiAlias = true
    }

    private val paintText = Paint().apply {
        color = Color.WHITE
        textSize = 40f
        isAntiAlias = true
    }

    private val paintTextBg = Paint().apply {
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    fun setDetections(detections: List<DetectionBox>, imageWidth: Int, imageHeight: Int, scaleType: PreviewView.ScaleType, lensFacing: Int) {
        this.boxes = detections
        this.imageWidth = imageWidth
        this.imageHeight = imageHeight
        this.scaleType = scaleType
        this.lensFacing = lensFacing
        invalidate()
    }

    fun clear() {
        this.boxes = emptyList()
        invalidate()
    }

    fun setDetectionEnabled(isEnabled: Boolean) {
        this.isDetectionEnabled = isEnabled
        invalidate()
    }

    fun getDetectionBoxes(): List<DetectionBox> = boxes

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isDetectionEnabled || imageWidth == 0 || imageHeight == 0) return

        val viewW = width.toFloat()
        val viewH = height.toFloat()

        val (scale, offsetX, offsetY) = when (scaleType) {
            PreviewView.ScaleType.FILL_CENTER -> {
                val scaleValue = max(viewW / imageWidth, viewH / imageHeight)
                Triple(scaleValue, (viewW - imageWidth * scaleValue) / 2f, (viewH - imageHeight * scaleValue) / 2f)
            }
            PreviewView.ScaleType.FIT_CENTER -> {
                val scaleValue = min(viewW / imageWidth, viewH / imageHeight)
                Triple(scaleValue, (viewW - imageWidth * scaleValue) / 2f, (viewH - imageHeight * scaleValue) / 2f)
            }
            else -> {
                Triple(viewW / imageWidth, 0f, 0f)
            }
        }

        for (box in boxes) {
            val scaledRect = RectF(
                box.rect.left * scale + offsetX,
                box.rect.top * scale + offsetY,
                box.rect.right * scale + offsetX,
                box.rect.bottom * scale + offsetY
            )

            if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                val centerX = viewW / 2f
                val newLeft = centerX + (centerX - scaledRect.right)
                scaledRect.right = newLeft + scaledRect.width()
                scaledRect.left = newLeft
            }

            paintBox.color = if (box.label == "Normal") Color.GREEN else Color.RED
            paintTextBg.color = if (box.label == "Normal") Color.argb(180, 0, 100, 0) else Color.argb(180, 100, 0, 0)

            canvas.drawRect(scaledRect, paintBox)
            val label = "${box.label}: ${String.format("%.2f", box.score)}"
            val textHeight = paintText.fontSpacing
            val rectTop = max(scaledRect.top, textHeight)
            canvas.drawRect(scaledRect.left, rectTop - textHeight, scaledRect.left + paintText.measureText(label) + 8f, rectTop, paintTextBg)
            canvas.drawText(label, scaledRect.left + 4f, rectTop - 4f, paintText)
        }
    }
}