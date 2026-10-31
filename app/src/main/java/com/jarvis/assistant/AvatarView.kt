package com.jarvis.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.view.View

class AvatarView(context: Context) : View(context) {
    private var face: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        try {
            // لود کردن عکسی که توی پوشه drawable گذاشتیم
            face = BitmapFactory.decodeResource(resources, R.drawable.jarvis_face)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        glowPaint.style = Paint.Style.STROKE
        glowPaint.strokeWidth = 8f
        glowPaint.color = Color.parseColor("#00E5FF")
        // افکت درخشش (Glow)
        glowPaint.setShadowLayer(15f, 0f, 0f, Color.parseColor("#00E5FF"))
        setLayerType(LAYER_TYPE_SOFTWARE, glowPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        val w = width.toFloat()
        val h = height.toFloat()

        // اگر عکس لود شده بود، اون رو با اندازه کل ویو رسم کن
        face?.let { bmp ->
            val scaled = Bitmap.createScaledBitmap(bmp, width, height, true)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
        }

        // اگر جارویس داره حرف می‌زنه، یه افکت پالس نوری دورش بکش
        if (AvatarState.speaking) {
            val pulse = (System.currentTimeMillis() % 1000) / 1000f
            val alpha = (255 * (1f - pulse)).toInt()
            glowPaint.alpha = alpha
            canvas.drawRoundRect(0f, 0f, w, h, 20f, 20f, glowPaint)
        }
    }

    // این تابع باعث میشه وقتی وضعیت تغییر می‌کنه (شروع/توقف صحبت)، عکس دوباره رسم بشه
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        invalidate()
    }
}
