package com.jarvis.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.min

class AvatarView(context: Context) : View(context) {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = android.graphics.Color.rgb(0, 230, 118)
    }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private var rotation = 0f

    init {
        glow.style = Paint.Style.STROKE
        glow.strokeWidth = 22f
        glow.color = android.graphics.Color.rgb(0, 230, 118)
        glow.setShadowLayer(22f, 0f, 0f, android.graphics.Color.rgb(0, 229, 255))
        setLayerType(LAYER_TYPE_SOFTWARE, glow)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) * 0.34f
        if (radius <= 0f) return
        val pulse = 0.94f + ((System.currentTimeMillis() % 1600L) / 1600f) * 0.12f
        val r = radius * pulse
        glow.alpha = if (AvatarState.speaking) 220 else 135
        canvas.drawCircle(cx, cy, r * 1.55f, glow)
        ring.alpha = 190
        canvas.save()
        canvas.rotate(rotation, cx, cy)
        canvas.drawCircle(cx, cy, r * 1.22f, ring)
        bounds.set(cx - r * 0.86f, cy - r * 0.86f, cx + r * 0.86f, cy + r * 0.86f)
        ring.strokeWidth = 3f
        canvas.drawArc(bounds, 20f, 115f, false, ring)
        canvas.drawArc(bounds, 200f, 115f, false, ring)
        canvas.restore()
        core.color = android.graphics.Color.WHITE
        core.alpha = if (AvatarState.speaking) 255 else 220
        canvas.drawCircle(cx, cy, r * 0.43f, core)
        rotation = (rotation + 1.8f) % 360f
        postInvalidateDelayed(32L)
    }
}