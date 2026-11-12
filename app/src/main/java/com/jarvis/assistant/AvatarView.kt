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
    private var lastSwitchTime = 0L
    private var showOpen = true

    init {
        try {
            // لود کردن عکس‌ها با استفاده از متد مطمئن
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
        glowPaint.strokeWidth = 10f
        glowPaint.color = Color.parseColor("#00E5FF")
        glowPaint.setShadowLayer(15f, 0f, 0f, Color.parseColor("#00E5FF"))
        setLayerType(LAYER_TYPE_SOFTWARE, glowPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        val w = width.toFloat()
        val h = height.toFloat()

        // اگر در حال صحبت است، هر ۱۰۰ میلی‌ثانیه بین دهن باز و بسته سوییچ کن
        if (AvatarState.speaking) {
            val currentTime = System.currentTimeMillis()
            if (currentTime - lastSwitchTime > 100) { // سرعت تکون خوردن دهن
                showOpen = !showOpen
                lastSwitchTime = currentTime
                invalidate() // درخواست رسم مجدد برای ادامه انیمیشن
            }
        } else {
            showOpen = false // وقتی ساکته، دهن بسته باشه
        }

        val bmpToDraw = if (showOpen) faceOpen ?: faceClosed else faceClosed ?: faceOpen

        bmpToDraw?.let { bmp ->
            val scaled = Bitmap.createScaledBitmap(bmp, width, height, true)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
        }

        // افکت نوری دور عکس وقتی صحبت می‌کنه
        if (AvatarState.speaking) {
            val pulse = (System.currentTimeMillis() % 800) / 800f
            val alpha = (255 * (1f - pulse)).toInt()
            glowPaint.alpha = alpha
            canvas.drawRoundRect(0f, 0f, w, h, 30f, 30f, glowPaint)
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        invalidate()
    }
}
