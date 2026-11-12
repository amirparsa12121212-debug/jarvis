package com.jarvis.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.random.Random

class AvatarView(context: Context) : View(context) {
    private var faceOpen: Bitmap? = null
    private var faceClosed: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        try {
            // لود کردن عکس‌ها (اگر وجود نداشته باشن، ارور نمیده و فقط رسم نمیشه)
            val openId = resources.getIdentifier("jarvis_face", "drawable", context.packageName)
            if (openId != 0) {
                faceOpen = BitmapFactory.decodeResource(resources, openId)
            }
            
            val closedId = resources.getIdentifier("jarvis_face_closed", "drawable", context.packageName)
            if (closedId != 0) {
                faceClosed = BitmapFactory.decodeResource(resources, closedId)
            }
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

        val bmpToDraw = if (AvatarState.speaking) {
            if (Random.nextBoolean()) faceOpen ?: faceClosed else faceClosed ?: faceOpen
        } else {
            faceClosed ?: faceOpen
        }

        bmpToDraw?.let { bmp ->
            val scaled = Bitmap.createScaledBitmap(bmp, width, height, true)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
        }

        if (AvatarState.speaking) {
            val pulse = (System.currentTimeMillis() % 800) / 800f
            val alpha = (255 * (1f - pulse)).toInt()
            glowPaint.alpha = alpha
            canvas.drawRoundRect(0f, 0f, w, h, 30f, 30f, glowPaint)
            postInvalidateDelayed(100) 
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        invalidate()
    }
}
