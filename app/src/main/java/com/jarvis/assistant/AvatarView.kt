package com.jarvis.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

class AvatarView(context: Context) : View(context) {
    private var face: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        try {
            face = BitmapFactory.decodeResource(resources, R.drawable.jarvis_face)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        glowPaint.style = Paint.Style.STROKE
        glowPaint.strokeWidth = 12f
        glowPaint.color = Color.parseColor("#00E5FF")
        glowPaint.setShadowLayer(20f, 0f, 0f, Color.parseColor("#00E5FF"))
        setLayerType(LAYER_TYPE_SOFTWARE, glowPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        val w = width.toFloat()
        val h = height.toFloat()

        face?.let { bmp ->
            val scaled = Bitmap.createScaledBitmap(bmp, width, height, true)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
        }

        if (AvatarState.speaking) {
            val pulse = (System.currentTimeMillis() % 800) / 800f
            val alpha = (255 * (1f - pulse)).toInt()
            glowPaint.alpha = alpha
            canvas.drawRoundRect(0f, 0f, w, h, 30f, 30f, glowPaint)
            invalidate()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        invalidate()
    }
}
